package cws

import hrf.colmat._

// EFFECT features for a candidate action (TT-BRAIN-PLAN-REVIEW 4.B, "better fix").
//
// ActionFeatures describes an action by its NAME (class -> kind slot) and its arguments.
// A name means nothing for an action class the net has never seen, so nothing learned
// from the bot corpus (base factions) can transfer to a new faction's unique actions
// (TT Sycophancy, Fulmination, Hierophants, Dark Rituals; later BB, DC, FM, TB, XSS...).
// This block describes the action by WHAT IT DOES instead: copy the game, perform the
// action on the copy, follow the forced steps straight after it, and record the change
// in quantities every faction shares - power, doom, Elder Signs, spellbooks and open
// requirements, gates, units on the map by type - for the deciding faction and for its
// opponents, plus where control goes next.
//
// Opt-in with CW_EFFECTS=1 (width 0 otherwise, so every existing checkpoint and extract
// cache keeps its layout). The block is appended AFTER the action vector's bias, so a
// checkpoint without it migrates in with zero weights on these inputs (Checkpoint).
//
// Menu steps (a "Move" that only opens the unit picker) have no effect yet and just set
// the "my decision continues" flag; the leaf the player picks inside the menu carries
// the effect. Rolls and Elder Sign draws stop the look-ahead: their outcome is random,
// so only the fact that one is pending is recorded.
//
// Written against the accessors Features already uses, so it compiles on every era
// engine the human corpus is replayed on.
object ActionEffects {

    val enabled : Boolean = sys.env.get("CW_EFFECTS").exists(_.trim == "1")

    // ---- layout (keep in step with `of`) ---------------------------------------------
    // me      0 power  1 doom  2 elder signs  3 spellbooks  4 requirements met
    //         5 gates  6 cultists  7 monsters  8 terrors  9 GOOs  10 my units removed from the map
    // others 11 power 12 doom 13 elder signs 14 spellbooks 15 gates 16 units on map
    //        17 enemy units removed from the map  18 largest single-opponent doom gain
    // next   19 my decision continues  20 another faction decides  21 a battle is under way
    //        22 roll / draw pending    23 game over  24 I am among the winners  25 perform failed
    val Width = 26
    def width : Int = if (enabled) Width else 0

    private val MaxSteps = 40

    // per-faction snapshot: power, doom, es, spellbooks, open requirements, gates, cultists, monsters, terrors, GOOs, on-map total
    private final class Snap(val v : Array[Double])
    private def snap(g : Game, f : Faction) : Snap = {
        val p = g.players(f)
        val s = new Array[Double](11)
        s(0) = p.power
        s(1) = p.doom
        s(2) = p.es.num + p.revealed.num
        s(3) = p.spellbooks.num
        s(4) = f.requirements(g.options).count(r => p.needs(r))
        s(5) = p.allGates.num
        p.units.foreach { u =>
            if (u.region.glyph.onMap) {
                u.uclass.utype match {
                    case Cultist => s(6) += 1
                    case Monster => s(7) += 1
                    case Terror  => s(8) += 1
                    case GOO     => s(9) += 1
                    case _       =>
                }
                s(10) += 1
            }
        }
        new Snap(s)
    }

    // timing, for the cost report (encoding is the hot path once this is on)
    @volatile var calls : Long = 0L
    @volatile var nanos : Long = 0L

    private val devNull = new java.io.PrintStream(new java.io.OutputStream { def write(b : Int) : Unit = () })

    private def isRandom(c : Continue) : Boolean = {
        val n = c.getClass.getSimpleName
        n.startsWith("Roll") || n.startsWith("Draw")
    }

    /** the copy of the game after the last action written on this thread (null if it failed); read right away by NeutralFeatures */
    val lastAfter = new ThreadLocal[Game]()

