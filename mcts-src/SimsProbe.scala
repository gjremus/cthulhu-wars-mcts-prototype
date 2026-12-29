package cws

import hrf.colmat._

// Can the search run with fewer simulations without choosing worse moves?
//
//   CW_FOCUS=TT runMain cws.SimsProbe <ckptDir> <games> <fullSims> <fewSims> <hidden> [decisionsPerGame]
//
// Games are played by the full-sims brain against the bots. At a sample of its decisions with 3+
// options, two more searches run on the same position: another full-sims one (the control: how much
// two equal searches differ) and one with few sims. Reported for each against the first search:
//   same move   how often the most-visited move is the same
//   TV          distance between the visit distributions (what the policy net is trained on)
//   regret      how much worse the chosen move is by the first search's own value estimates
object SimsProbe {
    private final class Tally { var n = 0; var same = 0; var tv = 0.0; var regret = 0.0; var regretN = 0; var secs = 0.0 }

    def main(args : Array[String]) : Unit = {
        val f = SelfPlay.focusFaction.getOrElse(sys.error("set CW_FOCUS"))
        val ckpt = args(0); val games = args(1).toInt; val full = args(2).toInt; val few = args(3).toInt; val hidden = args(4).toInt
        val perGame = args.lift(5).map(_.toInt).getOrElse(60)
        System.setProperty("cw.ckpt.dir", ckpt)
        val policy = Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden).getOrElse(sys.error("no policy in " + ckpt))
        val value  = Checkpoint.loadValue(Features.dim, hidden).getOrElse(sys.error("no value in " + ckpt))
        println(s"SimsProbe: ${f.short} from $ckpt [${Checkpoint.metaLine}] full=$full few=$few games=$games")
        val control = new Tally; val test = new Tally; var refSecs = 0.0; var refN = 0

        def report() : Unit = {
            println(f"  first search ($full sims): ${refSecs / math.max(refN, 1)}%.2f s per decision")
            List((s"$full again", control), (s"$few sims", test)).foreach { case (name, t) =>
                val n = math.max(t.n, 1)
                println(f"  $name%-12s n=${t.n}%4d  same move ${100.0 * t.same / n}%.1f%%  TV ${t.tv / n}%.3f  regret ${t.regret / math.max(t.regretN, 1)}%.5f (1 doom = 0.005)  ${t.secs / n}%.2f s")
            }
        }

        def one(gi : Int) : Unit = {
            val g = SelfPlay.newGame()
            val rng = new scala.util.Random(gi)
            def search(sims : Int) = new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value))
            val ref = search(full); val again = search(full); val less = search(few)
            var probed = 0
            val brain = new DecisionPolicy {
                def decide(game : Game, faction : Faction, actions : $[Action]) : Action = {
                    val t0 = System.nanoTime()
                    val a = ref.decide(game, faction, actions)
                    val dt = (System.nanoTime() - t0) / 1e9
                    val r = ref.lastRootNode
                    if (r != null && r.nChildren >= 3 && probed < perGame && rng.nextInt(3) == 0) {
                        probed += 1
                        val rn = r.childN.clone; val rw = r.childW.clone; val best = r.mostVisited; val tot = rn.sum.toDouble
                        SimsProbe.synchronized { refSecs += dt; refN += 1 }
                        List((control, again), (test, less)).foreach { case (t, s) =>
                            val t1 = System.nanoTime()
                            s.decide(game, faction, actions)
                            val d1 = (System.nanoTime() - t1) / 1e9
                            val o = s.lastRootNode
                            if (o != null && o.nChildren == rn.length) SimsProbe.synchronized {
                                val m = o.mostVisited; val ot = o.childN.sum.toDouble
                                t.n += 1; t.secs += d1
                                if (m == best) t.same += 1
                                t.tv += 0.5 * rn.indices.map(i => math.abs(rn(i) / tot - o.childN(i) / ot)).sum
                                if (rn(m) > 0 && rn(best) > 0) { t.regret += math.max(0.0, rw(best) / rn(best) - rw(m) / rn(m)); t.regretN += 1 }
                            }
                        }
                    }
                    a
                }
            }
            val routing = g.setup.map(s => s -> (if (s == f) brain else (BotPolicy : DecisionPolicy))).toMap
            Engine.rolloutCapped(g, Engine.start(g), new MixedPolicy(routing), Arena.ArenaDecisionCap, throwOnCap = false)
            SimsProbe.synchronized { println(s"game $gi done: probed $probed"); report() }
        }
        import scala.collection.parallel.CollectionConverters._
        (1 to games).par.foreach(one)
        println("FINAL"); report()
    }
}
