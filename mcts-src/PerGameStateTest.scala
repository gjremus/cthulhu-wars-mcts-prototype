package cws

import hrf.colmat._

/** Checks that no game's DS / TS / TT state is shared with another Game (engine patch 0003).
 *
 *    runMain cws.PerGameStateTest [games] [decisionsPerGame]
 *
 *  1. No per-game var is left on the DS, TS or TT singletons.
 *  2. Playing on a clone, with no EngineGlobals guard, leaves the real game unchanged.
 *  3. new Game() leaves a running game unchanged.
 *  4. Games running in parallel keep TT to its own tribe's books, never more than 6.
 *  Checks 2 and 3 count how often the state they protect was really in use, and fail if never. */
object PerGameStateTest {
    def state(g : Game) : String = {
        implicit val game : Game = g
        Seq[Any](g.azathothTrack, g.azathothDieRoll, g.chaosGateRegions.map(_.id), g.dsStartingDecided,
            g.shepherdDoneThisGather, g.pgrLastFaction, g.pureDHRitualsDone, g.pureDHMarkerIndices,
            g.graspingDeadRemaining.map(_.id), g.graspingDeadFought.map(_.id), g.graspingDeadActive,
            g.ttTribe, g.ttTribePicked, TT.library.map(_.name), g.ttDarkRitualsFlipped, g.ttUbboEverAwakened,
            g.ttUbboFulminated, g.ttFulminationPending).mkString("|")
    }
    def sig(g : Game) : String = state(g) + "#" + StateSig.of(g)

    private val seats : $[Faction] = $(GC, TT, DS, TS)
    private def fresh() : Game = new Game(EarthMap4v35, RitualTrack.for4, seats, false, $(MapEarth35))
    // mostly the tuned bots, so that games develop, with random moves for variety
    private class Mixed(seed : Long) extends DecisionPolicy {
        private val r = new scala.util.Random(seed)
        def decide(game : Game, f : Faction, a : $[Action]) : Action =
            if (r.nextInt(4) == 0) a(r.nextInt(a.num)) else BotPolicy.decide(game, f, a)
    }

    def main(args : Array[String]) : Unit = {
        val games = args.lift(0).map(_.toInt).getOrElse(6)
        val decs  = args.lift(1).map(_.toInt).getOrElse(400)
        var bad = 0
        def check(ok : Boolean, what : => String) : Unit = if (!ok) { bad += 1; if (bad <= 20) println("FAIL " + what) }

        val left = EngineGlobals.describe.split(" ").filter(_.nonEmpty).toList
        println(s"mutable singleton vars left on factions/expansions: ${left.size} ${left.mkString(" ")}")
        check(!left.exists(v => v.startsWith("DS.") || v.startsWith("TSExpansion.") || v.startsWith("TTExpansion.")), "DS/TS/TT singleton vars remain")

        var probes = 0; var cloneMoved = 0; var nonDefault = 0
        val blank = state(fresh())
        (1 to games).foreach { i =>
            val g = fresh(); val pol = new Mixed(i); val far = new Mixed(1000 + i)
            var s = Engine.start(g); var n = 0; var go = true
            while (go && n < decs) s match {
                case Ended(_) => go = false
                case Decision(f, acts, c) =>
                    if (n % 10 == 0) {
                        val before = sig(g); probes += 1
                        if (state(g) != blank) nonDefault += 1
                        val (g2, c2) = Cloning.copy(g, c)
                        check(sig(g2) == before, s"game $i dec $n: the clone differs from the original")
                        var s2 = Engine.advanceToDecision(g2, c2); var k = 0
                        while (k < 60 && s2.isInstanceOf[Decision]) {
                            val d = s2.asInstanceOf[Decision]
                            s2 = Engine.advanceToDecision(g2, g2.perform(far.decide(g2, d.faction, d.actions).unwrap)._2); k += 1
                        }
                        if (state(g2) != state(g)) cloneMoved += 1
                        check(sig(g) == before, s"game $i dec $n: play on the clone changed the real game")
                        fresh()
                        check(sig(g) == before, s"game $i dec $n: new Game() changed the running game")
                    }
                    s = Engine.advanceToDecision(g, g.perform(pol.decide(g, f, acts).unwrap)._2); n += 1
            }
        }
        println(s"isolation: $probes probes; DS/TS/TT state in use in $nonDefault; the clone changed its own copy in $cloneMoved")
        check(nonDefault > 0 && cloneMoved > 0, "the isolation probes never exercised DS/TS/TT state")

        import scala.collection.parallel.CollectionConverters._
        val res = (1 to games * 4).par.map { i =>
            val g = fresh(); implicit val game : Game = g; val pol = new Mixed(500 + i)
            var s = Engine.start(g); var n = 0; var wrong = 0
            while (n < decs && s.isInstanceOf[Decision]) {
                val d = s.asInstanceOf[Decision]
                if (g.ttTribePicked) {
                    val own = g.players(TT).spellbooks.%(b => (TT : Faction).baseLibrary.has(b))
                    if (own.exists(b => TTExpansion.tribeLibrary(g.ttTribe).has(b).not) || own.num > 6 || TT.library.num != 6) wrong += 1
                }
                s = Engine.advanceToDecision(g, g.perform(pol.decide(g, d.faction, d.actions).unwrap)._2); n += 1
            }
            (g.ttTribe.toString, wrong)
        }.toList
        println(s"parallel: ${res.size} games, tribes ${res.map(_._1).groupBy(identity).map { case (k, v) => k + "x" + v.size }.mkString(" ")}, decisions with wrong TT books ${res.map(_._2).sum}")
        check(res.forall(_._2 == 0), "TT held or was offered another tribe's books in a parallel game")

        println(if (bad == 0) "PASS" else s"FAILED ($bad)")
        if (bad > 0) sys.exit(1)
    }
}
