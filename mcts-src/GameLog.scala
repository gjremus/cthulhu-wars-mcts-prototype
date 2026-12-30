package cws

import hrf.colmat._
import scala.io.Source   // JVM-ONLY-LINE
import scala.collection.mutable.ArrayBuffer

// ─────────────────────────────────────────────────────────────────────────────
// GAME LOG — load any recorded game, build the RIGHT Game for it, and replay it.
//
// Replaces the old LearnFromUser behaviour of building every trace as the fixed
// base-4 game (GC/BG/YS/CC, Earth 3.5) and silently skipping every action that
// failed — which turned any TT / non-base / random-seating trace into garbage.
//
// Formats understood:
//   1. CWO server log (admin /read/<role>/0, tt-corpus/games/*):
//        line 0 version, line 1 game name, line 2 setup "TT:Human/GC:Normal/... MapEarth35 opts",
//        then one serialized action per line (first is StartAction).
//   2. convert-to-traces.py output (the Run-1 bot corpus, sim/traces/*.trace):
//        "0\t\tCthulhu Wars HRF" / "1\t\tEarth" / "2\t\t(factions)" then "N\t<action>".
//        No setup is recorded -> inferred (see inferSetup).
//   3. raw SimRunner win-log (.txt): actions, a blank line, then <div class='p'> HTML.
//        Also inferred.
//
// Setup inference (formats 2/3): SimRunner `4 N --save-all` builds EarthMap4v35 +
// MapEarth35 with NO other options and a random seating (GC seated first if present,
// otherwise WW never first). The factions appear as action arguments; the seating is
// found by replaying each allowed permutation and keeping the one whose every
// recorded decision is a legal choice. 3/5-player traces use EarthMap3/EarthMap5.
// ─────────────────────────────────────────────────────────────────────────────

final case class GameSetup(seating : List[Faction], options : List[GameOption], inferred : Boolean) {
    def mapOpt : Option[MapOption] = options.collectFirst { case m : MapOption => m }
    def describe : String =
        seating.map(_.short).mkString("/") + " " + options.map(_.toString).mkString(" ") + (if (inferred) " (inferred)" else "")
}

final case class LoadedLog(name : String, setup : Option[GameSetup], actions : IndexedSeq[String])

/** Result of replaying a log. `decisions` = genuine choices met (>1 legal leaf);
 *  `matched` = of those, how many recorded moves were found among the legal leaves. */
final case class ReplayResult(setup : GameSetup, performed : Int, total : Int, decisions : Int, matched : Int,
                              winners : $[Faction], over : Boolean, error : Option[String]) {
    def complete : Boolean = error.isEmpty && performed == total
}

object GameLog {

    // ---- loading ------------------------------------------------------------

    // JVM-ONLY-BEGIN (brain-browser strips these blocks)
    def load(path : String) : LoadedLog = {
        val f = new java.io.File(path)
        val src = Source.fromFile(f, "UTF-8")
        loadLines(f.getName, try src.getLines().toVector finally src.close())
    }
    // JVM-ONLY-END
    def loadLines(name : String, raw : Vector[String]) : LoadedLog = {
        if (raw.isEmpty) return LoadedLog(name, None, Vector())
        // format 2: numbered "N\t..." lines
        if (raw.head.matches("""^0\t.*""")) {
            val body = raw.map(l => l.indexOf('\t') match { case -1 => l ; case i => l.substring(i + 1) })
            val acts = body.drop(3).map(_.trim).takeWhile(l => !l.startsWith("<")).filter(_.nonEmpty)
            return LoadedLog(name, None, acts)
        }
        // format 1: server log with a setup line
        if (raw.size >= 3 && raw(2).contains(":") && raw(2).split(" ").head.contains("/") || raw.size >= 3 && raw(2).matches("""^[A-Z]{2,3}:\w+.*""")) {
            val setup = parseSetupLine(raw(2))
            if (setup.isDefined)
                return LoadedLog(name, setup, normalize(raw.drop(3).map(_.trim).filter(_.nonEmpty).filterNot(_.startsWith("<"))))
        }
        // format 3: raw SimRunner dump (optionally with "# ..." header lines)
        val acts = raw.filterNot(_.startsWith("#")).dropWhile(_.trim.isEmpty).takeWhile(_.trim.nonEmpty).map(_.trim)
        LoadedLog(name, None, acts)
    }

