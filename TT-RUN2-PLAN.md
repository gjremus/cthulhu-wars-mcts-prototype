# TT Leng Run 2 (`Run2tt_deep`): plan agreed with the owner, and how we check it

Agreed 2026-12-26/27. Each session working on the TT brain reads this first, follows it, and
updates the **Progress log** at the bottom. If the plan has to change, say so to the owner first.

## Goal
A TT (Leng) brain that **gets all 6 spellbooks and wins more than 10% of games against the tuned bots**
(4 players, Leng vs 3 tuned-bot factions). Learned, not hand-tuned: no hard-coded rules in the
brain. The diagnostic switches in `FocusArena` (`CW_REQ_RULE`, `CW_GATE_RULE`, `CW_SEARCH_BOTS`) are
for tests only.

## Why this plan (findings it rests on)
- **Doom gap** (`TT-SPELLBOOK-GAP-2026-12-23.md`): Leng holds under 1 gate all game, versus 2-4
  for the leading bot. It builds gates and loses them. Forcing gate builds with a rule did not help.
  Holding gates is a skill that spans several moves, so it has to be learned.
- **Search was not working** (`SearchProbe`): the value net's judgments were nearly flat, so
  at 256 sims the search always picked the policy's first choice. `CW_QNORM=1` (normalize each
  node's child values to 0-1) fixed that: the search now overrules the first choice on 21% of
  decisions. In 20 paired 64-sim games, doom went from 8.8 to 10.8 (an upward trend, not
  statistically significant).
- **Deeper search played better in earlier runs** (`R40_TRAINING_PLAN.md`): spellbooks averaged
  1.52 at 320 sims and about 2.1 at 640.
- **Reward:** the owner's existing 0-1 partial-credit score (`Shaping.scala` / `Outcome.scala`),
  left unchanged.

## The plan
1. **Search uses value differences** (`CW_QNORM=1`). Done: commit 4a8d13ec. Verified with `SearchProbe`.
2. **Easy-mode opponents** (`CW_BOT_EPS=0.3`). Each tuned-bot opponent plays a random move 30%
   of the time. Each time an arena check against **full-strength** bots shows a win rate of 10%
   or more, the random rate drops by 10 points, down to 0. This follows the owner's Fix 73
   curriculum pattern. Done: commit c27d2df7.
3. **Deep search** (640 sims) **on every brain move.** All 3 opponents are tuned bots
   (`CW_BOT_FRACTION=1`). Every game is saved as a trace.
4. **Train on the better games** (`CW_ELITE_FRAC=0.5`). The policy learns only from the search
   targets of the top half of each round's games, ranked by the owner's score. The value net
   learns from every game. Done: commit c27d2df7.
5. **Repeat:** 32 games per round, up to 50 rounds. An arena of 16 games against full-strength
   bots runs every 2 rounds.
6. **Measure after training:** run `FocusArena` with no rules (greedy, plus 640 sims) and compare
   gates held, doom, spellbooks, all-6 count and wins against the baselines below.

### Launch (on the PC, WSL)
- Repo: `~/cwo/cthulhu-wars-mcts-prototype` at commit c27d2df7.
- Script: `~/cwo/run2tt-deep.sh`.
- Log: `~/cwo/logs/run2tt-deep.log`.
- Brain: `checkpoints/Run2tt_deep`, starting as a copy of `Run1tt_stageB`.
- Traces: `arena-traces/Run2tt_deep`.
- Command:
  ```
  PolicyRun selfplay 16 1 256 par 0.0001 640 16 50 32 2
  ```
  with `CW_FOCUS=TT CW_TT_TRIBE=Leng CW_PLAYERS=4 CW_KIND_SLOTS=256 CW_EFFECTS=1 CW_QNORM=1 CW_BOT_FRACTION=1 CW_BOT_EPS=0.3 CW_ELITE_FRAC=0.5`.

