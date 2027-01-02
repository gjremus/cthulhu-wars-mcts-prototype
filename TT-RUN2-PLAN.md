# TT Leng Run 2 (`Run2tt_deep`): plan agreed with the owner, and how we check it

Agreed 2026-12-26/27. Each session working on the TT brain reads this first, follows it, and
updates the **Progress log** at the bottom. If the plan has to change, say so to the owner first.

**Order of work after Leng, Sarkomand's fixed setup, and the long-term goals: `BRAIN-ROADMAP.md`.**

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

## Handoff: running this from a session on the PC (written 2026-12-27 21:00 CST)

The owner is moving the monitoring of this run from the cloud session to a Claude Code session started
inside WSL Ubuntu with `claude remote-control`, in `/home/gjrem/cwo/cthulhu-wars-mcts-prototype`.
Start here.

**Your job:** follow this plan. At every status check, report against "Checks that it is working" and
add an entry to the progress log below (commit and push to `claude/tt-corpus-and-generalist-plan`).
Apply the stop-and-rethink rule at round 10. Make no silent changes: any change to the run, the code
or the settings goes to the owner first.

**First steps:**
1. `git fetch --no-tags origin claude/tt-corpus-and-generalist-plan`, then show the owner the new commit
   id and `git diff --stat HEAD <sha>`. The commits after 7047ed5b only touch this file. Merge by sha
   (`git merge --ff-only <sha>`) only after the owner says so. Never `git pull`.
2. Do not restart, kill or rebuild the running job. Merging this doc-only change does not affect it.

**The run as of handoff:**
- PID 613 (`java ... cws.PolicyRun selfplay 16 1 256 par 0.0001 640 16 50 32 2`), started 18:09 CST by
  `~/cwo/brain-tools/brain.sh start`, which runs `~/cwo/run2tt-deep.sh`.
- Settings: CW_FOCUS=TT CW_TT_TRIBE=Leng CW_PLAYERS=4 CW_KIND_SLOTS=256 CW_EFFECTS=1 CW_QNORM=1
  CW_BOT_FRACTION=1 CW_BOT_EPS=0.3 CW_ELITE_FRAC=0.5 CW_RUNTAG=Run2tt_deep, -Xmx4g.
- Log: `~/cwo/logs/run2tt-deep.log`. Checkpoints: `checkpoints/Run2tt_deep/` (still the 17:49 stageB copy
  until round 1 saves). Arena traces: `arena-traces/Run2tt_deep/`.
- The iter-0 baseline arena is done: `>>> overall 0/13 = 0% | TT:0/13(d12)`. Read its per-game lines
  for doom and spellbooks and compare with the baselines above (10.8 doom, 2.8 spellbooks).
- Round 1 (32 games at 640 sims) was still running at 20:45. **First thing to measure:** how long a
  round takes. If it is over ~1.5 h, the 10-round check is a day or more away. Tell the owner and give
  options (fewer games per round, fewer sims, fewer rounds) rather than changing anything.
- Machine: WSL has 12 GB plus 8 GB swap. The run sits at about 2.7 GB RSS.

**What to look for in the log** (filter out trace spam with
`grep -av -E '^\[(FB-TRACE|BG-MENU-TRACE|WW-ANYTIME|CARNAGE-TRACE)'`):
- `elite filter: policy trains on top K/N games` and `easy mode: ...` every round. If either is
  missing, the new code isn't running.
- `>>> overall` arena lines every 2 rounds. Track doom, spellbooks, gates held and wins.
- New `best.*` files in the checkpoint folder whenever the net beats the best-bar.
- OOM or kill messages: `dmesg | grep -i -E 'oom|killed process'`.

