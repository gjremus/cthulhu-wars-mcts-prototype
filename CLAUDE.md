# Notes for Claude sessions

## Live-game crashes: deploy the fix in the same step (owner's standing order, 2026-12-22)

When a game on cwo.freeddns.org is crashed and a fix is tested, write the deploy signal right away:
clone `gjremus/cthulhu-wars-pipeline` (branch `pipeline`), add `deploy/<id>.md` with front-matter
`build_branch`, `base` (homebrew or main-build), `request_ids`, `game`, and push it. The PC deploy
watcher deploys it within minutes. Then watch the live version and `deploy/done/` or `deploy/failed/`
and check the game loads. Never park the fix on a build branch, and never send the owner to a Mac (retired).
Game 1055 stayed crashed a day because of exactly that.

## Training reward: the owner's partial-credit scoring already exists (read before proposing reward changes)

Training labels are NOT win/loss. `mcts-src/Shaping.scala` (`Trajectory.scoreBreakdown`) is the owner's
designed 0-1 partial-credit score in doom-equivalents (DoomUnit 0.005): results (doom, spellbooks
progressive 8/12/16, Elder Signs 1.66, ritual yield), behavior nudges (gates taken/defended, AP1 gates,
pre-doom power, units on map, GOO awake), and penalties (gates lost 0.6, abandoned, captures, unit loss).
`mcts-src/Outcome.scala` `valueShaped`: a real win = 1.0, a non-winner = its shaping score, a no-winner
game x0.25. `PolicyRun selfplay` already labels every game with it. History: `REWARD_CHANGELOG.md`.
Do not propose "adding partial credit" — tune or use this one, and only with the owner.