    /** Server-log quirks that make a recorded line unparseable or unperformable on every
     *  engine: `ReloadAction` (a client reload marker, Void — never a game action) and lines
     *  cut short by the logger (unbalanced parentheses, e.g. game 907's ElderSignAction). */
    def normalize(acts : IndexedSeq[String]) : IndexedSeq[String] =
        acts.filterNot(_ == "ReloadAction").map { l =>
            val d = l.count(_ == '(') - l.count(_ == ')')
            if (d > 0) l + (")" * d) else l
        }

    /** "TT:Human/GC:Normal/YS:Normal MapEarth35 GateDiplomacy" -> setup. */
    def parseSetupLine(line : String) : Option[GameSetup] = try {
        val parts = line.trim.split(" ").toList
        val seating = parts.head.split("/").toList.map(_.split(":")(0)).map(s => Serialize.parseFaction(s).get)
        val options = parts.drop(1).map(o => Serialize.parseGameOption(o).get)
        Some(GameSetup(seating, options, inferred = false))
    } catch { case _ : Throwable => None }

    // ---- game construction ----------------------------------------------------

    // Boards are looked up by name so the harness also compiles against older engines
    // (era engines used for replaying old logs) that lack some maps.
    private def boardNamed(n : String) : Board = {
        if (n == "EarthMap4v35") return EarthMap4v35
        // JVM-ONLY-BEGIN (looked up by name, so this compiles on engines without the newer maps)
        try { return Class.forName("cws." + n + "$").getField("MODULE$").get(null).asInstanceOf[Board] }
        catch { case _ : ClassNotFoundException => }
        // JVM-ONLY-END
        throw new IllegalArgumentException("map not in this engine: " + n)
    }

    def board(setup : GameSetup) : Board = setup.mapOpt.map(_.toString) match {
        case Some("MapEarth33") => boardNamed("EarthMap3")
        case Some("MapEarth53") => boardNamed("EarthMap4v53")
        case Some("MapEarth55") => boardNamed("EarthMap5")
        case Some("MapLibrary55") => boardNamed("LibraryCelaeno55")
        case Some("MapLibrary33") => boardNamed("LibraryCelaeno33")
        case Some("MapLibrary35") => boardNamed("LibraryCelaeno35")
        case Some("MapLibrary53") => boardNamed("LibraryCelaeno53")
        case Some("MapYuggoth3")  => boardNamed("Yuggoth3")
        case Some("MapYuggoth35") => boardNamed("Yuggoth4a")
        case Some("MapYuggoth53") => boardNamed("Yuggoth4b")
        case Some("MapYuggoth5")  => boardNamed("Yuggoth5")
        case Some("MapEarth35") | None => setup.seating.size match {
            case 3 => boardNamed("EarthMap3")
            case 5 => boardNamed("EarthMap5")
            case _ => boardNamed("EarthMap4v35")
        }
        case Some(other) => throw new IllegalArgumentException("map not supported by the harness: " + other)
    }

    def track(n : Int) = n match { case 3 => RitualTrack.for3 case 5 => RitualTrack.for5 case _ => RitualTrack.for4 }

    def newGame(setup : GameSetup) : Game = {
        val g = new Game(board(setup), track(setup.seating.size), setup.seating.foldRight($[Faction]())(_ :: _), false,
                         setup.options.foldRight($[GameOption]())(_ :: _))
        g
    }

    // ---- setup inference --------------------------------------------------------

    private val FactionTok = """[(,]\s*([A-Z][A-Z0-9]{1,3})\s*(?=[,)])""".r

