# Engine patches applied by the harness

`fetch-engine.sh` exports the pinned fork commit (`../ENGINE_COMMIT`) and then applies these
patches in order with `patch -p1`. Set `CW_NO_ENGINE_PATCHES=1` to build the stock engine.
They are harness-side until they are merged into the fork. Once one is merged and
`ENGINE_COMMIT` moves past it, delete the patch.

## Merged upstream: 0001 and 0003 (per-game DS, TS and TT state)
Dropped when `ENGINE_COMMIT` moved to Homebrew v2.724, which has the same change (v2.723, e37a5465).
Kept here for the reasons behind it. Test: `runMain cws.PerGameStateTest` (`build/engine-tests`).

### 0001-tt-per-game-state.patch
`TTExpansion` (FactionTT.scala) kept per-game state on a global object:
`darkRitualsFlipped`, `ttUbboEverAwakened`, `ttUbboFulminated`, `ttFulminationPending`,
`ttActiveLibrary`. `new Game()` reset the DS and TS singletons but not these. Consequences:
- A second game in the same JVM (self-play, arena, corpus replay) inherited the previous
  game's flags, e.g. `ttUbboFulminated = true` hides Fulmination. Replaying the TT corpus gave
  different results depending on which game ran first (1006, 797 and 1057 failed or passed by
  order).
- MCTS clones share the singleton with the real game, so search could change TT state.
- **Live games:** undo rebuilds a `Game` and replays the log, but these flags kept their
  post-undo values.

The fix moves the four mid-game flags onto `Game` (`game.ttDarkRitualsFlipped`,
`game.ttUbboEverAwakened`, `game.ttUbboFulminated`, `game.ttFulminationPending`). It also
resets `TTExpansion.ttActiveLibrary` in the `Game` constructor, as is already done for DS.
`Faction.library` has no `Game` in scope, and the library is fixed once the tribe is chosen.

Resetting `ttActiveLibrary` in the constructor turned out to be harmful with parallel games;
0003 replaces it and moves the DS and TS state too. `solo/HB/` (separate homebrew copy) is not touched.

## 0002-serialize-zero-param-case-class.patch
`Serialize.parseExpr` reads a zero-argument call `X()` by looking up an object named `X`
first. For a zero-parameter **case class** such as `TIPayPowerDoomMainAction()`, that
lookup finds the case class's companion object. The parser returns the companion, and
`parseAction` then fails with a ClassCastException. Every game where Tindalos paid power
and doom for that spellbook fails to load on the JVM (TT corpus game 934, at action 437).
The live browser client is not affected: the CWO session loaded game 947, which has this
action, without errors. So the patch stays here and is not needed upstream. The fix skips companion objects, which are `AbstractFunction0`, so the
existing fallback builds the case class. `tt-corpus/tools/era-extract.sh` applies the same
one-line fix to the old engine versions it builds.

### 0003-ds-ts-tt-per-game-state.patch
Moves the rest of the per-game state off the engine's singletons and onto `Game`:
- DS: `azathothTrack`, `azathothDieRoll`, `chaosGateRegions`, `dsStartingDecided`.
- TS: `shepherdDoneThisGather`, `pgrLastFaction`, `pureDHRitualsDone`, `pureDHMarkerIndices`,
  `graspingDeadRemaining`, `graspingDeadFought`, `graspingDeadActive`.
- TT: `ttActiveLibrary` is gone. `Faction.baseLibrary` is the printed list and
  `Faction.library(implicit game)` is the books in play. TT's come from `game.ttTribe` once
  `game.ttTribePicked` is set (`ttTribeChosen` is already true while the question is asked).

Why it mattered: self-play runs 8 games in parallel. `new Game()` in one game emptied the TT library
for all of them, and `EngineGlobals.guarded` could then restore the empty value after another game
had set it. An empty library reads as all 12 books, so `CheckSpellbooks` gave TT 6 free books,
other tribes' included. In Run2tt_deep all 19 finished games of round 5 were affected (2026-12-28).
