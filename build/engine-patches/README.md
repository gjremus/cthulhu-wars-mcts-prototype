# Engine patches applied by the harness

`fetch-engine.sh` exports the pinned fork commit (`../ENGINE_COMMIT`) and then applies these
patches in order with `patch -p1`. Set `CW_NO_ENGINE_PATCHES=1` to build the stock engine.
They are harness-side until they are merged into the fork. Once one is merged and
`ENGINE_COMMIT` moves past it, delete the patch.

## 0001-tt-per-game-state.patch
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

Still singleton-held (not patched): `DS.chaosGateRegions/azathothTrack/...` and
`TSExpansion.*`. These are reset per `Game` but shared by MCTS clones, so DS and TS are kept
out of the default `CW_FOCUS` opponent pool. `solo/HB/` (separate homebrew copy) is not touched.

## 0002-serialize-zero-param-case-class.patch
`Serialize.parseExpr` reads a zero-argument call `X()` by looking up an object named `X`
first. For a zero-parameter **case class** such as `TIPayPowerDoomMainAction()`, that
lookup finds the case class's companion object. The parser returns the companion, and
`parseAction` then fails with a ClassCastException. Every game where Tindalos paid power
and doom for that spellbook fails to load, live undo/reload included (TT corpus game 934,
at action 437). The fix skips companion objects, which are `AbstractFunction0`, so the
existing fallback builds the case class. `tt-corpus/tools/era-extract.sh` applies the same
one-line fix to the old engine versions it builds.
