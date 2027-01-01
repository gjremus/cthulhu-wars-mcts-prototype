package cws

import hrf.colmat._
import java.io._
import java.nio.{ByteBuffer, ByteOrder}

/** Self-play for one faction's brain, written as BulkTrain records: the brain plays the CW_FOCUS seat with a search
 *  against the tuned bots. Each of its decisions is stored with the move the search visited most (the policy target)
 *  and the usual training label (Outcome.valueShaped blended with the position's own score, as in SelfPlay.playGame).
 *    runMain cws.BulkSelfPlay <ckpt> <outDir> <hidden> <games> <sims> --shard i/n [--explore 0.05]
 *  Games won go to <outDir>/win, the others to <outDir>/loss. A share `explore` of the moves played is drawn from the
 *  search's visit counts instead of taking the top one; the stored target is always the top one. */
object BulkSelfPlay {
    def main(args : Array[String]) : Unit = {
        def opt(k : String) = { val i = args.indexOf(k); if (i >= 0) Some(args(i + 1)) else None }
        val f = SelfPlay.focusFaction.getOrElse(sys.error("set CW_FOCUS"))
        val hidden = args(2).toInt; val games = args(3).toInt; val sims = args(4).toInt
        val Array(si, sn) = opt("--shard").getOrElse("0/1").split("/").map(_.toInt); val explore = opt("--explore").map(_.toDouble).getOrElse(0.05)
        System.setProperty("cw.ckpt.dir", args(0))
        val policy = Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden).getOrElse(sys.error("no policy in " + args(0)))
        val value  = Checkpoint.loadValue(Features.dim, hidden).getOrElse(sys.error("no value in " + args(0)))
        val buf = ByteBuffer.allocate(1 << 25).order(ByteOrder.LITTLE_ENDIAN)
        val dirs = Seq("win", "loss").map(d => new File(args(1), d)); dirs.foreach(_.mkdirs())
        val sinks = dirs.map(d => new Sink(d, "train", si, buf))
        def sidecars() : Unit = dirs.foreach { d =>
            ActionFeatures.saveVocab(new File(d, f"kinds-$si%02d.txt"))
            val pw = new PrintWriter(new File(d, f"dims-$si%02d.txt")); pw.println(s"${Features.dim} ${ActionFeatures.dim} ${ActionFeatures.KindSlots} ${ActionEffects.width}"); pw.close()
        }
        val rnd = new java.util.Random(sys.env.get("CW_SEED").map(_.toLong).getOrElse(7L) * 31 + si)
        var wins = 0; var all6 = 0; var errors = 0; var changed = 0L; var dec = 0L; val t0 = System.nanoTime()
        (1 to games).foreach { i =>
            val g = SelfPlay.newGame(); val traj = new Trajectory(g.setup); val breaker = new CycleBreaker()
            val mcts = new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value))
            val rec = scala.collection.mutable.ArrayBuffer[PolicyTarget](); mcts.recorder = rec
            val exs = scala.collection.mutable.ArrayBuffer[(Example, PolicyTarget, Int)](); var n = 0
            val seat = new DecisionPolicy {
                def decide(game : Game, fac : Faction, actions : $[Action]) : Action = {
                    val ex = new Example(null, fac); ex.potential = Outcome.statePotential(game, fac)
                    rec.clear()
                    val a = mcts.decide(game, fac, actions)
                    val t = rec.headOption.orNull
                    if (t == null) return breaker(game, fac, actions, a)
                    exs += ((ex, t, n)); dec += 1
                    val z = policy.logits(t.state, t.actions); if (z.indexOf(z.max) != t.visits.indexOf(t.visits.max)) changed += 1
                    // the search may have dropped no-op gate swaps, so explore only when its list is the full one
                    val b = if (rnd.nextDouble() < explore && t.visits.length == actions.num) {
                        var u = rnd.nextDouble(); var k = 0; while (k < t.visits.length - 1 && u >= t.visits(k)) { u -= t.visits(k); k += 1 }; actions(k)
                    } else a
                    breaker(game, fac, actions, b)
                }
            }
            val table = new DecisionPolicy {
                def decide(game : Game, fac : Faction, actions : $[Action]) : Action = { traj.observe(game); val a = if (fac == f) seat.decide(game, fac, actions) else BotPolicy.decide(game, fac, actions); n += 1; a }
            }
            try {
                val (w, capped) = Engine.rolloutCapped(g, Engine.start(g), table, Arena.ArenaDecisionCap, throwOnCap = false)
                val won = w.has(f) && g.players(f).hasAllSB     // a win needs all 6 spellbooks
                val terminal = if (w.has(f) && !won) 0.0 else Outcome.valueShaped(g, w, f, traj.score(g).getOrElse(f, 0.0))
                exs.foreach { case (e, t, at) =>
                    val label = if (e.potential < 0.0) terminal else Outcome.progressBlended(e.potential, terminal, at.toDouble / math.max(1, n))
                    BulkPack.record(buf, f, label, t.state, new PolicyExample(t.state, t.actions, t.visits.indexOf(t.visits.max)))
                    sinks(if (won) 0 else 1).write()
                }
                if (won) wins += 1; if (g.players(f).hasAllSB) all6 += 1
                println(f"game $i%3d ${g.setup.map(s => s.short + "=" + g.players(s).doom + "/" + g.players(s).spellbooks.num).mkString(" ")} winners=${w.map(_.short).mkString(",")} won=$won capped=$capped label=$terminal%.2f decisions=${exs.size} ${(System.nanoTime() - t0) / 1e9}%.0fs")
            } catch { case e : Throwable => errors += 1; println(s"GAMEERROR $i $e"); e.printStackTrace() }
            if (i % 5 == 0) sidecars()
        }
        sinks.foreach(_.close()); sidecars()
        println(f"DONE games=$games all6=$all6 wins=$wins errors=$errors decisions=$dec searchChanged=${100.0 * changed / math.max(1L, dec)}%.1f%% win=${sinks(0).recs} loss=${sinks(1).recs}")
    }
}
