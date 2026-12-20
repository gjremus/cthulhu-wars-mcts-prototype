# Tcho-Tcho (TT) training corpus

Built 2026-12-20 from **every game on the CWO server** (643 games). 61 games include
Tcho-Tcho, 49 of them with recorded moves. October's search found 32 of them.

**Every one of the 49 games is used unless TT was played by the built-in bot.** Each game is
replayed **on the engine version it was played on**, and the training examples are taken
from that replay (`tools/era-extract.sh`). 47 of the 49 replay to their last action. 485
and 934 lose only the final action, and 545 replays 1205 of 2691 actions.

## Why each game needs its own engine version

The engine does not check that a recorded action is legal (`Game.perform` just runs it).
So an old log run on today's engine often finishes without an error, but it is no longer
the same game. Comparing state fingerprints after every action (doom, power, elder signs,
spellbooks, gates and every unit's position) against each game's own engine version:

| Rule change since the game was played | First divergence on today's engine |
|---|---|
| AN Cathedrals are now units | 707 at action 64, 1006 at 98, 1059 at 298 |
| Byagoona awakening (roll, then the Thralls become Byagoona) | 534 at 44, 596 at 305, 791 at 317 |
| Ghatanothoa / IGOO placement | 483 at 316 |
| Gates after a retreat | 480 at 218 (the replay then ends with the wrong scores) |
| TT Sycophancy actions changed shape (Sept. 28) | 480, 483, 489, 502, 512, 534, 545, 596 and 707 stop with an error |

Of the 32 games checked this way, only 11 match today's engine all the way through. Patching logs to fit today's rules
would create games nobody played. So each game is replayed on its own version instead.
`StateSig.scala` with `SigTraceHead` (current engine) and `tools/replay-src/SigTrace.scala`
(any version) produce the fingerprints, so you can check this yourself.

### Which version each game is replayed on (`engine` column)
- Games with a known server version use the commit for that version.
- Games from builds that have no matching commit (471–477, 494–500, 539/544, 547, 656, 706,
  923, 958, 992/993) were run on every built engine version. They all replay fully on
  several versions, and the oldest matching one is used.
- **545** is a long async game that lasted from June into August, with server updates in
  between. No single commit replays all of it. `f05352c13` (Jun 29) matches the official
  `bubastis-v2.4.33` commit state for state through action 821, then continues to 1205.
- **934** needed a parser fix: `TIPayPowerDoomMainAction()` was read as the class's
  companion object (ClassCastException). That bug is also in today's engine; it is fixed by
  `build/engine-patches/0002`, and era-extract applies the same fix.

### Two server-log quirks, fixed when a log is loaded (`GameLog.normalize`)
- `ReloadAction` lines are client reload markers, not game actions (907).
- The logger sometimes cut a line short. 907's `ElderSignAction(TT, 1, 3, false, DoomAction(TT)`
  is missing its closing parenthesis.

With both fixed, 907 replays to the end: a finished game (DS won, TT 3rd with 5 spellbooks).
It had been excluded as a "partial replay".

### Out-of-turn moves count too
A move the current menu doesn't offer can be an out-of-turn move by another faction, like
sacrificing a High Priest or revealing Elder Signs during someone else's turn. The client
offers these from `Game.extraActions`, not from the menu. The replay checks the acting
faction's out-of-turn moves (on a copy of the game, because opening those sub-menus changes
the menu the engine returns to). If the move is there, the replay records it as that
faction's decision. Two more matching rules:
- The same move recorded with `OutOfTurnReturn` matches the menu's version (`PreMainAction(TT)`).
- The client's "retreat all to X" shortcut is labelled as "retreat this unit to X". The
  engine's move list only offers the unit-by-unit form, so that is what the brain will see.

This added 87 TT policy examples (2,895 to 2,982 across all games), and every replay ends
the same as before. The TT moves still not matched are Commands toggles (UI automation, not
strategy) and about 50 scattered battle and menu cases. `CW_OUT_OF_TURN=0` turns this off.

## What's here

| Path | What |
|---|---|
| `games/wins/` | 11 TT wins |
| `games/losses/` | 7 finished TT losses, in tiers (below) |
| `games/unfinished/` | 4 long games (≥1000 actions) abandoned before game over: 483, 545, 662, 953 |
| `games/openings/` | 16 short abandoned games where a human played TT: 1 to 703 actions of opening play |
| `manifest.tsv` | One row for every TT game: tier, weights, engine version, place, score, spellbooks, final field, replayed/total actions, TT decisions and policy examples |
| `corpus_files.txt` | Finished games, each repeated `value_weight` times (for tools that take a plain list) |
| `summary.json` | The same data as JSON |
| `tools/` | Fetcher, engine picker, era extractor and corpus builders, to rebuild this whole folder |