## Baselines (Leng vs 3 full-strength tuned bots)
| Brain / setup | Doom | Spellbooks | All 6 | Wins |
|---|---|---|---|---|
| `Run1tt_stageB`, greedy, 20 games | 9.2 | 2.4 | 0 | 0/20 |
| `Run1tt_stageB`, 64 sims, no QNORM, 20 games | 8.8 | 2.70 | 0 | 0/20 |
| `Run1tt_stageB`, 64 sims, QNORM, same 20 setups | 10.8 | 2.80 | 0 | 0/20 |
| Leading bot (for reference) | 37-43 | 6 | most | - |

## Checks that it is working (each status report covers these)
1. **Started right:** the log shows `warm-start: LOADED` from `Run2tt_deep`, not a cold start.
2. **Moving:** rounds complete. Record the time per round; the first-round estimate was about 1 hour.
   The JVM stays under 5 GB (WSL has 7 GB).
3. **Mechanics active:** every round prints an `elite filter:` line. Every arena prints an `easy mode:` line.
4. **Learning, measured against full-strength bots:** the arena doom, spellbooks, win count and
   the `scorecard` line (gates taken, held and lost) trend up over rounds.
5. **Stop-and-rethink rule:** after 10 rounds (5 arenas), if arena doom and spellbooks are not
   clearly above the 64-sim QNORM baseline (10.8 doom, 2.8 spellbooks), stop the run, report
   to the owner and rethink rather than burn days. If gates held stay under 1, the same applies.
6. **Nothing changed silently:** no reward edits, no rules, no change to these settings without
   the owner.

## Progress log
- 2026-12-27: launched on the PC. The first attempt had empty path variables (shell escaping
  from Windows into WSL) and would have started without the TT brain. I killed it before any
  training and relaunched with a script copied byte-for-byte (md5 1f68b949). The 16-game
  bootstrap was running.
- 2026-12-27 16:00: attempt 1 OOM-killed by the WSL kernel after ~1 h, during the iter-0 baseline arena
  (java RSS 3.6 GB; WSL has 7.8 GB; a leftover sbt server from the compile was likely also resident). No training happened.
  Relaunched 17:29 with -Xmx4g, sbt servers stopped first, and trace spam filtered from the log (script md5 5d68986b).
- 2026-12-27: found a bug in selfplay. The bootstrap anchor corpus was encoded before the checkpoint's
  action-kind vocabulary loaded ("WARNING: loading kind vocab after N kinds"), so every round's anchor pass
  trained on mismatched kind slots. Run1tt_selfplay had it too. Fixed in commit 7047ed5b (Checkpoint.preloadVocab).
  The running attempt 2 does not have the fix. It must be restarted from a fresh copy of Run1tt_stageB once the
  owner approves bringing 7047ed5b onto the PC.
- 2026-12-27 17:49: 7047ed5b merged on the PC (owner approved), rebuilt, restarted from a fresh copy of Run1tt_stageB.
  The log shows "preloaded action-kind vocabulary before bootstrap: 273 kinds". The remaining warning is the harmless second load.
- 2026-12-27 18:09: the owner restarted WSL to raise its memory to 12 GB (plus 8 GB swap). The PC session relaunched
  the run with `brain.sh start`. The checkpoint is still the untouched 17:49 copy, so it restarts cleanly with the vocab fix
  (now attempt 3 overall). Status: C:\Users\Public\Documents\CWO-pipeline-handoff\brain-status.txt, refreshed every 15 min.
- 2026-12-27 19:33: healthy at 1 h 24 min (RSS 2.7 GB of 12 GB, no swap, no OOM). The iter-0 baseline arena finished:
  0/13 games won by TT, logged as "TT:0/13(d12)". Only 13 of the 16 games were counted, and the d12 figure has not been
  read from the per-game lines yet. That is expected before any training. Round 1 is now playing (32 games at 640 sims);
  no "elite filter" or "easy mode" line yet, and the checkpoint is still the 17:49 copy.
- 2026-12-27 20:45: healthy at 2 h 36 min (RSS 2.7 GB, no swap, no OOM). Round 1 is still playing; no checkpoint saved yet.
  Round 1 has taken at least ~1 h so far, so the full 50 rounds may run far longer than one per hour. The real round
  time is measured when round 1 ends, and the plan is revisited if it makes the 10-round check impractical. The status
  view's log tail is flooded by [CARNAGE-TRACE] lines, which the launch filter does not drop.