    /** Write the effect block for `action` (seen by `me` in `game`) into `out` at `base`. */
    def write(game : Game, me : Faction, action : Action, out : Array[Double], base : Int) : Unit = {
        if (!enabled) return
        val t0 = System.nanoTime()
        lastAfter.set(null)
        val fs = game.setup.toList
        val before = fs.map(f => f -> snap(game, f)).toMap
        var failed = false
        var after : Map[Faction, Snap] = before
        var next : Continue = null
        var battleOn = false
        try {
            // guarded: the copy shares the engine's global per-game state (EngineGlobals)
            EngineGlobals.guarded { Console.withOut(devNull) {
                // clone the game and the action together, so the action's references point at the copy
                val (cg, cc) = Cloning.copy(game, Ask(me, List(action)))
                val ca = cc match { case Ask(_, l) if l.nonEmpty => l.head; case _ => action }
                var c : Continue = cg.perform(ca)._2
                var steps = 0
                var going = true
                while (going && steps < MaxSteps) {
                    c match {
                        case Force(a) => c = cg.perform(a)._2; steps += 1
                        case Then(a)  => c = cg.perform(a)._2; steps += 1
                        case DelayedContinue(_, x) => c = x; steps += 1
                        case _ => going = false
                    }
                }
                next = c
                battleOn = cg.battle.isDefined
                after = fs.map(f => f -> snap(cg, f)).toMap
                lastAfter.set(cg)
            } }
        } catch { case _ : Throwable => failed = true }

        if (!failed) {
            val b = before(me).v; val a = after(me).v
            out(base + 0)  = (a(0) - b(0)) / 10.0
            out(base + 1)  = (a(1) - b(1)) / 5.0
            out(base + 2)  = (a(2) - b(2)) / 2.0
            out(base + 3)  = a(3) - b(3)
            out(base + 4)  = b(4) - a(4)                       // requirements met (open count fell)
            out(base + 5)  = a(5) - b(5)
            out(base + 6)  = (a(6) - b(6)) / 3.0
            out(base + 7)  = (a(7) - b(7)) / 3.0
            out(base + 8)  = a(8) - b(8)
            out(base + 9)  = a(9) - b(9)
            out(base + 10) = math.max(0.0, b(10) - a(10)) / 3.0
            var maxDoom = 0.0
            fs.filter(_ != me).foreach { f =>
                val eb = before(f).v; val ea = after(f).v
                out(base + 11) += (ea(0) - eb(0)) / 10.0
                out(base + 12) += (ea(1) - eb(1)) / 5.0
                out(base + 13) += (ea(2) - eb(2)) / 2.0
                out(base + 14) += ea(3) - eb(3)
                out(base + 15) += ea(5) - eb(5)
                out(base + 16) += (ea(10) - eb(10)) / 3.0
                out(base + 17) += math.max(0.0, eb(10) - ea(10)) / 3.0
                maxDoom = math.max(maxDoom, ea(1) - eb(1))
            }
            out(base + 18) = maxDoom / 5.0
            next match {
                case Ask(f, _) => if (f == me) out(base + 19) = 1.0 else out(base + 20) = 1.0
                case MultiAsk(l) => if (l.exists(_.faction == me)) out(base + 19) = 1.0; if (l.exists(_.faction != me)) out(base + 20) = 1.0
                case GameOver(ws) => out(base + 23) = 1.0; if (ws.contains(me)) out(base + 24) = 1.0
                case c if c != null && isRandom(c) => out(base + 22) = 1.0
                case _ =>
            }
            if (battleOn) out(base + 21) = 1.0
        } else out(base + 25) = 1.0

        calls += 1; nanos += System.nanoTime() - t0
        if (debug) {
            val nz = (0 until Width).filter(i => out(base + i) != 0.0).map(i => Names(i) + "=" + ("%.2f".format(out(base + i))))
            println("EFFECT " + me.short + " " + action.unwrap.toString.replaceAll("<[^>]*>", "").take(110) + " -> " + nz.mkString(" "))
        }
    }

    // CW_EFFECTS_DEBUG=1 prints every encoded action with its non-zero effects
    private val debug = sys.env.get("CW_EFFECTS_DEBUG").exists(_.trim == "1")
    val Names = Array("power", "doom", "es", "books", "reqsMet", "gates", "cultists", "monsters", "terrors", "goos", "myLost",
                      "oppPower", "oppDoom", "oppEs", "oppBooks", "oppGates", "oppUnits", "oppLost", "oppMaxDoom",
                      "myTurnGoesOn", "otherDecides", "battle", "randomPending", "gameOver", "iWin", "failed")

    def report : String = if (calls == 0) "effects: off or unused" else f"effects: $calls%d actions, ${nanos / 1e6 / calls}%.2f ms each"
}
