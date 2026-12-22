# Notes for Claude sessions

## Live-game crashes: deploy the fix in the same step (owner's standing order, 2026-12-22)

When a game on cwo.freeddns.org is crashed and a fix is tested, write the deploy signal right away:
clone `gjremus/cthulhu-wars-pipeline` (branch `pipeline`), add `deploy/<id>.md` with front-matter
`build_branch`, `base` (homebrew or main-build), `request_ids`, `game`, and push it. The PC deploy
watcher deploys it within minutes. Then watch the live version and `deploy/done/` or `deploy/failed/`
and check the game loads. Never park the fix on a build branch, and never send the owner to a Mac (retired).
Game 1055 stayed crashed a day because of exactly that.
