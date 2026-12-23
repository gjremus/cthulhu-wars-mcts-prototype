package cws

import hrf.colmat._

// Evaluate a per-faction brain against the hand-tuned bots (review item F).
//
//   CW_FOCUS=TT runMain cws.FocusArena <ckptDir> <games> <sims> <hidden> [decisionCap]
//   sims=0 -> greedy policy (no search); otherwise PUCT-MCTS with policy prior + value leaf.
//
// One line per game plus a summary that keeps the outcomes the old reports merged:
//   WIN       GameOver with the brain among the winners (engine applies the 6-spellbook rule)
//   LOSS      GameOver, someone else won
//   NOWINNER  GameOver with no eligible winner
//   UNFINISHED hit the decision cap (never counted as a loss or a win)
// broken down by tribe/variant (TT: Leng / Sarkomand / Tsang from the chosen library).
object FocusArena {
    def variantOf(g : Game, f : Faction) : String = f match {
        case TT =>
            val lib = TTExpansion.ttActiveLibrary
            if (lib.has(Fulmination) || lib.has(DarkRituals)) "Leng"
            else if (lib.has(Doomsday)) "Sarkomand"
            else if (lib.has(Idolatry)) "Tsang"
            else "?"
        case _ => "-"
    }

    def main(args : Array[String]) : Unit = {
        val f = SelfPlay.focusFaction.getOrElse(sys.error("set CW_FOCUS (e.g. CW_FOCUS=TT)"))
        val ckpt = args(0); val games = args(1).toInt; val sims = args(2).toInt; val hidden = args(3).toInt
        val cap = args.lift(4).map(_.toInt).getOrElse(Arena.ArenaDecisionCap)
        System.setProperty("cw.ckpt.dir", ckpt)
        val policy = Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden).getOrElse(sys.error("no policy in " + ckpt))
        val value  = Checkpoint.loadValue(Features.dim, hidden).getOrElse(sys.error("no value in " + ckpt))
        println(s"FocusArena: ${f.short} brain from $ckpt [${Checkpoint.metaLine}] sims=$sims cap=$cap")
        val tally = scala.collection.mutable.Map[(String, String), Int]().withDefaultValue(0)
        // Spellbook diagnosis: per action class, decisions where it was offered vs chosen,
        // and how many games each requirement stayed unfulfilled.
        val offered = scala.collection.mutable.Map[String, Int]().withDefaultValue(0)
        val chosen  = scala.collection.mutable.Map[String, Int]().withDefaultValue(0)
        val unmet   = scala.collection.mutable.Map[String, Int]().withDefaultValue(0)
        val sbHist  = scala.collection.mutable.Map[Int, Int]().withDefaultValue(0)
        (1 to games).foreach { i =>
            val t0 = System.nanoTime()
            val g = SelfPlay.newGame()
            val inner : DecisionPolicy = if (sims <= 0) new GreedyPolicy(policy) else new MCTSPolicy(sims = sims, leaf = PolicyValueEval(policy, value))
            val recent = scala.collection.mutable.Queue[String]()
            val breaker = new CycleBreaker()
            val brain = new DecisionPolicy {
                def decide(game : Game, faction : Faction, actions : $[Action]) : Action = {
                    val a = breaker(game, faction, actions, inner.decide(game, faction, actions))
                    actions.map(_.getClass.getSimpleName).distinct.foreach(k => offered(k) += 1)
                    chosen(a.getClass.getSimpleName) += 1
                    recent.enqueue(a.getClass.getSimpleName + "/" + actions.num); if (recent.size > 400) recent.dequeue()
                    a
                }
            }
            val routing = g.setup.map(s => s -> (if (s == f) brain else (BotPolicy : DecisionPolicy))).toMap
            val (winners, hitCap) = Engine.rolloutCapped(g, Engine.start(g), new MixedPolicy(routing), cap, throwOnCap = false)
            val res = if (hitCap) "UNFINISHED" else if (winners.has(f)) "WIN" else if (winners.isEmpty) "NOWINNER" else "LOSS"
            if (hitCap) println("  stall: brain's last 400 choices (class/#options): " +
                recent.groupBy(identity).toSeq.sortBy(-_._2.size).take(6).map { case (k, v) => s"$k x${v.size}" }.mkString(", "))
            val v = variantOf(g, f)
            tally((v, res)) += 1
            val p = g.players(f)
            p.unfulfilled.foreach(rq => unmet(rq.toString) += 1)
            sbHist(p.spellbooks.num) += 1
            println(s"  reqs-unmet: ${p.unfulfilled.mkString(",")} | es=${p.es.num} rituals=${g.ritualHistory.count(_ == f)}")
            println(f"game $i%3d ${g.setup.map(_.short).mkString("/")}%-14s ${f.short}:$v%-9s $res%-10s doom=${p.doom}%2d sb=${p.spellbooks.num} all6=${p.hasAllSB}%-5s " +
                    s"cycles-broken=${breaker.interventions} field=${g.setup.map(s => s.short + "=" + g.players(s).doom).mkString(",")} winners=${winners.map(_.short).mkString(",")} turn=${g.turn} " +
                    f"(${(System.nanoTime() - t0) / 1e9}%.0fs)")
        }
        println(s"\nspellbook count histogram: ${sbHist.toSeq.sorted.map { case (k, v) => s"$k:$v" }.mkString(" ")}")
        println("requirement unmet in N games:"); unmet.toSeq.sortBy(-_._2).foreach { case (k, v) => println(f"  $k%-28s $v") }
        println("action class: offered-decisions / chosen (TT-specific + key):")
        offered.toSeq.sortBy(-_._2).foreach { case (k, v) => println(f"  $k%-45s $v%6d / ${chosen(k)}%6d") }
        println("\nsummary (variant result count):")
        tally.toSeq.sortBy(_._1).foreach { case ((v, r), n) => println(f"  $v%-10s $r%-10s $n") }
        val n = tally.values.sum; val w = tally.collect { case ((_, "WIN"), c) => c }.sum
        val fin = tally.collect { case ((_, r), c) if r != "UNFINISHED" => c }.sum
        println(f"  WIN $w/$n overall, $w/$fin of finished games")
    }
}