    /** Factions named as action arguments, in order of first appearance. */
    def factionsIn(actions : Seq[String]) : List[Faction] = {
        val seen = ArrayBuffer[Faction]()
        actions.iterator.take(4000).foreach { a =>
            FactionTok.findAllMatchIn(a).foreach { m =>
                Serialize.parseFaction(m.group(1)).foreach { f =>
                    if (!seen.contains(f)) seen += f
                }
            }
        }
        seen.toList
    }

    /** Same constraint SimRunner.allSeatings applies. */
    private def allowedSeating(s : List[Faction]) : Boolean =
        if (s.contains(GC)) s.head == GC else s.head != WW

    def inferSetup(actions : IndexedSeq[String], probeSteps : Int = 600) : Option[GameSetup] = {
        val fs = factionsIn(actions)
        if (fs.size < 3 || fs.size > 5) return None
        val mapOpt : GameOption = fs.size match { case 3 => MapEarth33 case 5 => MapEarth55 case _ => MapEarth35 }
        val candidates = fs.permutations.filter(allowedSeating).map(s => GameSetup(s, List(mapOpt), inferred = true)).toList
        // keep the seating that replays furthest with every decision legal; full replay breaks ties
        val scored = candidates.map { s =>
            val r = replay(s, actions.take(probeSteps), _ => (), strict = true)
            (s, r.performed)
        }
        val best = scored.maxBy(_._2)
        if (best._2 == 0) None else Some(best._1)
    }

    // ---- replay -----------------------------------------------------------------

    /** What the brain sees at a genuine decision during replay. `choices` are the
     *  exploded legal leaves (exactly what Engine.advanceToDecision offers a policy);
     *  `chosen` is the index of the recorded move among them, or -1 if not found. */
    final class DecisionPoint(val game : Game, val faction : Faction, val choices : $[Action], val chosen : Int, val index : Int)

    /** Explode budget: Explode.explode has no cap and on some new-faction menus (nested
     *  unit-picking Soft menus) recurses combinatorially — minutes per call. Replay uses a
     *  bounded copy; past the budget it falls back to the raw menu (top-level choices). */
    val ExplodeBudget : Int = sys.env.get("CW_EXPLODE_BUDGET").map(_.toInt).getOrElse(400)
    val DebugUnmatched : Boolean = sys.env.contains("CW_DEBUG_UNMATCHED")
    @volatile var explodeOverBudget = 0L
    @volatile var rawFallback = 0L

    /** The choice set a decision is labelled over: the exploded leaves (what a policy
     *  is offered at play time) when they are cheap to enumerate AND contain the recorded
     *  move; otherwise the raw top-level menu if the recorded move is in it. */
    def leaves(g : Game, raw : $[Action], recorded : Action, ser : Serialize) : $[Action] = {
        val top = { val u = raw.unwrap; val m = u.%(_.isMore); (if (m.nonEmpty) m else u).%!(_.isCancel).%!(_.isInfo).distinct }
        boundedExplode(g, raw, ExplodeBudget) match {
            case Some(ex) if ex.exists(x => sameAction(x.unwrap, recorded, ser) || sameAction(x, recorded, ser)) => ex
            case Some(ex) if !top.exists(x => sameAction(x, recorded, ser)) => ex
            case r =>
                if (r.isEmpty) explodeOverBudget += 1
                rawFallback += 1
                top
        }
    }

    /** Explode.explode with a cap on Soft sub-menus visited. None = over budget. */
    def boundedExplode(game : Game, actions : $[Action], budget : Int) : Option[$[Action]] = {
        val result = ArrayBuffer[Action]()
        val visited = scala.collection.mutable.Set.empty[Action]
        var over = false
        def process(actions : $[Action]) : Unit = if (!over) {
            val aaa = actions.unwrap
            var aa = aaa.%(_.isMore).some.|(aaa)
            aa = aa.%!(_.isCancel).%!(_.isInfo).distinct
            aa.%(_.isSoft).foreach { a =>
                if (!over && !visited.contains(a)) {
                    visited += a
                    if (visited.size > budget) over = true
                    else game.perform(a)._2 match {
                        case Ask(_, as) => process(as)
                        case Then(t) => process($(t))
                        case Force(t) => process($(t))
                        case MultiAsk(asks) => asks.foreach { case Ask(_, as) => process(as) case _ => }
                        case _ =>
                    }
                }
            }
            aa.%!(_.isSoft).foreach(result += _)
        }
        process(actions)
        if (over) None else Some(result.toList.foldRight($[Action]())(_ :: _))
    }

