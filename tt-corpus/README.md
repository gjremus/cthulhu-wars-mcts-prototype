# Tcho-Tcho (TT) training corpus

Built 2026-12-20 from **every game on the CWO server** (643 games). 61 games include
Tcho-Tcho. October's search found 32 of them.

Every TT game was **replayed through the game engine at the version it was played on**
to get the real final result: doom, spellbooks, the winner and TT's place. Nothing comes
from guessing at the logs. All 22 games in `games/` replay to the end, and were checked
again after player names were removed.

## What's here

| Path | What |
|---|---|
| `games/wins/` | 11 TT wins |
| `games/losses/` | 6 finished TT losses, in tiers (below) |
| `games/unfinished/` | 5 long games that were abandoned before game over. Kept for reference, not trained by default |
| `manifest.tsv` | One row for every TT game, including excluded ones: tier, weights, place, score, spellbooks, the field's final scores, engine commit |
| `corpus_files.txt` | Weighted list for `PolicyRun traintrace`, with each file repeated `value_weight` times (127 lines) |
| `summary.json` | The same data as JSON |
| `tools/` | Fetcher, replayer and corpus builder, to rebuild this whole folder |

The files are the server's own log format: line 1 version, line 2 game name, line 3 setup
(`TT:Human/GC:Normal/... options`), then one action per line. Player names are replaced
with faction codes.

## Should losses be included? Yes, tiered

`traintrace` (TrainTrace.scala) trains **only the value net**. The value net learns "how
good is this position for TT", and it needs losing positions labelled as losses to learn
that. So every finished loss goes into the value corpus. Losses are only down-weighted for
**policy** (move imitation) training, so the brain doesn't copy losing play.

| Tier | Rule (finished games only) | value_weight | policy_weight | Games |
|---|---|---|---|---|
| `win` | TT is among the winners | 10 | 1.0 | 480, 486, 489, 707, 791, 797, 1006, 1014, 1018, 1057, 1059 |
| `strong_loss` | TT earned all 6 spellbooks **and** finished 2nd or within 5 doom of the top | 4 | 0.5 | 512 (2nd, −7), 918 (3rd, −4), 950 (2nd, −9) |
| `suboptimal_loss` | all 6 earned but further back, **or** 5 spellbooks and 2nd | 2 | 0.2 | 540 (3rd, −14), 1039 (2nd, 5 SBs, −5) |
| `poor_loss` | ≤5 spellbooks and off the pace | 1 | 0 | 1003 (4 SBs; DS won with Azathoth Synthesis, an unusual ending) |
| `unfinished_long` | ≥1000 actions, full replay, no game over (abandoned) | 0 | 0 | 483, 534, 596, 662, 953 |
| `excluded` | Short or abandoned (<1000 actions without an ending), or can't be replayed | – | – | 27 games, including 545 and 907 |

"All 6 spellbooks" means the engine's `hasAllSB`: every spellbook requirement met. The
manifest also lists the count of spellbooks actually taken.

### What changed from October's list of 7 "wins"
- **483 is not a win.** The log ends before game over, with Firstborn ahead (19 to 16).
- **797 is a TT win** (37 to Firstborn's 33), not a Firstborn win.
- **791 is an outright TT win** (30 to 29), not a 4-way tie.
- **512** (listed as a win) is a loss: TT finished 2nd to Opener of the Way (24 to 31).
- New wins: **1006, 1014, 1018, 1057, 1059** (Leng and Tsang, Nov–Dec).

By tribe: Leng 7 wins and 3 finished losses, Tsang 4 wins and 1 loss, Sarkomand 0 wins and 2 losses.

## Before training on this: the brain code can't use it yet

1. **`LearnFromUser.examplesFrom` ignores the setup line.** It always builds
   `SelfPlay.newGame()` (GC/BG/YS/CC on the 4-player Earth map) and silently skips every
   action that fails to parse. Every TT game therefore turns into an almost empty example
   list. It needs to build the `Game` from line 3, the way `tools/replay-src/Replay.scala`
   does.
2. **The brain's `engine-copy` has no TT faction.** It needs the current fork engine
   (main-build or homebrew).
3. **Engine state leaks between games in one JVM.** Replaying several games in one process
   made some fail (1006 and 1057) that replay perfectly on their own. Run each game in its
   own JVM (as `tools/rerun-isolated.sh` does), or find and reset the shared state, before
   batch-replaying in `TrainTrace`.
4. **Engine version.** Each game replays only on an engine close to the one it was played
   on (the `engine` column in the manifest). Logs from older games may not replay on the
   current engine. Retrain on what the current engine accepts, or convert the old logs.
5. `TrainTrace` always saves its result as **R39 iteration 14**, whatever run it's in.

## Rebuilding

```bash
CWO_ADMIN_TOKEN=... tools/fetch-games.sh work        # needs cwo.freeddns.org reachable
# build one replayer per engine commit (fork checkout at ~/gjremus/cthulhu-wars, sbt 1.12)
python3 tools/pick_engine.py work                      # -> work/gamecommit.tsv (engine commit per game)
tools/build-engine.sh <commit>                          # once per commit listed there
S=work tools/rerun-isolated.sh                          # -> work/replay-merged.tsv
python3 tools/build_tt_corpus.py work tt-corpus
```

## Using it for training (2026-12-20)
- `PolicyRun traintrace ../tt-corpus <ckpt|cold> <epochs> <hidden> <lr> --focus TT` reads
  `manifest.tsv` directly: per-game `value_weight` / `policy_weight`, plus the known final result
  for games the current engine replays only partway. See `../build/README-HARNESS.md`.
- `TT-THRESHOLDS.md` + `tt-progress-curves.tsv`: TT doom/spellbook/shaping curves by phase and
  round, and the early-termination setting derived from them.
