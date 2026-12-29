package cws

import hrf.colmat._

// runMain cws.ScoringTest : checks FactionScoring and how Outcome uses it.
object ScoringTest {
    def main(args : Array[String]) : Unit = {
        var bad = 0
        def ok(what : String, c : Boolean) : Unit = { println((if (c) "ok   " else "FAIL ") + what); if (!c) bad += 1 }
        def near(a : Double, b : Double) = math.abs(a - b) < 1e-9
        import FactionScoring._
        val steps = (1 to 6).map(n => bookDoom(n) - bookDoom(n - 1))
        ok(s"book values $steps", steps.toList == List(4.0, 6.0, 8.0, 10.0, 14.0, 18.0))
        ok("6 books total 60 doom and the whole move-by-move share", near(bookDoom(6), 60) && near(bookShare(6), 1) && near(bookShare(0), 0))
        ok("each book worth more than the last, move by move", (2 to 6).forall(n => bookShare(n) - bookShare(n - 1) > bookShare(n - 1) - bookShare(n - 2)))
        ok("TT signs pay 1, 6, 2 extra, then 1.66", near(elderSignDoom(TT, 1, 1.66), 2.66) && near(elderSignDoom(TT, 2, 1.66), 10.32) && near(elderSignDoom(TT, 3, 1.66), 13.98) && near(elderSignDoom(TT, 5, 1.66), 17.3))
        ok("other factions keep 1.66 per sign", near(elderSignDoom(GC, 3, 1.66), 4.98))

        val g = new Game(EarthMap4v35, GameLog.track(4), $(GC, TT, CC, YS), false, $(MapEarth35))
        val p = g.players(TT)
        val v0 = Outcome.statePotential(g, TT); val gc0 = Outcome.statePotential(g, GC)
        ok("no signs: no interim credit", near(interimDoom(g, TT), 0))
        p.es = $(ElderSign(1), ElderSign(1))
        val v2 = Outcome.statePotential(g, TT)
        ok("two signs held: 7 doom of credit", near(interimDoom(g, TT), 7) && near(v2 - v0, 7 * WeightsConfig.potDoom / 30))
        ok("all interim credit is worth less than the last book", 9 * WeightsConfig.potDoom / 30 < WeightsConfig.potSB * (bookShare(6) - bookShare(5)))
        p.es = $(ElderSign(1), ElderSign(1), ElderSign(1)); val v3 = Outcome.statePotential(g, TT)
        p.unfulfilled = p.unfulfilled.%(_ != TTThreeElderSigns); val met = Outcome.statePotential(g, TT)
        p.es = $; val spent = Outcome.statePotential(g, TT)
        ok("meeting the requirement keeps the credit, and so does spending later", near(met, v3) && near(spent, v3))
        ok("other factions get no interim credit", near(interimDoom(g, GC), 0) && near(Outcome.statePotential(g, GC), gc0))

        p.doom = 25
        val without = Outcome.valueShaped(g, $(CC), TT, 0.5)
        p.unfulfilled = $; val withSix = Outcome.valueShaped(g, $(CC), TT, 0.5)
        ok(f"placement bonus only with all 6 books ($without%.3f, $withSix%.3f)", near(without, 0.35) && near(withSix, 0.65))
        ok("a winner scores 1, whatever the rest", near(Outcome.valueShaped(g, $(TT), TT, 0.1), 1))
        println(if (bad == 0) "PASS" else s"$bad FAILED"); if (bad > 0) sys.exit(1)
    }
}