    private def sameAction(a : Action, b : Action, ser : Serialize) : Boolean =
        (a eq b) || a == b || { val (x, y) = (ser.write(a), ser.write(b)); x == y || sameUpToReturn(x, y) || sameUpToJitter(x, y) }

    /** Arguments the engine fills with random() when it BUILDS a menu, so the recorded value
     *  and the value offered on replay differ by chance: the multi-player auctions (CC Thousand
     *  Forms, BG Ghroth, DS Azathoth Synthesis, TI Entropy Siphon) jitter a hidden `time`
     *  argument by 0 or 1. Same decision: compare without that argument. Without this, which
     *  auction offers matched (TT takes part in them) changed from run to run. */
    private val Jittered = Map(
        "ThousandFormsAskAction(" -> 4, "GhrothAskAction(" -> 4,
        "AzathothSynthesisPowerAskAction(" -> 4, "AzathothSynthesisDoomAskAction(" -> 4,
        "TIEntropySiphonAskAction(" -> 3)
    private def sameUpToJitter(x : String, y : String) : Boolean =
        Jittered.exists { case (pre, i) => x.startsWith(pre) && y.startsWith(pre) && dropArg(x, i) == dropArg(y, i) }

    /** `s` without its i-th top-level argument (0-based). */
    private def dropArg(s : String, i : Int) : String = {
        var depth = 0; var n = 0; var from = -1; var to = -1; var k = 0
        while (k < s.length) {
            s.charAt(k) match {
                case '(' | '[' => depth += 1; if (depth == 1 && i == 0) from = k + 1
                case ')' | ']' => if (depth == 1 && n == i && to < 0) to = k; depth -= 1
                case ',' if depth == 1 => n += 1; if (n == i) from = k + 1 else if (n == i + 1) to = k
                case _ =>
            }
            k += 1
        }
        if (from < 0 || to < 0) s else s.substring(0, from) + s.substring(to)
    }

    /** The client records an out-of-turn move with `OutOfTurnReturn` as its continuation; the
     *  same move offered in the actor's own menu carries that menu (`PreMainAction(TT)`,
     *  `DoomAction(TT)`). Same decision: compare without the last argument then. */
    private def sameUpToReturn(x : String, y : String) : Boolean =
        (x.endsWith("OutOfTurnReturn)") || y.endsWith("OutOfTurnReturn)")) && dropLastArg(x) == dropLastArg(y)

    private def dropLastArg(s : String) : String = {
        var depth = 0; var cut = -1; var k = 0
        while (k < s.length) { s.charAt(k) match { case '(' | '[' => depth += 1 case ')' | ']' => depth -= 1 case ',' if depth == 1 => cut = k case _ => }; k += 1 }
        if (cut < 0) s else s.substring(0, cut)
    }

    private def indexIn(choices : $[Action], a : Action, ser : Serialize) : Int = {
        val exact = choices.indexWhere(x => sameAction(x.unwrap, a, ser) || sameAction(x, a, ser))
        if (exact >= 0) exact
        else {
            // The client's "Retreat all pained units to R" shortcut is hidden from the exploded
            // menu (Explode keeps only the More option "Retreat separately" when one exists), so
            // a policy is only ever offered "retreat this unit to R". Same decision: label it so.
            val w = ser.write(a)
            if (!w.startsWith("RetreatAllAction(")) -1
            else {
                val dest = w.substring(dropLastArg(w).length).stripPrefix(",").stripSuffix(")").trim
                choices.indexWhere { x => val s = ser.write(x.unwrap); s.startsWith("RetreatUnitAction(") && s.endsWith(", " + dest + ")") }
            }
        }
    }

