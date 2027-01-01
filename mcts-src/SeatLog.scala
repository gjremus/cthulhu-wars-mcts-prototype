package cws

import hrf.colmat._

/** Plays full games with the engine's own game log, the brain in the CW_FOCUS seat without search and the
 *  tuned bots in the others (the same games FocusArena plays for a CW_SEED), and writes one plain text log a game.
 *    runMain cws.SeatLog <ckpt> <hidden> <games> <outDir> */
object SeatLog {
    def main(args : Array[String]) : Unit = {
        val f = SelfPlay.focusFaction.get; val hidden = args(1).toInt; new java.io.File(args(3)).mkdirs()
        System.setProperty("cw.ckpt.dir", args(0))
        val policy = Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden).get
        (1 to args(2).toInt).foreach { i =>
            val g = SelfPlay.newGameLogged(); val inner = new GreedyPolicy(policy); val breaker = new CycleBreaker()
            val brain = new DecisionPolicy { def decide(game : Game, who : Faction, as : $[Action]) : Action = breaker(game, who, as, inner.decide(game, who, as)) }
            val lines = scala.collection.mutable.ArrayBuffer[String]()
            val sink : (Action, $[String]) => Unit = (_, ls) => lines ++= ls.toList
            val s0 = Engine.startLogged(g, sink)
            val (winners, cap, _, log) = Engine.rolloutLogged(g, s0, new MixedPolicy(g.setup.map(s => s -> (if (s == f) brain else (BotPolicy : DecisionPolicy))).toMap), Arena.ArenaDecisionCap)
            lines ++= log.toList
            val p = new java.io.PrintWriter(s"${args(3)}/game-$i.txt")
            lines.foreach(l => p.println(l.replaceAll("<[^>]*>", "").replace("&nbsp;", " ")))
            p.close()
            println(s"game $i ${g.setup.map(s => s.short + "=" + g.players(s).doom + "/" + g.players(s).spellbooks.num).mkString(" ")} winners=${winners.map(_.short).mkString(",")} cap=$cap")
        }
    }
}
