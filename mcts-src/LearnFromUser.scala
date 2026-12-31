package cws

import hrf.colmat._
import scala.collection.mutable.ArrayBuffer

// ─────────────────────────────────────────────────────────────────────────────
// LEARN-FROM-USER — turn a recorded game (a human server log from tt-corpus, a
// /brain/ game, or a bot-corpus trace) into the SAME labelled training data
// self-play produces: value Examples AND policy examples.
//
// Rewritten 2026-12 (TT-BRAIN-PLAN-REVIEW A1/A2/D):
//   * The game is built from the log's OWN setup (seating, map, options) via
//     GameLog, or inferred for bot traces that recorded none. The old version built
//     every trace as base-4 GC/BG/YS/CC Earth-3.5 and swallowed every failed action,
//     so a TT game produced a handful of garbage examples instead of hundreds.
//   * Replay stops at the first action that does not apply (never skips and
//     continues: a skipped action desyncs everything after it).
//   * Policy examples: at each genuine decision, the state, the encoded legal
//     choices and the index of the move actually played -> PolicyModel.trainDecision.
//     Restricted to `policyFactions` (e.g. only TT's seat in the human corpus).
//   * Partial replays (old games using since-renamed actions): the decisions before
//     the break are kept; value labels use the KNOWN final result from the corpus
//     manifest instead of the truncated game's state.
// ─────────────────────────────────────────────────────────────────────────────

/** Final result of a game known from outside the replay (tt-corpus manifest). */
final case class KnownOutcome(winners : Set[String], doom : Map[String, Int], allSB : Set[String],
                              /** the log is the whole game: label its final state as self-play does, with these winners */
                              wholeGame : Boolean = false)

object KnownOutcome {
    /** manifest columns: winners "TT" / "GC,DS"; field "BG=33/6sb YS=32/6sb TT=29/6sb ..." */
    def parse(winners : String, field : String) : Option[KnownOutcome] = {
        val f = field.trim.split("\\s+").toList.filter(_.contains("=")).map { t =>
            val Array(code, rest) = t.split("=", 2)
            val doom = rest.takeWhile(_.isDigit)
            val sb = rest.dropWhile(_ != '/').drop(1).takeWhile(_.isDigit)
            (code, if (doom.isEmpty) 0 else doom.toInt, if (sb.isEmpty) 0 else sb.toInt)
        }
        if (f.isEmpty) None
        else Some(KnownOutcome(winners.split(",").map(_.trim).filter(_.nonEmpty).toSet,
                               f.map(x => x._1 -> x._2).toMap, f.filter(_._3 >= 6).map(_._1).toSet))
    }
}

final case class GameExamples(name : String, value : List[Example], policy : List[PolicyExample],
                              result : ReplayResult, winners : $[Faction], labelSource : String)

object LearnFromUser {

    /** Load + replay + label one recorded game.
     *  @param policyFactions seats whose moves become policy examples (None = every seat)
     *  @param known          final result from the manifest, used when the replay does not reach GameOver */
    def fromFile(path : String, policyFactions : Option[Set[Faction]] = None,
                 known : Option[KnownOutcome] = None) : Option[GameExamples] = {
        val log = GameLog.load(path)
        GameLog.setupFor(log).map(setup => fromLog(log, setup, policyFactions, known))
    }

    val SampleEvery : Int = sys.env.get("CW_SAMPLE_EVERY").map(_.trim.toInt).getOrElse(1)
    // CW_SAMPLE_SHIFT=0..K-1 picks a different, non-overlapping 1/K of the decisions
    private val SampleShift : Int = sys.env.get("CW_SAMPLE_SHIFT").map(_.trim.toInt).getOrElse(0)
    private def sampleOffset(log : LoadedLog) : Int = if (SampleEvery <= 1) 0 else math.abs(log.name.hashCode % SampleEvery) + SampleShift