    /** Learn from out-of-turn moves (CW_OUT_OF_TURN=0 turns it off). */
    val OutOfTurnMoves : Boolean = sys.env.get("CW_OUT_OF_TURN").forall(_ != "0")
    @volatile var outOfTurnMatched = 0L
    /** Out-of-turn UI bookkeeping, not game decisions. */
    private val NotStrategic = Set("SetPlayerNameAction", "PlayerNameMainAction", "PlayerNameEditAction",
                                   "CommandsMainAction", "CommandsAddAction", "CommandsRemoveAction")

    /** The out-of-turn moves `f` has right now, exploded to leaves. Explored on a CLONE: the
     *  engine remembers the last menu shown (Game.currentAsk) to return to after an out-of-turn
     *  move, and opening these sub-menus on the real game would overwrite it. */
    def outOfTurnChoices(g : Game, cont : Continue, f : Faction, outOfTurn : Boolean, recorded : Action, ser : Serialize) : Option[$[Action]] =
        try EngineGlobals.guarded {   // the clone shares the engine's global per-game state
            val (cg, _) = Cloning.copy(g, cont)
            val extra = cg.extraActions(f, outOfTurn, true)
            if (extra.isEmpty) None
            else boundedExplode(cg, extra, ExplodeBudget).filter(_.exists(x => sameAction(x.unwrap, recorded, ser) || sameAction(x, recorded, ser)))
        } catch { case _ : Throwable => None }

