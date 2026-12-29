package cws

import hrf.colmat._

// Scoring that depends on how many books a faction has and on the faction itself (owner, 2026-12-29).
//
// A win needs all 6 spellbooks, so each book is worth more than the last. A faction whose books
// depend on something slow can also have INTERIM GOALS: extra credit for the steps toward that
// requirement. Everything is in doom-equivalents. Agree the numbers with the owner; the history is in
// REWARD_CHANGELOG.md. To add a faction, add its goals here and check them with ScoringTest.
object FactionScoring {
    /** End-of-game value of holding 0..6 books. Total 60, as before the change (was 8,8,8,8,12,16). */
    private val BookDoom = Array(0.0, 4.0, 10.0, 18.0, 28.0, 42.0, 60.0)
    def bookDoom(books : Int) : Double = BookDoom(math.max(0, math.min(6, books)))

    /** Share of the move-by-move spellbook weight (WeightsConfig.potSB) earned by 0..6 books.
     *  With potSB = 0.33 the books add 2, 3, 4, 6, 8 and 10 points of 100 (was 5.5 each). */
    private val BookShare = Array(0.0, 2.0, 5.0, 9.0, 15.0, 23.0, 33.0).map(_ / 33.0)
    def bookShare(books : Int) : Double = BookShare(math.max(0, math.min(6, books)))

    /** Elder Signs that lead to a requirement: the extra worth of the 1st, 2nd... sign, and the requirement. */
    private case class ElderSignGoal(steps : Array[Double], req : Requirement) {
        def upTo(n : Int) : Double = steps.take(math.max(0, n)).sum
    }

    /** Tcho-Tcho needs to own 3 Elder Signs at once, the requirement it misses most. In 330 training
     *  games its win rate by signs held was 9% overall, 20% from the 1st, 34% from the 2nd and 51% from
     *  the 3rd: about 6.7, 8.5 and 10.4 doom move by move, with a win worth 0.65 more than a loss. The 1st
     *  and 3rd signs already pay a book (about 5.6 and 8.4 doom), the 2nd pays nothing, so the extras fill
     *  the gaps: 1, 6, 2 (the 2nd held below its 8.5, since strong games also earn more signs). Their
     *  total, 9 doom, stays below what the last book pays. */
    private def elderSignGoal(f : Faction) : Option[ElderSignGoal] = f match {
        case TT => Some(ElderSignGoal(Array(1.0, 6.0, 2.0), TTThreeElderSigns))
        case _  => None
    }

    /** End-of-game value of `earned` Elder Signs: `normal` each, plus the goal's extras for the first ones. */
    def elderSignDoom(f : Faction, earned : Double, normal : Double) : Double = elderSignGoal(f) match {
        case Some(g) => normal * earned + g.upTo(earned.toInt)
        case None    => normal * earned
    }

    /** Move-by-move credit toward the goal. It counts the signs held now, because the requirement is to
     *  own them together: spending one early gives the credit back. Once the requirement is met the
     *  full credit stays, so meeting it, or spending signs afterwards, never lowers the score. */
    def interimDoom(game : Game, f : Faction) : Double = elderSignGoal(f) match {
        case Some(g) =>
            val p = game.players(f)
            if (p.unfulfilled.has(g.req)) g.upTo(p.es.num) else g.steps.sum
        case None    => 0.0
    }
}
