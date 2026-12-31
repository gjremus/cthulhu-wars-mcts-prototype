package cws

import hrf.colmat._

// Why does an imitation-trained brain play worse than its move-match rate suggests?
//   CW_FOCUS=GC runMain cws.SeatProbe <ckpt> <games> <hidden> <drive: bot|brain>
// At each decision of the focus seat, compare the brain's pick with what the bot would do in the
// same position. drive=bot: the bot's move is played (its own positions, as in training);
// drive=brain: the brain's move is played (the positions the brain gets itself into).
object SeatProbe {
    def main(args : Array[String]) : Unit = {
        val f = SelfPlay.focusFaction.get; val brainDrives = args(3) == "brain"
        System.setProperty("cw.ckpt.dir", args(0))
        val pm = Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, args(2).toInt).get
        val rec = scala.collection.mutable.Map[String, Array[Double]]()
        val conf = scala.collection.mutable.Map[(String, String), Int]().withDefaultValue(0)
        var n = 0; var ok = 0; var nll = 0.0; var absent = 0; var all6 = 0; var wins = 0
        val byRound = scala.collection.mutable.Map[Int, (Int, Int)]().withDefaultValue((0, 0))
        def nm(a : Action) = a.unwrap.getClass.getSimpleName
        (1 to args(1).toInt).foreach { _ =>
            val g = SelfPlay.newGame(); val breaker = new CycleBreaker()
            val seat = new DecisionPolicy {
                def decide(game : Game, fac : Faction, actions : $[Action]) : Action = {
                    val bot = BotPolicy.decide(game, fac, actions)
                    val acts = actions.toArray
                    val z = pm.policy(Features.of(game, fac), acts.map(a => ActionFeatures.of(game, fac, a)))
                    val pick = acts(z.indexOf(z.max)); val bi = acts.indexWhere(a => a == bot || a.unwrap == bot.unwrap)
                    if (bi < 0) absent += 1
                    else {
                        n += 1; val hit = bi == z.indexOf(z.max); if (hit) ok += 1; nll -= math.log(math.max(1e-9, z(bi)))
                        val r = rec.getOrElseUpdate(nm(bot), new Array[Double](3)); r(0) += 1; if (hit) r(1) += 1; r(2) += z(bi)
                        if (!hit) conf((nm(bot), nm(pick))) += 1
                        val (a, b) = byRound(game.turn); byRound(game.turn) = (a + 1, b + (if (hit) 1 else 0))
                    }
                    if (brainDrives) breaker(game, fac, actions, pick) else bot
                }
            }
            val routing = g.setup.map(s => s -> (if (s == f) seat else (BotPolicy : DecisionPolicy))).toMap
            val (w, _) = Engine.rolloutCapped(g, Engine.start(g), new MixedPolicy(routing), 4000, throwOnCap = false)
            if (g.players(f).hasAllSB) all6 += 1; if (w.has(f)) wins += 1
        }
        println(f"PROBE ${f.short} drive=${args(3)} games ${args(1)} all6 $all6 wins $wins decisions $n agree ${100.0 * ok / n}%.1f%% nll ${nll / n}%.3f bot-move-not-offered $absent")
        println("  by round " + byRound.toSeq.sortBy(_._1).map { case (t, (a, b)) => f"$t:${100.0 * b / a}%.0f" }.mkString(" "))
        rec.toSeq.sortBy(-_._2(0)).take(24).foreach { case (k, r) => println(f"  bot plays $k%-36s ${r(0).toInt}%5d  brain agrees ${100 * r(1) / r(0)}%3.0f%%  gives it ${100 * r(2) / r(0)}%3.0f%%") }
        println("  most common differences (bot -> brain): "); conf.toSeq.sortBy(-_._2).take(25).foreach { case ((a, b), c) => println(f"    $a%-34s -> $b%-34s $c") }
    }
}
