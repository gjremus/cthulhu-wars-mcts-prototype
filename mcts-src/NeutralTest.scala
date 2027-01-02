package cws

import hrf.colmat._

/** Plays CW_FOCUS games without search and checks the NeutralFeatures blocks: the new inputs have zero weights in an older brain, so it must play as before;
 *  prints how many of the new inputs are in use.  runMain cws.NeutralTest <ckpt> <hidden> <games> */
object NeutralTest {
    def main(args : Array[String]) : Unit = {
        val f = SelfPlay.focusFaction.get; val hidden = args(1).toInt; System.setProperty("cw.ckpt.dir", args(0))
        val pm = Checkpoint.loadPolicy(Features.dim, ActionFeatures.dim, hidden).get; val vm = Checkpoint.loadValue(Features.dim, hidden).get
        val s0 = Features.dim - NeutralFeatures.stateWidth; val a0 = ActionFeatures.dim - NeutralFeatures.actionWidth; val k1 = a0 + NeutralFeatures.KindExtra
        var wz = 0; for (j <- 0 until hidden) { for (i <- s0 until Features.dim) if (pm.w1s(j * Features.dim + i) != 0 || vm.w1(j * Features.dim + i) != 0) wz += 1; for (i <- a0 until ActionFeatures.dim) if (pm.w1a(j * ActionFeatures.dim + i) != 0) wz += 1 }
        println(s"state ${Features.dim} (old part $s0) action ${ActionFeatures.dim} (old part $a0); non-zero weights in the new part: $wz; kinds given their own slot: ${ActionFeatures.vocabOverflow} of ${NeutralFeatures.KindExtra}")
        (1 to args(2).toInt).foreach { i =>
            val g = SelfPlay.newGame(); val greedy = new GreedyPolicy(pm); val br = new CycleBreaker(); var dec = 0; var sN = 0L; var aN = 0L
            val moved = scala.collection.mutable.Set[String](); val sSeen = scala.collection.mutable.Set[Int](); val aSeen = scala.collection.mutable.Set[Int]()
            val sample = scala.collection.mutable.ArrayBuffer[String](); val took = scala.collection.mutable.Map[String, Int]().withDefaultValue(0)
            val seat = new DecisionPolicy { def decide(game : Game, who : Faction, as : $[Action]) : Action = {
                val s = Features.of(game, who); dec += 1; for (q <- s0 until s.length) if (s(q) != 0) { sN += 1; sSeen += q - s0 }
                as.foreach { x => val v = ActionFeatures.of(game, who, x); for (q <- a0 until v.length) if (v(q) != 0) { if (q < k1) moved += x.unwrap.getClass.getSimpleName else { aN += 1; aSeen += q - k1 } } }
                val c = br(game, who, as, greedy.decide(game, who, as)); if ((dec % 60 == 0 || c.unwrap.getClass.getSimpleName == "AttackAction") && sample.length < 6) sample += s"   -- ${c.unwrap}\n      " + NeutralFeatures.describe(game, who, s, ActionFeatures.of(game, who, c)); val n = c.unwrap.getClass.getSimpleName; if (Seq("Loyalty", "Independent", "Neutral", "Doomsday").exists(n.contains)) took(n) += 1; c } }
            val (w, cap) = Engine.rolloutCapped(g, Engine.start(g), new MixedPolicy(g.setup.map(x => x -> (if (x == f) seat else (BotPolicy : DecisionPolicy))).toMap), 20000, throwOnCap = false)
            val p = g.players(f)
            sample.foreach(println)
            println(s"game $i ${g.setup.map(_.short).mkString("/")} cards=${g.loyaltyCards.map(_.name).mkString(",")} | decisions $dec new state facts $sN (${sSeen.size} kinds) new action facts $aN (${aSeen.size} kinds) own kind slots: ${moved.mkString(",")}")
            println(s"   doom ${p.doom} books ${p.spellbooks.num}+${p.upgrades.num} owns ${p.loyaltyCards.map(_.name).mkString(",")} others own ${g.setup.filter(_ != f).map(x => x.short + ":" + g.players(x).loyaltyCards.map(_.name).mkString("+")).mkString(" ")} did ${took.mkString(" ")} winners ${w.map(_.short).mkString(",")} cap=$cap")
        }
    }
}