**Known issues:**
- The launch script's log filter does not drop `[CARNAGE-TRACE]` lines. Add that at the next restart
  (with the owner's OK); it is not worth a restart on its own.
- `brain.sh status` prints the last 40 log lines unfiltered, so the trace spam hides progress there.

**Rules that stay in force (see also CLAUDE.md):**
- This is a learning brain. Add no hand-coded play rules. CW_REQ_RULE, CW_GATE_RULE and CW_SEARCH_BOTS
  are test-only switches.
- The training reward is the owner's Shaping.scala / Outcome.valueShaped. Never propose "adding partial
  credit". Tune it only with the owner.
- Don't touch the CWO pipeline's sbt processes or game builds. Avoid starting brain builds during a deploy.
- Commit only to `claude/...` branches. No PRs unless asked. Put no model names in commits.
- The repo is public: no player names from game logs, and no admin tokens.

**Next phases after training** (from "The plan" above): measure with FocusArena against full-strength
bots with no rules on (gates, doom, spellbooks, all-6 rate, wins), toward the target of all 6
spellbooks and more than 10% wins.

## Scoped, not started: per-game DS/TS/TT state (so DS and TS can join the opponent pool)

Scoped 2026-12-27. Needs the owner's go-ahead. Do not restart the current run for it.

The search's cloner shares every Scala `object` by reference, and `new Game()` resets these objects' vars.
So a var on an object is shared by every MCTS copy and by all 8 parallel games, and each new game wipes it
for the games already running.
- **DS** (`object DS`, FactionDS.scala): chaosGateRegions, azathothTrack, azathothDieRoll, startingDecided.
  About 88 references.
- **TS** (`object TSExpansion`, FactionTS.scala): shepherdDoneThisGather, pgrLastFaction, pureDHRitualsDone,
  pureDHMarkerIndices, graspingDeadRemaining, graspingDeadFought, graspingDeadActive. About 32 references.
- **TT itself** (`object TTExpansion`): ttActiveLibrary, the tribe's 6-book library. It is reset to empty
  (which reads as all 12 books) by every new game and set again at that game's tribe pick. All Run2tt_deep
  games are Leng, so it is only wrong in the brief window between a new game's start and its tribe pick.
  It would be badly wrong with mixed tribes.
- **Bot-only** (BotGateLockout, BotTB*MoveLockout; Bot3.lastEval, which is only written): these affect the
  BB/TT/TB bots, none of which is an opponent now. Fix them before those bots play in parallel.
- **UI-only** (overlay.scala, web, HRF): not used in brain games. Leave them alone.

Fix: move each var onto `Game`, as was already done for TT's ttDarkRitualsFlipped and friends, and pass
`game` where it is read. TT's `Faction.library` has no Game in scope, so filter with the game's library where
books are offered (Game.scala ~5429), and check the 23 `.library` users (Shaping, GameMetrics, Evaluator,
ActionFeatures among them). Then test:
1. After an MCTS search, the real game's DS/TS/TT state is unchanged.
2. Two concurrent DS/TS games stay independent.
3. A short selfplay smoke run with CW_OPPONENTS including DS and TS completes.
Then add DS and TS to defaultOpponents (SelfPlay.scala), applied at the next run restart.

Effort: one focused session. Open question for the owner: also make the same change in the live game's
engine, so the two engine copies don't drift apart (that means a game deploy).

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
- 2026-12-27 21:00: handoff section added. Monitoring is moving to a Claude Code session on the PC (WSL, remote-control).
- 2026-12-27 22:45: round 1 done in 9879 s (2.7 h). 26/32 games finished (avg 466 moves). Elite filter working:
  the policy trained on the top 16/32 (score >= 0.325, batch mean 0.395). Value confidence went from 47% to 54%.
  Saved as champion at 21:55 (score 0.305, self-play doom 17.2; that is against 30%-random bots, so not comparable
  to the baselines). The "easy mode" line appears only after an arena, the first at round 2. Pace: about 2.7 h per round
  plus about 1.5 h per arena, so round 10 is about 35 h out and 50 rounds about 6 days. The owner gets options at the
  round-2 arena (around 02:00) rather than a change now.
- 2026-12-28 09:58: run stopped (owner approved) during round 5, before it trained on that round. All 19 finished round-5
  games had given TT 6 free spellbooks at the first move, other tribes' books included: the shared TT library was
  left empty across the parallel games, and empty reads as all 12 books. The 128 self-play traces of rounds 1-4 show none
  of this. Results so far: arena wins 0% at rounds 0, 2 and 4; self-play spellbooks 2.8, 3.0, 3.2, 3.3; doom about 16-17.
- 2026-12-28: fixed on branch `claude/per-game-faction-state` (97f030cf, engine patch 0003). DS, TS and TT state is now per
  game. Tests: PerGameStateTest passes; 60 recorded games replay identically on the old and new builds; a 2-round
  selfplay smoke run with DS, TS and GC as opponents finished with no illegal books.
- 2026-12-28: restarted from the round-4 brain (owner approved), same settings and opponents. Round numbers start again
  at 1. Build: `~/cwo/brain-builds/97f030cf` (frozen copy). Traces: `arena-traces/Run2tt_deep-restart1`. Old log:
  `~/cwo/logs/run2tt-deep-rounds1-4.log`. Round-2 champion and round-4 files: `checkpoints/Run2tt_deep-after-round4`.
  DS and TS are ready to join the opponent pool, but are not in it: that is the owner's decision.
- 2026-12-28 12:00: brain branch moved to the live engine, Homebrew v2.724 (4a263a1f), which now has the per-game DS, TS
  and TT state itself; patches 0001 and 0003 dropped, 0002 kept (JVM only). PerGameStateTest passes. 60 recorded games
  stop at the same points as before; the differences inspected are live rule changes (Brain Cylinder carry prompt in
  950, Librarian areas in 512) or a memory address in a prompt (662). The harness builds on old engines again: 480, 491
  and 1006 extract on their own engines. The running job is not affected: it uses its own frozen 97f030cf build.
- 2026-12-28 14:00: brain branch moved to Homebrew v2.725 (86799612; the Librarian may also go to the Moon when BB plays).
  PerGameStateTest passes; 59 of 60 recorded games replay identically to v2.724, and 662 differs as it always does.
- 2026-12-28 15:10: brain branch moved to Homebrew v2.726 (fc389e8d; "reveal all" Elder Signs with none left no longer
  loops forever). PerGameStateTest passes; 59 of 60 recorded games replay identically to v2.725, 662 as always.
  The running job's 97f030cf build still has that loop; its log shows no crash so far.
- 2026-12-28 18:20: brain branch moved to Homebrew v2.727 (64220899; adds the Primeval map with Glaciers). Glacier state
  is on `Game`, so search clones copy it; the brain's inputs do not describe Glaciers and it has never trained there.
  PerGameStateTest passes; 59 of 60 recorded games replay identically to v2.726, 662 as always.
- 2026-12-28 22:50: brain branch moved to Homebrew v2.728 (29f2f922, Shaggai map). PerGameStateTest passes; 59 of 60
  recorded games replay identically to v2.727, 662 as always. Search on Shaggai is not checked: its board view points
  at one game, and search clones share the board.
- 2026-12-28: found that the arena every 2 rounds used the value net alone, without the policy, so the 0% results at
  rounds 2 and 4 (and round 2 after the restart) did not measure the trained brain. The iter-0 arenas did. Fixed: full
  brain, games in parallel, and it reports all-6 rate, wins, spellbooks and doom. Also fixed: the champion's arena win
  rate was overwritten every round, so the arena could never promote a brain. Owner approved the fix and a restart from
  the latest saved brain. Rewards and settings are unchanged. `SimsProbe` added to compare 320 with 640 simulations.
- 2026-12-29 00:55: restarted from restart1 round 3 (saved 23:45), as the owner approved. Build `brain-builds/v2728-arena`
  (182cbab7), traces `arena-traces/Run2tt_deep-restart2`, backup `checkpoints/Run2tt_deep-restart1-round3`. About an hour
  of round 4 (10 games) was dropped. Restart1 self-play, games with all 6 books / wins of 32: round 1 2/2, round 2 5/4,
  round 3 6/5. Before the restart a short training check on a copy ran to the end with the new arena.
- 2026-12-29 02:29: first full-brain arena of the restarted run (round-3 brain, 640 sims, 16 games, full-strength bots):
  all 6 books 2/16, wins 0, 4.00 spellbooks, 14.3 doom. Plan baseline (64 sims, 20 games): 0/20, 2.80, 10.8.
- 2026-12-29 04:30: SimsProbe, round-3 brain, 131 decisions with 3+ options, compared with one 640-sim search:
  a second 640 picks the same move 86.3% (TV 0.108, regret 0.00015); 320 picks it 75.6% (TV 0.205, regret 0.00027).
  1 doom = 0.005. 320 takes 49% of the time. Stopped after 6 of 9 games to free cores. Not adopted: owner's decision.
- 2026-12-29 09:29: second full-brain arena, after restart2 round 2: all 6 books 2/16, wins 0, 3.00 spellbooks, 10.4 doom.
- 2026-12-29 12:30: brain branch on Homebrew v2.731 (d7a83d9a); PerGameStateTest passes, 59 of 60 games replay the same,
  662 as always. `CW_ARENA_SIMS` added. The owner approved 320 simulations in self-play with the arena kept at 640;
  the run restarts with that once restart2 round 3 is saved (build `v2731-arenasims`, traces `Run2tt_deep-restart3`).
- 2026-12-29 12:54: restarted from restart2 round 3 at 320 self-play / 640 arena sims (traces `Run2tt_deep-restart3`).
  Restart2 self-play, games with all 6 books / wins of 32: 4/3, 8/6, 10/6. Opening arena (14:15): all 6 books 0/16,
  wins 0, 4.13 spellbooks, 13.3 doom. Three full-brain arenas together: 4/48 all 6, 0 wins, 3.71 spellbooks, 12.7 doom.
- 2026-12-29: requirements met in the 202 clean self-play games of restarts 1 and 2 (bots 30% random): enemy ritual or
  15 doom 200, remove start gate 169, GOO killed in battle 137, awaken Ubbo-Sathla 123, earn an Elder Sign 102,
  own 3+ Elder Signs 45. Elder Signs are what most often blocks all 6.
- 2026-12-29: the owner approved a scoring change (REWARD_CHANGELOG.md, 2026-12-29): books worth more each time in both
  scores, TT Elder Sign extras of 1, 6 and 2 doom toward "Own 3+", placement bonus only with all 6 books. ScoringTest
  and PerGameStateTest pass on Homebrew v2.733 (8239fe25); 59 of 60 games replay the same, 662 as always. The run
  restarts with it (build `v2733-scoring`, traces `Run2tt_deep-restart4`) after the restart3 round-2 arena. Before
  training another faction: measure its missed requirements and agree interim goals with the owner.
- 2026-12-29 15:00: the owner approved mastering the easy bots first. The bots step from 30% random moves to 20, 10 and 0
  when TT wins 40% of its training games over 3 rounds (`CW_BOT_EPS_TRAIN_WR`), not on arena wins; the full-strength
  arena moves to every 6 rounds; the restart skips its opening arena (`CW_SKIP_START_ARENA`), as the same brain was just
  tested. Build `v2733b-scoring`. Each round's log now shows all-6 and win counts.
- 2026-12-29 18:38: fourth full-brain arena, after restart3 round 2: all 6 books 4/16, wins 0, no winner 1, 4.13
  spellbooks, 14.2 doom (leader 40.1). The three before it: 4/48 all 6, 0 wins. Too few games to call it progress.
  Restart3 self-play, games with all 6 books / wins of 32: 7/4, 5/3. No illegal books in its 65 traces.
- 2026-12-29 18:39: restarted from restart3 round 2 (backup `checkpoints/Run2tt_deep-restart3-round2`) with the new
  scoring and easy-bots-first steps, build `v2733b-scoring`, traces `Run2tt_deep-restart4`. Next full-strength arena
  after round 6.
- 2026-12-30 06:30: restart4, first arena with the new scoring (after round 6, 640 sims, full-strength bots): all 6 books
  5/16, wins 1/16 (first win against full-strength bots; all 6 books, 36 doom), 4.63 spellbooks, 17.1 doom (leader 39.5).
  All five full-brain arenas: 13/80 all 6, 1/80 wins. Self-play vs 30%-random bots, games with all 6 books / wins of 32,
  rounds 1-7: 8/5, 9/8, 6/3, 8/5, 4/2, 10/6, 13/9 = 58/38 of 224 (26% / 17%); restarts 2 and 3 were 34/22 of 160
  (21% / 14%). "Own 3+ Elder Signs" met by round: 13, 11, 9, 10, 6, 12, 18 of 32 (35%; restarts 2 and 3: 29%).
  Bots stay at 30%: last three rounds 17/96 wins, 40% needed. No illegal books in the traces.
- 2026-12-30 08:45: browser speed test (`brain-browser/`, owner approved). The brain gives the same outputs in Chromium as
  in training. At 64 searches a decision takes 2.55 s on one core and 0.99 s on four, with training running alongside;
  a TT turn has about 2.4 decisions. How well it plays with 64 searches is not tested yet.
- 2026-12-30 10:45: every round's brain is now kept in `checkpoints/Run2tt_deep-snapshots/` (PC only) by
  `~/cwo/brain-snapshots.sh`. Missing: restart4 rounds 1-7 and 9, and some earlier rounds. When Leng reaches its goal, test each
  snapshot as the start for the next TT tribe, then for the next faction (owner's request).
- 2026-12-30: owner's plan for the live game: two brain bots, fast/easy and slow/hard (320 searches), both with a thinking
  bar that fills by searches done (slow: 1/10 per 32) and starts again at each decision. With several cores, add up their
  searches. 320 on four cores took 7.6 s a decision, about 18 s a turn, on this PC with training running.
- 2026-12-30: queued: after the round-12 arena, the same brain at 64 searches, 48 games against full-strength bots.
- 2026-12-30 15:42: the tuned bots barely summoned Monsters from 2026-08-14 to Homebrew v2.739 (their scoring did not know the
  split Summon actions), so every win rate so far was against weaker bots than intended. Brain ported to v2.740 (ba55e73f),
  build `v2740-botfix`: ScoringTest and PerGameStateTest pass, 59 of 60 games replay the same (662 as always, unless noted).
  100 bot-only games on the same seatings, summons per game old -> new: BG 0.7 -> 10.1, CC 2.5 -> 9.1, SL 0.1 -> 5.0,
  YS 0.1 -> 4.2, GC 0 -> 3.9, WW 1.7 -> 3.9, FB 4.2 -> 5.5, AN 12.0 -> 8.1, OW 9.1 -> 6.9, TT 0 -> 0 (its bot does not
  score Summons). Wins of games played: BG 0 -> 41%, SL 10 -> 63%, AN 6 -> 32%, YS 86 -> 50%, GC 53 -> 37%, OW 10 -> 0%, TT 3 -> 0%.
  Not used in training yet: the restart is the owner's decision.
- 2026-12-30 16:08: Run2tt_deep stopped at the owner's request, not to be resumed (relayed by the CWO session; the log has the stop line).
  Round 12: self-play 5/32 all 6 books, 2/32 wins; full-strength arena 6/16 all 6, 1/16 wins, books 4.81, doom 14.3 (old weak-Summon bots).
  Last brain: snapshot `restart4-round12`. The bot corpus (`bot-corpus/`, Dec 21) was also played by the bots that did not Summon.
  The CWO session is making about 10,000 new games with the fixed bots. Proposed, not yet approved: train a new brain from scratch on
  those, then the human games, then self-play.
- 2026-12-30: 50 sample games from the fixed bots (engine v2.741, made by the CWO session) all replay on `v2740-botfix`: 35,010 of
  35,012 decisions legal, winners and doom equal to the generator's in all 50. The full set (about 10,000) is being made in
  `~/cwo/bot-corpus-v2741` on the PC. Open question for the owner: DS can win with fewer than 6 spellbooks (Azathoth Synthesis demand
  not paid): 2 of 50 samples, 1 of the first 477 games of the full set.
- 2026-12-30 16:46, restart4 closing check (old weak-Summon bots): full-strength arenas all 6 / wins of 16: 2/0, 2/0, 0/0, 4/0, 5/1 (round 6), 6/1 (round 12).
  Easy bots, all 6 / wins of 32, rounds 8-12: 14/7, 13/7, 14/11, 14/7, 5/2; the bots never stepped harder (best three rounds 25/96 = 26%, 40% needed).
  Audit: 384 self-play and 4 arena traces, no illegal books. 64-search arena unfinished: after 16 of 48 games 3 all 6, 1 win, books 4.56, doom 14.0.
- 2026-12-30 17:20: this session now owns the new bot games, their checks and training (owner's wish, relayed). Rule from now on: a
  per-faction bot health check (Summons, all-6 rate) after every engine update and before any training or strength test.
  Nobody checked this between Aug 14 and Dec 30, and the Dec 21 corpus, Run1bot, Run1tt and Run2tt were all built on bots that did not Summon.
- Half-way check of the new set, 4,912 games: Summons per game 80-105% of healthy in all 11 factions. All 6 books: AN 59% (healthy 79%;
  82% without iGOOs, 35% with), WW 68% (79%), YS 74% (85%), OW 30% (16%). No winner: 127 (103 of them with 3 players). DS wins with fewer than 6
  books: 31. Two crashes, passed to the CWO session.
- Older runs, opponents' Summons per game counted in the arena traces: R28-R38 and R39 iter 0-13 healthy (about 20 for three opponents). R39 iter 14
  and all of R40 broken (0.0-0.3). So R39 iter 14 and R40 results are not valid either; the plateau up to R39 iter 13 has another, unknown cause.
- 2026-12-30 17:35, owner's ruling: DS winning because the Azathoth Synthesis demand is not paid is a real win condition; the fault is the enemy
  bots' negotiating. Measured on about 5,900 new games: 2,047 demands, 37 unpaid; 36 of the 37 had BG, FB or TS in the game (596 demands without them: 1
  unpaid). Those three bots have no code for the demand (the other seven enemies do); BG refused all 616 times. Passed to the CWO session.
- Owner: bots are only weakly tuned for neutral units. In the new set, all 6 books without / with iGOOs: AN about 82% / 35%, OW 37% / 25%; the other nine
  factions change by 8 points or less. Neutral Monsters alone change little.
- 2026-12-30, owner: the training corpus uses Earth maps only (the new set already does: 3-3, 3-5, 5-5).
- Neutral units in the first ~6,000 new games. Neutral Monsters: only TS, DS, FB and a few YS take them, with all-6 rates within 5 points of games
  without; the other seven ignore them. iGOOs: harmful for AN and OW. AN all 6 books by iGOOs awakened 0/1/2/3+: 65/29/17/6%; without
  the option about 82%. OW awakens 3 or more in 868 of 1,126 iGOO games. Seven of the eleven never or almost never awaken one.
  Likely cause: rules such as OW's "max 2 iGOOs" score IndependentGOOMainAction, a Soft menu step that Explode removes before scoring, so
  they never apply; AN has no iGOO rules. Proposal to the owner: no iGOOs in the corpus; keep neutral Monsters; tune later.
- 2026-12-30, owner approved: (1) the CWO session fixes the BG/FB/TS negotiation, and later the iGOO limits; (2) then a fresh set of 10,000 bot games:
  Earth maps, core neutral Monsters in 25% of games, no iGOOs, Terrors or neutral Cultists (the bots have no real rules for the last two). Generator
  ready in `bot-corpus/tools` and tested on 20 games. The set in `~/cwo/bot-corpus-v2741` is for comparison only. Training still waits for the owner's go.
- 2026-12-30 18:45: brain ported to 12557a8c (Homebrew v2.744 plus the Azathoth demand rule for every bot; not live yet), build `v2744-botpay`. ScoringTest and
  PerGameStateTest pass; 60 of 60 replays reach the same stop point. Health check on 420 new games: no crashes, Summons 85-101% of healthy, 164 demands and 0 unpaid
  (before: 37 of 2,047). Full set started: 10,003 games in `~/cwo/bot-corpus-v2744`.
- 64 searches, round-12 brain, old bots, 48 games: 5 all 6 (10%), 1 win, books 4.25, doom 14.0. At 640: 6 of 16 (38%), 1 win, 4.81, 14.3.
- 2026-12-30 19:35, owner's fixed settings for every game: OW needs 10 Gates (4 players), Demand Sacrifice needs Tsathoggua, OW Mutants cost 1 Power
  (`OpenerCheapMutants`, which also asks for units at 3 enemy Gates). All earlier self-play and full-strength arenas had none of them: a 4-player OW bot needed 12
  Gates. Now set in `SelfPlay.scala` (`houseOptions`; build `v2744-settings`) and in the generator. The set in `~/cwo/bot-corpus-v2744` was stopped at 6,341 games,
  comparison only. Health check with the settings, 420 games: no crashes, Summons healthy, all 6 books OW 40%, WW 70%, SL 82%. Full set restarted in
  `~/cwo/bot-corpus-v2744-settings`; 60 of 60 samples replay to the end, 39,738 of 39,766 decisions legal.
- 2026-12-30 21:20, full check of the new set (`~/cwo/bot-corpus-v2744-settings`): 10,002 games, 1 stopped (BG bot swapping its gate keeper for ever; fixed by the CWO
  session in 8849ec87, not live). Settings right in every game; Earth maps only; neutral Monsters in 24.7%; no other neutral units. Summons 92-117% of healthy in all 11
  factions. All 6 books: GC 93, CC 64, BG 56, YS 74, SL 74, WW 69, OW 41, AN 84, FB 73, TS 61, DS 92%. WW is low because of High Priests: 63% with, 76% without, 79% in plain
  4-player games (= healthy). YS 73% in plain 4-player games against 85% healthy: no explanation yet. No winner: 164 (116 with 3 players). DS demands 3,413, unpaid 6; those 6 are
  its only wins with fewer than 6 books, of 288. Replay on `v2744-botpay` running.
- Older plateau (arena score files, healthy bots): it was a decline, not a plateau. Average doom first to last fifth of the run: R28 7.5 -> 6.2, R29 10.4 -> 8.4,
  R36 6.5 -> 3.1, R37 9.2 -> 3.0; R39 flat at 9 then 7. One win in about 5,960 games. The 2026-09-19 code of that mode trained the policy on its own moves, weighted by how
  much better search rated the chosen move than the average one, and a resumed run had no bot games mixed in. So it mostly reinforced its own weak play: the leading explanation,
  not proven (code of late August to mid September is not in git).
- 2026-12-30 22:33: replay of the new set on `v2744-botpay` done. All 10,002 games play every recorded move; 9,999 reach the same end and winner. The other 3 are Daemon Sultan
  wins by an unpaid demand, where the auction timer is random on replay: leave them out. 6,913,040 of 6,919,645 decisions legal (99.9%). Doom equal in all but one game.
  The set passes. Step 1 (new brain from scratch on these games, then tested in each bot's seat) waits for the owner's go.
- 2026-12-31 08:56, owner's go for step 1, with the 3 Daemon Sultan unpaid-demand wins included ("it happens sometimes"): this replaces "leave them out" above.
  `known-winners.tsv` beside the games names their winner, and the loader labels them like any finished game.
- 2026-12-31 09:30: `BulkTrain.scala` streams the whole set from disk (the old trainer fits about 120,000 of 6.9M decisions in memory). Two other differences: Adam in
  batches with a falling step size instead of plain steps of 0.0001, and random starting weights. `PolicyModel.initial` / `MLPModel.initial` start from a sine pattern of
  rank 2, so all 256 hidden units begin as mixes of just two; how much that held older brains back is not measured. Checks: packed and dense outputs agree to 2e-6, gradients
  correct on 900 of 900 weights. Trained on 20 games in 47 seconds it picks the bot's move 52.6% of the time on 4 held-out games (chance 14.7%).
  Packing is slow because the effect features copy the game once per choice (44 per decision), so the first pass takes every 4th decision of all games: about 2 hours.
- 2026-12-31 11:10, first brain (`Base1`, 1.64M decisions, every 4th of all games): picks the bot's move 68.2% of the time on held-out games, but plays badly without search.
  About 73 games per seat, stopped early in the first six seats: all 6 books GC 19, CC 15, BG 5, YS 9, SL 8, WW 35% against 92, 58, 60, 73, 78, 79% for the bots; wins 3% against 36%.
- Why (`SeatProbe.scala`): it copied Moves 2-6% of the time and Attacks 0-19%. The action encoding named the Area but not what is in it, and some facts were nowhere: Gates
  nobody controls, which faction each seat is, who still has Power, the battle in progress. The caps also cut off 4 of the 21 Areas of the 5-player map, the 5th faction,
  and 2 of Daemon Sultan's 8 unit classes. Every earlier brain had these gaps.
- Fix: `ContextFeatures.scala` (CW_CONTEXT=1, facts only) with caps 21 Areas, 5 factions, 8 unit classes (settings in `~/cwo/brain-tools/env-context.sh`), and an optional
  second hidden layer (64 units). Trained on only 200,000 decisions it reaches 71.4% overall and 22% on Moves; the old encoding with a like amount of data 64.3% and 1%.
  25 games per seat without search, all 6 books / wins: GC 19 / 6, YS 8 / 5, SL 4 / 1.
- Next: the same on all games, then `BulkCorrect`: the brain plays each bot's seat and is taught what the bot would have done in the positions the brain gets itself into.
- 2026-12-31 15:10, `Ctx1` (context features, second layer, 1.64M decisions): 76.6% of held-out bot moves; Moves 35%, Attacks 57%. In the bots' seats without search, 240 games each
  (4, 3 and 5 players), all 6 books / wins: DS 90/10, GC 85/20, AN 69/9, CC 61/20, TS 54/7, YS 37/26, WW 37/14, BG 37/18, OW 33/8, SL 23/10, FB 6/0; together 49/13.
  Its 330,000 decisions were labelled with the bot's move (`corr1`); `Ctx2` trains on both sets from `Ctx1`.
- 2026-12-31, owner's go: before step 2, test how much carries over to a faction the brain has never played (`~/cwo/brain-tools/transfer.sh`). GC and AN are each left out, with the
  faction label always shown or hidden in half of the training decisions; each is then tested untrained and after 10 of its games (TT Leng has 11 finished human games, 7 of them wins).
- 2026-12-31 17:34, `Ctx2` (corrections from `corr1`): all 6 books 55.5%, wins 16.7% over 2,640 games in the 11 seats (Ctx1: 48.8 and 13.3). Weakest: SL 25/12, FB 29/5, OW 34/10.
- 2026-12-31 20:55, transfer test, 120 games each without search, all 6 books / wins. Brain trained on half of the bot games and `corr1`, without the tested faction's decisions.
  GC (bot 92/23, full brain `Ctx2` 80/19): never trained 42/12, after 10 games 75/16; label hidden half the time 53/12 and 78/12.
  AN (bot 85/14, full brain 72/9): never trained 3/1, after 10 games 55/10; label hidden half the time 0/0 and 40/5.
  A first tuning on the 10 games was too weak (the step size never got past its warm-up): GC 55/12 and 52/17, AN 2/0 and 5/0. Settings that work: 20 epochs, lr 0.0007,
  batch 64, warm-up 50 steps. Hiding the faction label does not clearly help, so it stays shown.
- 2027-01-01, owner: keep `Ctx2` as it is for future factions. Read-only copy with build, tools and checksums in `~/cwo/brain-snapshots/all-bots-2026-12-31`; every faction is tuned
  from a copy and keeps its own brain. Go for step 2 (train on the human Tcho-Tcho games, then 200 Leng games against full-strength bots). Step 3 (self-play) needs its own go.
- 2027-01-01 00:38, all 38 human games with Tcho-Tcho packed on the 17 engines they were played on (`BulkPack --focus TT --partial`), with the tribe (Leng, Tsang, Sarkomand) now in
  the context features. 4,541 decisions. Leng: 7 wins, 4 losses, 5 openings. Game 486 ended as a "win" with 5 spellbooks: not a win by the owner's rule, left out of training.
- Held-out check (tuned without 2 Leng wins and 1 loss): the match with the human move rises from 51% to 58% (Leng wins only), 60% (Leng, wins three times), 60-61% (plus the other tribes' games).
- 2027-01-01, step 2 result. Leng against 3 full-strength bots, Earth 4-player, no search, 200 games each (same seeds), all 6 books / wins: untrained `Ctx2` 20 / 0 (1 win, 0.5%);
  all human games 4 epochs 42 / 17; all human games 15 epochs (`Leng-all15`) 59 / 28; Leng games only, 15 epochs 47 / 20. `Leng-all15` on 400 fresh games: 58 / 21, the number to use
  (the 28 was the best of three). Every win had all 6 books; no game had more books than requirements met. 180 logged games (`SeatLog.scala`) agree: 54 / 23.
  Still missing most often: 3 Elder Signs at once (38% of the 400 games). Snapshot: `~/cwo/brain-snapshots/tt-leng-2027-01-01`.
- 2027-01-01, `Leng-all15` with a 32-branch search, 204 games: all 6 books 64%, wins 32% (65). The same 204 line-ups without search: 60% and 22% (44). About 2 chances in 100 that
  a gap this size in wins is luck. About 140 s a game with 6 games running at once. 320 branches not tested. Step 3 waits for the owner's go.
- 2027-01-01, owner's go for step 3 (self-play with a 32-branch search). Proposed targets: 40% wins with the search, 30% without; stop and report after two rounds in a row without a gain.
- Step 3 code: `BulkSelfPlay.scala` plays the focus seat with a search against the tuned bots and writes BulkTrain records (move target = the search's most visited move, value label =
  the existing scoring, wins and other games in separate folders; 5% of moves drawn from the visit counts for variety; "won" needs all 6 books). `BulkTrain --value-only` lets a
  folder teach only the value net. Round 1: 420 games with 32 branches from `Leng-all15`. Each round is tested without search on 400 line-ups and with 32 branches on 200, same as before.
- To fix before Tsang and Sarkomand are trained: the 256 action-kind slots are full since the human games were added. The last 4 slots are shared by about 30 rare kinds, among them
  several Idolatry and Doomsday actions (the log line "overflowing: 0" is wrong after a saved vocabulary is loaded). Leng's own actions have their own slots, except any met later.
- 2027-01-01, for the next engine port: Homebrew v2.753 (2eaf0f86, `solo/Battle.scala`) lets a Flying Polyp use Invisibility again in later Battles. The brain's engine (12557a8c) and every game made on it
  have the old limit, so Crawling Chaos is slightly weaker there. Not changed in the middle of step 3, so that rounds stay comparable.
- 2027-01-01, step 3 round 1: 420 self-play games with 32 branches from `Leng-all15` (all 6 books 69%, wins 30%, 48,000 decisions; the search changed the move in 12% of them), retrained
  6 epochs with the human games mixed in (`~/cwo/brain-tools/roundtrain.sh`). No search, the same 400 line-ups, all 6 books / wins: before 58 / 21; moves learned from all games
  (`Leng-r1-both`) 64 / 30; moves learned from won games only 62 / 28. The first goes on to the 32-branch test. Snapshot `~/cwo/brain-snapshots/tt-leng-round1`.
- 2027-01-01, `Leng-r1-both` with 32 branches, the same 204 line-ups, all 6 books / wins: 74 / 34 (70 wins). Before self-play: 64 / 32 (65 wins). The rise in all-6 is probably real (about 3-4
  chances in 100 of luck), the one in wins is too small to tell. Without search it was clear (21 to 30%). Round 2 started from `Leng-r1-both`: 420 games, seeds 3001 and up.
- 2027-01-01, wider description of the game (`NeutralFeatures.scala`, `CW_NEUTRALS=1`, settings in `~/cwo/brain-tools/env-neutral.sh`): neutral cards, their owners and units, iGOOs and their books, game options,
  the other maps, 192 more action-kind slots and spare room. State 1546 -> 2560, action 497 -> 921 inputs. It sits at the end of both vectors, so older brains load with zero weights there; in Earth games
  without neutral units every new input is zero (checked with `NeutralTest` at each decision of 12 Leng games). Leng stays on the old settings until it is done; Tsang starts on the new ones.
- **2027-01-01, combat and powers of everyone (owner's request).** Added to the new encoding (`CW_NEUTRALS=1`, state 3236, action 1837, build `v2744-neut3`), for every faction and for neutrals:
  the dice one unit of each class rolls now, by seat; results that need no dice (Bastet, Queen Nitokris, Black Sphinx, Pale Rider with Death, Hagarg Ryonis, Voonith); expected Kills and Pains on both sides in the Area a move names;
  which enemies are in that Area, with their innate powers, earned books and units, each faction/book/unit class on its own fixed input (alternate books have their own).
  For neutral cards also: cost, dice and a by-hand table of what each card's power does (18 kinds of effect), how close each iGOO's spellbook is, and whether a move earns or approaches one.
  Faction powers are NOT described by hand: the brain sees which are in play and learns from games what they do. Results added by books chosen during a battle (e.g. Mummies' Curse) are not in the expected numbers.
  The new inputs have zero weights in Leng-r1-both, so it plays as before. Checked with `NeutralTest`: 3 Leng games and 6 Sarkomand games (3 and 4 players, against BB/SW/DGT) ran through; the 5-player run crashed in the engine (Cat from Venus capture with a single target), reported to the CWO session. Sarkomand training waits for that fix.
- 2027-01-01, which snapshot starts Tsang best (untrained on Tsang self-play, no search, same 200 line-ups, seeds 511+), all 6 books / wins: all-bots brain 2 / 0; `tt-leng-2027-01-01` (human Tcho-Tcho games, all tribes) 44 / 12;
  `tt-leng-round1` 55 / 14. Leng training carries over; each later Leng snapshot gets the same test. Results in `~/cwo/brain-tests/tsang/`.
- 2027-01-01, Leng round 2 self-play, 420 games from `Leng-r1-both` with 32 branches: all 6 books 72%, wins 34%, no errors (first half 73 / 38, second half 72 / 29; round 1's 420 games 69 / 30). Two brains trained from it: new games only (`Leng-r2-both`), both rounds' games (`Leng-r2-all4`).
- 2027-01-01, engine port for Tsang and later: Homebrew v2.755 (b8536443), build `v2755-neut`. Takes in the Cat from Venus crash fix, The Shadow Pharaoh rolling 2 dice and Bokrug 1 (owner's decision), Flying Polyp Invisibility and a Bot3 gate-holder fix. Leng stays on its frozen 12557a8c builds until it is done, so its rounds stay comparable. Still to do before training on it: bot health check.
- 2027-01-01, `v2755-neut` ran 24 Sarkomand games (12 with 5 players incl. BB/SW/DGT, 12 with 4 players against the tuned bots) without a crash; `Leng-r1-both`, untrained on Sarkomand self-play, got all 6 books in 21 and won 9. The Cat from Venus capture itself did not show up in them.
- 2027-01-01, Leng round 2, no search, the same 400 line-ups as round 1, all 6 books / wins: round 1 64 / 30; new games only (`Leng-r2-both`) 66 / 29; both rounds' games (`Leng-r2-all4`) 70 / 30. `Leng-r2-all4` goes to the 32-branch test and the Tsang test; snapshot `~/cwo/brain-snapshots/tt-leng-round2`.
- 2027-01-02, `Leng-r2-all4` with 32 branches, the same 204 line-ups, all 6 books / wins: 72 / 32 (round 1: 74 / 34). No gain: first of the two allowed. As the start for Tsang (200 line-ups, no search): 60 / 14 (round 1: 55 / 14).
- 2027-01-02, where Leng loses (`~/cwo/brain-tools/losses.py`; 408 games with 32 branches, rounds 1 and 2 together: 136 wins, 265 losses, 7 without a winner): 161 of the losses had all 6 books, and in 87 of those Leng was 9 or more Doom behind the leader. Leng's average Doom is 32 in wins and 24 in losses; the leader has 37 when Leng loses. Leng wins about half of the games that end by turn 6, 31% on turn 7, 23% on turns 8 and 9. Lowest win rate with Yellow Sign at the table (23%), then Crawling Chaos (27%) and Black Goat (30%). So Doom now costs more games than spellbooks.
- 2027-01-02, round 3 started from `Leng-r2-all4`: 420 games with 32 branches, seeds 3201 and 3301 up. Same recipe; trained on all three rounds' games. If it brings no gain: stop and report.
- 2027-01-02, round 3: self-play 420 games 73 / 29. `Leng-r3-all6` (all 1,260 games), all 6 books / wins: no search 68 / 30 (400), 32 branches 68 / 25 (204), Tsang start 56 / 11. Second round in a row without a gain: self-play stopped, options to the owner. Snapshot `tt-leng-round3`. Best overall: `tt-leng-round2` (no search 70 / 30, search 72 / 32, Tsang 60 / 14).
- 2027-01-02, why it stalls. (1) The 32-branch search adds nothing any more: rounds 1-3 together 31% wins with it (187 of 612), 30% without; it changed 12%, 8.5%, 6.5% of the moves, and self-play only teaches moves the search changes. (2) The training label hardly separates winning from losing well. Average label in the 1,260 games: win 1.00; loss with all 6 books 0.78 (behind by 3 Doom or less 0.85, by 4-8 0.81, by 9+ 0.74); loss with fewer books 0.51. The sixth book is worth about +0.27, turning such a loss into a win +0.22. Proposed to the owner; nothing changed.
- 2027-01-02, `Leng-r2-all4` with 320 branches: 36 games, 30 with all 6 books, 13 wins (36%), about 30 minutes a game with 7 at once. Too few to say it beats 32 branches. Stopped to free the PC.
- 2027-01-02, owner chose option A: for Leng self-play the score of a game not won is multiplied by 0.6 (a win stays 1.0; partial credits keep their proportions; the score of a position by itself is unchanged).
  `~/cwo/brain-tools/rescale.py` applies it to stored games: rounds 1-3 relabelled (`leng-r*-w6`; at the last decision of games not won 0.67 -> 0.40). Only the value net was retrained on them (`Leng-w6-value`, moves identical to `Leng-r2-all4`),
  so the search already aims at the new score while it makes the next 420 games (seeds 3401 and 3501 up). Then train on all four rounds; the human games give moves only, as their labels use the old score. Same tests as before.
- `CW_TT_TRIBE=Sarkomand` now always adds the owner's setup (for X players: X iGOOs of cost 2 or 4, plus X monsters or X Terrors). `Leng-r1-both`, which has never seen a neutral unit, plays it without errors.