    def fromLog(log : LoadedLog, setup : GameSetup, policyFactions : Option[Set[Faction]],
                known : Option[KnownOutcome]) : GameExamples = {
        val values = ArrayBuffer[Example]()
        val exIdx  = ArrayBuffer[Int]()
        val pol    = ArrayBuffer[PolicyExample]()
        var trajectory : Trajectory = null
        var decisions = 0

        val result = GameLog.replay(setup, log.actions, { dp =>
            val g = dp.game
            if (trajectory == null) trajectory = new Trajectory(g.setup)
            trajectory.observe(g)
            // CW_SAMPLE_EVERY=K keeps one decision in K (offset varies by game), so a large bot
            // corpus spans many games without holding every position of each in memory.
            val keep = SampleEvery <= 1 || (decisions + sampleOffset(log)) % SampleEvery == 0
            if (keep) {
                val feats = Features.of(g, dp.faction)
                val ex = new Example(feats, dp.faction)
                ex.potential = Outcome.statePotential(g, dp.faction)
                values += ex
                exIdx += decisions
                if (dp.chosen >= 0 && policyFactions.forall(_.contains(dp.faction))) {
                    val acts = dp.choices.toArray
                    pol += new PolicyExample(feats, acts.map(a => ActionFeatures.of(g, dp.faction, a)), dp.chosen)
                }
            }
            decisions += 1
        })

        val g = GameLog.lastGame
        val total = math.max(1, decisions)
        val exArr = values.toArray

        // Terminal labels. Replay reached GameOver -> exactly what self-play does.
        // Otherwise, if the manifest knows the result, label from it (same scale as
        // Outcome.valueShaped: winner 1.0, else 0.7 x doom-progress + 0.1 per place
        // above last). Otherwise (bot trace cut short / unknown) -> no value examples.
        val (winners, labelSource) : ($[Faction], String) =
            if (result.over) (result.winners, "replay")
            else known match {
                case Some(k) if k.wholeGame && result.performed == result.total =>
                    (setup.seating.filter(f => k.winners.contains(f.short)).foldRight($[Faction]())(_ :: _), "known")
                case Some(k) if k.wholeGame => ($[Faction](), "none")
                case Some(k) => (setup.seating.filter(f => k.winners.contains(f.short)).foldRight($[Faction]())(_ :: _), "manifest")
                case None    => ($[Faction](), "none")
            }

        val labelled : List[Example] = labelSource match {
            case "replay" | "known" =>
                val shaping = trajectory match { case null => Map[Faction, Double]() case t => t.score(g) }
                exArr.indices.foreach { k =>
                    val e = exArr(k)
                    val terminal = Outcome.valueShaped(g, winners, e.faction, shaping.getOrElse(e.faction, 0.0))
                    e.label = if (e.potential < 0.0) terminal else Outcome.progressBlended(e.potential, terminal, exIdx(k).toDouble / total)
                }
                exArr.toList
            case "manifest" =>
                val k = known.get
                val ranking = setup.seating.sortBy(f => -k.doom.getOrElse(f.short, 0))
                val leader = math.max(30, k.doom.values.foldLeft(0)(math.max))
                // decisions before the break are a prefix of the game: progress is measured
                // against the replayed length, then scaled by how much of the log was replayed
                val replayedFrac = result.performed.toDouble / math.max(1, result.total)
                exArr.indices.foreach { i =>
                    val e = exArr(i)
                    val terminal =
                        if (winners.contains(e.faction)) 1.0
                        else {
                            val prog = math.min(1.0, k.doom.getOrElse(e.faction.short, 0).toDouble / leader)
                            val above = setup.seating.size - 1 - ranking.indexOf(e.faction)
                            math.min(1.0, 0.7 * prog + 0.1 * above)
                        }
                    e.label = if (e.potential < 0.0) terminal
                              else Outcome.progressBlended(e.potential, terminal, replayedFrac * exIdx(i).toDouble / total)
                }
                exArr.toList
            case _ => Nil
        }
        GameExamples(log.name, labelled, pol.toList, result, winners, labelSource)
    }

    /** Back-compat: the old (recorded-lines) entry point, now setup-aware. */
    def examplesFrom(recorded : Seq[String]) : (List[Example], $[Faction]) = {
        val log = LoadedLog("(inline)", None, recorded.toIndexedSeq)
        GameLog.setupFor(log) match {
            case Some(s) => val ge = fromLog(log, s, None, None); (ge.value, ge.winners)
            case None    => (Nil, $())
        }
    }
}
