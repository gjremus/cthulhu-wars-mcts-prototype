package cws

import hrf.colmat._

/** Browser twin of mcts-src/EngineCompat.scala, without its support for old engines. */
object EngineCompat {
    def phaseOf(g : Game) : Int =
        if (g.factions.isEmpty || g.starting.size < g.factions.size) 0
        else if (g.doomPhase) 4
        else if (g.gatherPowerPhase) 2
        else 1
    implicit class GameCompatOps(val g : Game) extends AnyVal { def phase : Int = phaseOf(g) }
    def libraryOf(g : Game, f : Faction) : $[Spellbook] = { implicit val game : Game = g; f.library }
    def setReplayNext(g : Game, next : () => Option[Action]) : Unit = g.replayNext = next
}
