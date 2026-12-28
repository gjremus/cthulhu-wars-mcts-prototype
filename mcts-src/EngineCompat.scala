package cws

import hrf.colmat._

// Adapts the brain to the stock fork engine (gjremus/cthulhu-wars, homebrew branch).
//
// The old Mac-only `engine-copy/` carried two local engine edits that were never
// pushed to the fork: a persistent `Game.phase` marker (0..4) and the DS chaos-gate
// state moved from the `DS` singleton onto `Game`.  The harness now compiles the
// pinned fork engine, so those members are provided here instead.
//
//   import EngineCompat._   (in files that use game.phase / chaosGateRegions)
object EngineCompat {
    // Phase index used by the encoder's phase one-hot:
    //   0 setup, 1 action, 2 gather power, 3 first-player, 4 doom
    // The stock engine has no first-player flag; that step is reported as gather (2)
    // while gatherPowerPhase is still set, otherwise action (1).
    def phaseOf(g : Game) : Int =
        if (g.factions.isEmpty || g.starting.size < g.factions.size) 0
        else if (g.doomPhase) 4
        else if (g.gatherPowerPhase) 2
        else 1

    implicit class GameCompatOps(val g : Game) extends AnyVal {
        def phase : Int = phaseOf(g)
        // Engines before the per-game state change (Homebrew v2.723) keep these on the DS object.
        // On newer engines Game has its own members, which win over these, so they are never called.
        def chaosGateRegions : $[Region] = onDS("chaosGateRegions").asInstanceOf[$[Region]]
        def azathothTrack : Int = onDS("azathothTrack").asInstanceOf[Int]
    }

    private def onDS(name : String) : Any = DS.getClass.getMethod(name).invoke(DS)

    /** The faction's books in play in `g`. Compiles on engines where `library` takes the game and on
     *  older ones where it does not (tt-corpus/tools/era-extract.sh builds against those). */
    def libraryOf(g : Game, f : Faction) : $[Spellbook] = { implicit val game : Game = g; f.library }

    /** Tell the engine which recorded action follows the one about to be performed (Homebrew v2.724+:
     *  Game.replayNext). It uses this to replay logs made when the Watcher's Decay was rolled at the end
     *  of the Doom Phase. Clear with `None` after performing. Does nothing on older engines. */
    def setReplayNext(g : Game, next : () => Option[Action]) : Unit = replayNextSetter.foreach(_.invoke(g, next))
    private lazy val replayNextSetter : Option[java.lang.reflect.Method] =
        classOf[Game].getMethods.find(_.getName == "replayNext_$eq")
}
