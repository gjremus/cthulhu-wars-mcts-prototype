package cws

import hrf.colmat._

// Diagnostic: does the search's lookahead change the brain's choice, or does it just echo the
// policy prior? At every focus-faction decision with 3+ options, compares the policy prior with
// the root visit distribution and the spread of child Q values against the exploration bonus.
//
//   CW_FOCUS=TT runMain cws.SearchProbe <ckptDir> <games> <sims> <hidden> [c]
object SearchProbe {
    def main(args : Array[String]) : Unit = {
        val f = SelfPlay.focusFaction.getOrElse(sys.error("set CW_FOCUS"))
        val ckpt = args(0); val games = args(1).toInt; val sims = args(2).toInt; val hidden = args(3).toInt
        val c = args.lift(4).map(_.toDouble).getOrElse(MCTS.DefaultC)
        System.setProperty("cw.ckpt.dir", ckpt)
        val policy = Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden).getOrElse(sys.error("no policy"))
        val value  = Checkpoint.loadValue(Features.dim, hidden).getOrElse(sys.error("no value"))
        var n = 0; var sameAsPrior = 0; var visitedAll = 0
        var sumQSpread = 0.0; var sumBonus = 0.0; var sumTV = 0.0; var sumK = 0.0; var sumRootV = 0.0
        val qSpreads = scala.collection.mutable.ArrayBuffer[Double]()
        (1 to games).foreach { gi =>
            val g = SelfPlay.newGame()
            val search = new MCTSPolicy(sims = sims, c = c, leaf = PolicyValueEval(policy, value))
            val brain = new DecisionPolicy {
                def decide(game : Game, faction : Faction, actions : $[Action]) : Action = {
                    val a = search.decide(game, faction, actions)
                    val root = search.lastRootNode
                    if (root != null && root.nChildren >= 3) {
                        val K = root.nChildren
                        val st = Features.of(game, faction)
                        val prior = policy.policy(st, actions.toArray.map(x => ActionFeatures.of(game, faction, x)))
                        val tot = root.childN.sum.toDouble
                        val visit = root.childN.map(_ / tot)
                        val tv = 0.5 * (0 until K).map(i => math.abs(visit(i) - prior(i))).sum
                        val qs = (0 until K).filter(root.childN(_) > 0).map(i => root.childW(i) / root.childN(i))
                        val spread = if (qs.size >= 2) qs.max - qs.min else 0.0
                        val pmax = prior.indices.maxBy(prior)
                        // exploration bonus of the top-prior move at the end of search
                        val bonus = c * prior(pmax) * math.sqrt(root.totalN) / (1 + root.childN(pmax))
                        n += 1; if (root.mostVisited == pmax) sameAsPrior += 1
                        if (root.childN.forall(_ > 0)) visitedAll += 1
                        sumQSpread += spread; sumBonus += bonus; sumTV += tv; sumK += K; sumRootV += value.eval(game, faction)
                        qSpreads += spread
                    }
                    a
                }
            }
            val routing = g.setup.map(s => s -> (if (s == f) brain else (BotPolicy : DecisionPolicy))).toMap
            Engine.rolloutCapped(g, Engine.start(g), new MixedPolicy(routing), Arena.ArenaDecisionCap, throwOnCap = false)
            println(f"game $gi done, decisions probed so far $n")
        }
        val sq = qSpreads.sorted
        def pct(p : Double) = if (sq.isEmpty) 0.0 else sq(((sq.size - 1) * p).toInt)
        println(f"\nSearchProbe sims=$sims c=$c%.2f  decisions(3+ options)=$n  avg options=${sumK / n}%.1f")
        println(f"  search picked the policy's top move:     ${100.0 * sameAsPrior / n}%.1f%%")
        println(f"  every option visited at least once:       ${100.0 * visitedAll / n}%.1f%%")
        println(f"  visit dist vs prior (total variation):    ${sumTV / n}%.3f   (0 = search adds nothing)")
        println(f"  Q spread across moves (max-min): avg ${sumQSpread / n}%.4f  median ${pct(0.5)}%.4f  p90 ${pct(0.9)}%.4f")
        println(f"  exploration bonus of top-prior move:      ${sumBonus / n}%.4f")
        println(f"  value net at root (avg):                  ${sumRootV / n}%.4f   (1 doom = 0.005)")
    }
}