The files are the server's own log format: line 1 version, line 2 game name, line 3 setup
(`TT:Human/GC:Normal/... options`), then one action per line. They are normalized as
described above. Player names are replaced with faction codes, and the anonymized files
replay identically (checked).

## Tiers: what each game is used for

`traintrace` trains the value net ("how good is this position for TT") and the policy net
("which move would TT make here"). The value net needs losing positions labelled as
losses, so every finished loss is in the value data. Policy weight is lowered for losses
so the brain doesn't copy losing play. Games without an ending have no result to learn a
value from. A human still chose TT's moves in them, though, so they count as low-weight
policy data. That is the main source of extra data here.

| Tier | Rule | value_weight | policy_weight | Games | TT policy examples |
|---|---|---|---|---|---|
| `win` | TT is among the winners | 10 | 1.0 | 480, 486, 489, 707, 791, 797, 1006, 1014, 1018, 1057, 1059 | 1328 |
| `strong_loss` | all 6 spellbooks **and** 2nd or within 5 doom of the top | 4 | 0.5 | 512, 918, 950 | 476 |
| `suboptimal_loss` | all 6 but further back, **or** 5 spellbooks and 2nd | 2 | 0.2 | 540, 1039 | 242 |
| `poor_loss` | ≤5 spellbooks and off the pace | 1 | 0 | 907, 1003 | – (value only) |
| `unfinished_long` | human TT, ≥1000 actions replayed, no game over | 0 | 0.3 | 483, 545, 662, 953 | 426 |
| `opening` | human TT, shorter abandoned game | 0 | 0.2 | 471–474, 477, 485, 491, 497, 539, 544, 547, 656, 665, 706, 914, 958 | 325 |
| `excluded` | TT played by the built-in bot (`TT:Normal`), or no TT move recorded | – | – | 492, 494, 500, 501, 502, 534, 596, 923, 934; 992, 993 | – |

In total: 38 games, 9,496 value examples from the 17 finished games, and 2,797 TT policy
examples with a nonzero weight. That is 751 more policy examples than the finished games alone provide.
Policy weights are applied per game at training time from `manifest.tsv`
(`--weights`), so a game can be re-tiered by editing the manifest without re-extracting.
534 and 596 were `unfinished_long` before. TT was the bot in both (the human played FBE),
so they are now excluded.

"All 6 spellbooks" means the engine's `hasAllSB`: every spellbook requirement met.

### What changed from October's list of 7 "wins"
- **483 is not a win.** The log ends before game over, with Firstborn ahead (19 to 16).
- **797 is a TT win** (37 to Firstborn's 33), not a Firstborn win.
- **791 is an outright TT win** (30 to 29), not a 4-way tie.
- **512** (listed as a win) is a loss: TT finished 2nd to Opener of the Way (24 to 31).
- New wins: **1006, 1014, 1018, 1057, 1059** (Leng and Tsang, Nov–Dec).

By tribe: Leng 7 wins and 3 finished losses, Tsang 4 wins and 1 loss, Sarkomand 0 wins and 2 losses.

## Using it for training

```bash
# once: replay every game on its own engine version -> caches (needs the fork clone, see the script)
tt-corpus/tools/era-extract.sh checkpoints/Run1_humancache
# train (CW_KIND_SLOTS must be the same as at extraction; era-extract defaults to 160)
CW_KIND_SLOTS=160 java -cp ... cws.PolicyRun traintrace checkpoints/Run1_humancache <ckpt|cold> \
    <epochs> <hidden> <lr> --focus TT --weights tt-corpus/manifest.tsv
```
`build/run1-iter0.sh` runs both steps for Stage B (`--human-cache DIR` reuses the caches).
Test run, cold start: 38 games, 8,954/551 value and 2,491/306 policy examples
(train/holdout), 122 action kinds in the vocabulary and none overflowing.

Do **not** point `traintrace` at `tt-corpus/` directly any more. That replays the logs on
today's engine, which gives the wrong games (above).

- `TT-THRESHOLDS.md` + `tt-progress-curves.tsv`: TT doom/spellbook/shaping curves by phase and
  round, and the early-termination setting derived from them.

## Rebuilding

```bash
CWO_ADMIN_TOKEN=... tools/fetch-games.sh work        # needs cwo.freeddns.org reachable
python3 tools/pick_engine.py work                      # -> work/gamecommit.tsv (engine commit per game)
tools/build-engine.sh <commit>                          # replayer per commit (fork clone at ~/gjremus/cthulhu-wars)
# fingerprint each game on candidate engines (SigTrace in tools/replay-src) -> work/nsig/<id>.sig,
# pick one per game -> work/engine-final.tsv, extract -> work/extract.txt, then:
python3 tools/build_tt_corpus_era.py work tt-corpus
```
`build_tt_corpus.py` is the first-stage builder (October's method). `build_tt_corpus_era.py`
re-tiers from the era-engine replays and keeps the earlier result columns of games whose
result did not change.