    /** Replay `actions` on a fresh game for `setup`. `onDecision` is called BEFORE the
     *  recorded move is performed at each genuine decision. Stops at the first action
     *  that fails to parse or perform (never skips and carries on — a skipped action
     *  desyncs everything after it). With `strict`, also stops at the first decision
     *  whose recorded move is not among the legal leaves (used by seating inference). */
    def replay(setup : GameSetup, actions : IndexedSeq[String], onDecision : DecisionPoint => Unit,
               strict : Boolean = false) : ReplayResult = {
        lastGame = null
        val g = try newGame(setup) catch { case e : Throwable =>
            return ReplayResult(setup, 0, actions.size, 0, 0, $(), false, Some("setup: " + e)) }
        lastGame = g
        val ser = new Serialize(g)
        var cont : Continue = null
        var i = 0
        var decisions = 0
        var matched = 0
        var error : Option[String] = None
        // logs start with StartAction; traces without it get one performed first
        val first = actions.headOption.map(_.trim)
        if (!first.contains("StartAction")) {
            try cont = g.perform(StartAction)._2
            catch { case e : Throwable => error = Some("StartAction: " + e) }
        }
        while (i < actions.size && error.isEmpty) {
            try {
                val a = ser.parseAction(actions(i).replace("&gt;", ">").replace("&lt;", "<"))
                val actor : Option[Faction] = a match { case fa : FactionAction => Option(fa.self) case _ => None }
                var c = cont
                // unwrap transparent continues to see whose decision this is; in a simultaneous
                // MultiAsk take the ask of the faction that made the recorded move
                var guard = 0
                while (c != null && guard < 50 && (c match { case DelayedContinue(_, _) | MultiAsk(_) => true case _ => false })) {
                    c = c match {
                        case DelayedContinue(_, inner) => inner
                        case MultiAsk(asks) => asks.find { case Ask(f, _) => actor.contains(f) case _ => false }.getOrElse(asks.head)
                        case x => x
                    }
                    guard += 1
                }
                val asked : Option[(Faction, $[Action], Int)] = c match {
                    case Ask(faction, raw) if raw.num > 1 =>
                        val choices = leaves(g, raw, a, ser)
                        if (choices.num > 1) Some((faction, choices, indexIn(choices, a, ser))) else None
                    case _ => None
                }
                // A move the pending ask does not offer may be an OUT-OF-TURN move by the faction
                // that made it (sacrifice a High Priest, reveal Elder Signs, Dragon Ascending...),
                // which the client offers from Game.extraActions rather than from the ask.
                val oot : Option[(Faction, $[Action], Int)] =
                    if (asked.exists(_._3 >= 0)) None
                    else actor.filter(f => OutOfTurnMoves && !NotStrategic(a.getClass.getSimpleName)).flatMap { f =>
                        val outOfTurn = !asked.exists(_._1 == f)
                        outOfTurnChoices(g, cont, f, outOfTurn, a, ser).map { ch =>
                            // offered with the in-turn alternatives when it is the actor's own ask
                            val all = asked.filter(_._1 == f).map(_._2).getOrElse($[Action]()) ++ ch
                            (f, all, indexIn(all, a, ser))
                        }.filter(_._3 >= 0)
                    }
                oot.orElse(asked).foreach { case (faction, choices, idx) =>
                    decisions += 1
                    if (idx >= 0) matched += 1
                    if (oot.isDefined) outOfTurnMatched += 1
                    else if (idx < 0 && DebugUnmatched) println(s"UNMATCHED $i ${faction.short}: ${actions(i).take(90)}  | options: ${choices.take(6).map(x => ser.write(x.unwrap).take(45)).mkString("; ")}${if (choices.num > 6) " ..." else ""}")
                    if (idx < 0 && strict) { error = Some(s"illegal move at $i: ${actions(i).take(80)}") }
                    if (error.isEmpty) onDecision(new DecisionPoint(g, faction, choices, idx, i))
                }
                if (error.isEmpty) {
                    val after = i + 1
                    EngineCompat.setReplayNext(g, () => actions.iterator.drop(after)
                        .map(s => ser.parseAction(s.replace("&gt;", ">").replace("&lt;", "<")))
                        .find(x => !x.isVoid && !x.isOutOfTurn).map(_.unwrap))
                    try cont = g.perform(a)._2 finally EngineCompat.setReplayNext(g, () => None)
                    i += 1
                }
            } catch {
                case e : Throwable => error = Some(s"action $i (${actions(i).take(60)}): ${e.getClass.getSimpleName}: ${String.valueOf(e.getMessage).take(120)}")
            }
        }
        val (winners, over) = cont match { case GameOver(ws) => (ws, true) case _ => ($[Faction](), false) }
        ReplayResult(setup, i, actions.size, decisions, matched, winners, over, error)
    }

    /** The Game left by the most recent replay() on this thread (for final-state labels). */
    @volatile var lastGame : Game = null

    /** Setup for a loaded log: recorded if present, else inferred. */
    def setupFor(log : LoadedLog) : Option[GameSetup] = log.setup.orElse(inferSetup(log.actions))

    // JVM-ONLY-BEGIN
    // ---- CLI: check that logs replay on this engine ----------------------------
    //   runMain cws.GameLog <file>...
    def main(args : Array[String]) : Unit = {
        args.foreach { p =>
            val log = load(p)
            setupFor(log) match {
                case None => println(s"${log.name}\tNOSETUP\t${log.actions.size} actions")
                case Some(s) =>
                    val r = replay(s, log.actions, _ => ())
                    val g = lastGame
                    val score = if (g == null) "" else s.seating.map(f => g.players.get(f).map(p => f.short + "=" + p.doom + (if (p.hasAllSB) "*" else "")).getOrElse(f.short + "=?")).mkString(",")
                    println(Seq(log.name, s"rawFallback=$rawFallback overBudget=$explodeOverBudget", s.describe, s"${r.performed}/${r.total}", s"dec=${r.decisions}", s"legal=${r.matched}",
                                if (r.over) "OVER:" + r.winners.map(_.short).mkString(",") else "NOTOVER", score, r.error.getOrElse("")).mkString("\t"))
            }
        }
    }
    // JVM-ONLY-END
}
