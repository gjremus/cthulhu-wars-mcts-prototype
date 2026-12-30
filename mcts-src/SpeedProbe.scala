package cws

import hrf.colmat._

/** Replays a recorded game and measures the brain on it. Shared by the JVM and the browser build
 *  (brain-browser/), so the two can be checked against each other and timed on the same positions.
 *    parity: one line per decision with the value net's and the policy net's outputs
 *    speed:  a real search at every Nth decision, timed */
object SpeedProbe {
    private val quiet = new java.io.PrintStream(new java.io.OutputStream { def write(b : Int) : Unit = () })

    private def eachDecision(log : LoadedLog, me : Faction, watch : Game => Unit)(f : (Int, GameLog.DecisionPoint) => Unit) : ReplayResult = {
        val setup = GameLog.setupFor(log).getOrElse(sys.error("no setup for " + log.name))
        var n = 0
        GameLog.replay(setup, log.actions, dp => if (dp.faction == me && dp.chosen >= 0) {   // the real menus, not the out-of-turn offers
            if (n == 0) watch(dp.game)
            f(n, dp); n += 1
        })
    }

    def parity(log : LoadedLog, me : Faction, policy : PolicyModel, value : ValueNet, watch : Game => Unit, out : String => Unit) : Unit = {
        val r = Console.withOut(quiet) { eachDecision(log, me, watch) { (n, dp) =>
            val g = dp.game
            val x = Features.of(g, me)
            val p = policy.policy(x, dp.choices.toArray.map(a => ActionFeatures.of(g, me, a)))
            out(s"$n ${dp.index} ${dp.choices.num} ${dp.chosen} v=${fmt(value.eval(g, me))} p=${p.map(fmt).mkString(",")}")
        } }
        out(s"END ${r.performed}/${r.total} ${r.error.getOrElse("")}")
    }
    private def fmt(d : Double) : String = (math.round(d * 1e6) / 1e6).toString

    /** out(decision number, position in the log, legal moves, seconds) */
    def speed(log : LoadedLog, me : Faction, policy : PolicyModel, value : ValueNet, sims : Int, every : Int, offset : Int,
              watch : Game => Unit, out : (Int, Int, Int, Double) => Unit) : Unit = {
        val search = new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value))
        Console.withOut(quiet) { eachDecision(log, me, watch) { (n, dp) =>
            if (n % every == offset) {
                val t = System.nanoTime()
                search.decide(dp.game, me, dp.choices)
                out(n, dp.index, dp.choices.num, (System.nanoTime() - t) / 1e9)
            }
        } }
    }

    // JVM-ONLY-BEGIN
    /** runMain cws.SpeedProbe <ckptDir> <hidden> parity <trace> | speed <trace> <sims> <every> <offset> | setup <trace>  (with CW_FOCUS etc. set) */
    def main(args : Array[String]) : Unit = {
        val stdout = Console.out
        val me = SelfPlay.focusFaction.getOrElse(sys.error("set CW_FOCUS"))
        System.setProperty("cw.ckpt.dir", args(0))
        val log0 = GameLog.load(args(3))
        // CW_SEATS=GC,TT,CC,YS when the seating cannot be inferred from the log
        val setup = sys.env.get("CW_SEATS").map(t => GameSetup(t.split(",").toList.map(c => Serialize.parseFaction(c).get), List(MapEarth35), true)).orElse(GameLog.setupFor(log0))
        val log = LoadedLog(log0.name, setup, log0.actions)
        def say(s : String) : Unit = { stdout.println(s); stdout.flush() }
        if (args(2) == "setup") { say(setup.get.seating.map(_.short).mkString(",")); return }
        val policy = Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, args(1).toInt).get
        val value = Checkpoint.loadValue(Features.dim, args(1).toInt).get
        args(2) match {
            case "parity" => parity(log, me, policy, value, _ => (), say)
            case "speed"  =>
                var tot = 0.0; var k = 0
                speed(log, me, policy, value, args(4).toInt, args(5).toInt, args(6).toInt, _ => (), (n, i, c, s) => {
                    tot += s; k += 1; say(f"$n $i $c $s%.3f") })
                say(f"MEAN ${tot / k}%.3f s over $k decisions; ${ActionEffects.report}")
        }
    }
    // JVM-ONLY-END
}
