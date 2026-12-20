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
        // DS state lives on the DS singleton in the stock engine (reset by new Game()).
        // NB: a reflection clone of Game does NOT copy it - see TT-BRAIN-PLAN-REVIEW A4.
        def chaosGateRegions : $[Region] = DS.chaosGateRegions
        def azathothTrack : Int = DS.azathothTrack
    }
}
