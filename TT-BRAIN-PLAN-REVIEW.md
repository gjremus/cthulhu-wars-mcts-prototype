# Review of the Tcho-Tcho brain plan (Run 1), and proposed changes

**Written:** 2026-12-20. This replaces my earlier GENERALIST-BOT-PLAN.md, which misread the
project. Its corrections are in section 2.

## 1. The existing plan, as I now understand it

- **Method:** MCTS search guided by a policy net and a value net, trained by self-play and by
  arena play against the hand-tuned bots. It uses curriculum stages and a shaped reward that
  already builds in the real win rule (6 spellbooks plus top doom; see `Outcome.scala`).
- **It worked for the base-4 factions.** From `brain-dashboard/performance_cache.json`:

  | Run | Mode | Games | Wins | Avg doom |
  |---|---|---|---|---|
  | R25 | Self-play | 887 | 31% | 32.0 |
  | R26 | Self-play | 470 | 51% | 34.1 |
  | R26 | Arena vs tuned bots | 81 | 95% (77) | 41.0 |

  The R25 weights were lost; only the meta file remains (`RUN1_SETUP.md`).
- **Later runs (R27–R40)** pushed on generalisation and ran into degradation. Early-termination
  thresholds were wrong, the iteration-14 corpus was too small, and training wasn't
  score-weighted (`TRAINING_IMPROVEMENTS_LOG.md`).
- **The pivot:** one generalist brain wasn't going to work, so the new direction is **one brain
  per faction**, for each faction without a tuned bot. Those factions only have empty
  placeholder bots that exist so the game doesn't crash. **TT-Leng is first.**
- **Run 1 (TT-Leng):**
  1. Generate a large bot corpus from the 11 tuned factions.
  2. **Iteration 0:** pretrain with `PolicyRun traintrace` on that corpus plus the TT user wins
     at 100×, warm-starting from R39 iteration 11.
  3. Loop: the TT brain plays (self-play and arena against tuned bots), retrain, repeat, with
     curriculum targets rising in stages.

## 2. What I got wrong before
- I treated BotTT, BotBB and the others as real bots. They are empty shells. **Only GC CC BG YS
  WW OW SL AN DS FB TS have real bots.**
- I said the brain had never won. It won consistently in the base-4 runs (above). I had tallied
  only R37–R40 arena files, many of which were games cut short on purpose by early termination.
- I proposed a generalist brain. You had already tried that direction and pivoted away from it.
- Much of my "strategy" (MCTS plus nets plus self-play, the win rule in the reward) **is what you
  already have.** It isn't a change, and I've dropped it from this document.

## 3. What I'd keep as is
- One brain per faction, TT-Leng first.
- MCTS plus policy and value nets, self-play and arena against the tuned bots, curriculum stages.
- The shaped reward with the 6-spellbook rule.
- Warm-starting from a strong base-4 checkpoint.
- Using the bot corpus as pretraining, not as the bot.

## 4. What I'm proposing differently

### A. Iteration 0 can't work as currently wired. Fix this before running it.
Checked in the code:

1. **Every trace is replayed into the base-4 game.** `TrainTrace` → `LearnFromUser.examplesFrom`
   → `SelfPlay.newGame()` = GC/BG/YS/CC, 4-player Earth, fixed seating. Any trace with other
   factions or another seating fails to parse. The failures are swallowed by `catch`, or worse,
   partly replayed into the wrong board. With four random factions from 11, about 1 game in 330
   has exactly the base-4 factions, and the matchup scripts force FB into most games. So
   **almost none of the 200k corpus would reach the nets**, and the TT user wins can't replay
   at all.
   **Fix:** build each game from its setup line (factions, seating, map, options).
   `tt-corpus/tools/replay-src/Replay.scala` does this, and the bot traces need to keep that line.
2. **`traintrace` trains only the value net.** The policy net learns nothing from the corpus.
   It also always saves as "R39 iteration 14" into `checkpoints/best.*`, overwriting the
   warm-start lineage.
3. **`start-run1-training.sh` can't succeed.** It passes only the trace directory, so the
   checkpoint, epochs and learning rate fall back to defaults. It then waits for a
   `brain-model.onnx` that nothing produces, and exits with an error even if training worked.
4. **Engine state leaks between games in one JVM.** Batch replays failed on TT games that
   replay perfectly on their own (TT 1006, 1057). Run one JVM per game, or find and reset the
   shared state.
5. **The brain's `engine-copy` isn't in git.** Nothing in `mcts-src` references TT. Confirm the
   copy on the Mac includes `FactionTT` at the deployed version.

### B. The action vocabulary breaks the warm start from R39 into TT
`ActionFeatures.kindSlot` gives each action class a slot number in the order it's first seen in
the process. That numbering is **never saved with a checkpoint**, and there are only 64 slots;
later classes hash into the last 4. In the base-4 runs the encounter order was stable, so this
didn't show. For TT it will:
- The order changes, so R39's policy inputs mean different things.
- TT adds 49 TT-only action classes on top of about 180 base ones, so most collide.

**Minimum fix:** save the vocabulary with each checkpoint and reload it before encoding.
**Better fix (the one genuinely new idea here):** describe each candidate action by its
**effect**, not only its name. Clone the game (`Cloning.scala` exists), perform the action,
and record the change in generic quantities: power, doom, Elder Signs, units by role, kills and
losses, gates, spellbook requirements met, and doom or power given to or taken from others.
Keep a learned name embedding as an extra input.

This matters for "bots for new factions without hand-tuning". In a typical TT win (#1014) only
29 of 575 TT actions are TT-only classes. Those few are the faction's identity (Sycophancy,
Fulmination, Hierophants, Dark Rituals). A name-only encoding can never transfer anything to
them from the bot corpus; an effect encoding can. The same holds for every later faction.

### C. Use the bot corpus for what it can teach a TT brain
- The **value net** transfers: the state encoder is faction-agnostic.
- The **policy** transfers for the generic decisions (most of TT's moves), and for TT-only
  actions only through effect features (B).
- So **keep every complete game, wins and losses.** The plan to trim to the top 10k *wins* per
  faction throws away the losing positions the value net needs. Balancing to 10k wins per
  faction stops mattering, which ends the corpus generation now instead of chasing DS and OW
  wins.
- Drop incomplete games. The last status had 60% of traces incomplete.
- Store the corpus as compressed shards in Drive or a bucket (~58 GB); commit only a manifest.

### D. Use the human TT games properly
- There are 11 replay-verified wins and 6 graded losses (`tt-corpus/`), not 7 wins. Three of
  the original 7 were wrong: #483 is unfinished, #512 is a loss, and #797/#791 were mislabelled.
- 100× weight on 7 games teaches the net to memorise them. Instead:
  - Use them as **value-net calibration**: does it predict the winner?
  - Use them as a **policy agreement check**: how often does the brain's top move match yours?
  - Train on them at modest weight, with the graded losses at lower weight.

### E. Replace targets and early-termination thresholds that came from base-4 or empty bots
- "Bot-level = 2 spellbooks + 14 doom" for TT was anchored on empty-shell or FB numbers.
  Anchor instead on what winning TT looks like. In the human wins, TT averages about 34 doom
  and all 6 spellbooks; in strong losses it reaches 6 spellbooks and 24–32 doom.
- Early-termination thresholds tuned on base-4 doom-per-turn curves will kill most early TT
  games; iteration 13 dropped to 3% completion for exactly this reason. **Derive TT thresholds
  from the TT corpus's doom and spellbook progress by round** (I can compute these from the
  replays), or turn termination off for the first iterations.

### F. Measure TT the way it will be judged
- Arena: TT brain against tuned bots, rotating seats.
- Win = engine `GameOver` winner, with the 6-spellbook rule.
- Report killed games separately.
- Report per tribe. Leng first is fine; Tsang has 4 human wins and Sarkomand none.

### G. For the next factions: separate brains, shared head start
Keep one brain per faction. But do the expensive part (pretraining on the bot corpus, with
effect features) **once** as a shared base checkpoint, then fine-tune per faction (TT, then BB,
DC, FM, TB, XSS). Otherwise iteration 0 is redone for every faction. Human data per faction
(long games with a human playing it): BB 35, TT 22, DC 10, TB 9, CS 4, XSS 3, FM 2, SW 0.

## 5. Order of work
1. Fix A1–A5. Verify by replaying the TT corpus and a bot-corpus sample through `traintrace`
   and checking the example counts. Each game should produce hundreds of examples, not zero.
2. Fix B (save the vocabulary now; effect features next).
3. Stop corpus generation. Ship the complete games to Drive or a bucket with a manifest.
4. Run iteration 0 (value net and policy net), warm-starting from R39 iteration 11 with the
   saved vocabulary.
5. Compute TT thresholds and targets from `tt-corpus` (E). Then start the TT self-play and arena
   loop, measured as in F.

## 6. Open questions, answered
1. "TBB" is `TB`, The Burrowers Beneath. (Your answer.)
2. The Mac's `engine-copy` can't be inspected from the cloud session, and it was never in git.
   One thing is certain from the brain code: it was a locally edited engine. `mcts-src` uses
   `game.phase` and `game.chaosGateRegions`, and no branch of the fork has either. So the harness
   no longer depends on it. It now builds from a pinned fork commit (section 7).

## 7. Status of the fixes (2026-12-20, done without the bot corpus)

| Item | Status | Where |
|---|---|---|
| Harness engine | **Done.** It builds from fork `homebrew` @ `042499cd8` (Homebrew v 2.710, which has every faction) via `build/fetch-engine.sh`. It no longer depends on the Mac-only `engine-copy`. The two members the old copy had added (`game.phase`, DS state on `Game`) are now in `mcts-src/EngineCompat.scala`. | `build/` |
| A1: game built from the log's setup | **Done.** `GameLog` reads server logs (setup line), Run-1 `.trace` files and raw SimRunner dumps. Bot traces record no setup, so the seating is inferred: SimRunner `4 N --save-all` is Earth 3.5, no options, random seating with GC first. Each allowed permutation is replayed and the one where every move is legal is kept. Replay stops at the first bad action instead of skipping it. | `mcts-src/GameLog.scala`, `LearnFromUser.scala` |
| A2: traintrace | **Done.** It trains policy and value, loads the checkpoint you give it (the old one set a property `Checkpoint` never read), takes `--tag/--iter/--out`, never writes `best.*` of the source, uses manifest weights, holds out whole games, and reports value loss and policy top-1. | `TrainTrace.scala` |
| A3: run scripts | **Done.** `build/run1-iter0.sh` runs stage A (bot corpus → base) when given `--bot-corpus`, then stage B (TT human corpus → iter0). The old scripts now call it. | `build/run1-iter0.sh` |
| A4: state leaking between games | **Root cause found and fixed for TT.** `TTExpansion` kept 5 per-game flags on a global object that `new Game()` never reset, so replay results depended on which game ran before. Engine patch `0001` moves 4 of them onto `Game` (clone-safe) and resets the tribe library per game. After the patch, both replay orders give identical results. Large corpora also extract as one JVM per shard. | `build/engine-patches/` |
| A5: engine not in git | **Done** (pinned commit + patches). | `build/ENGINE_COMMIT` |
| B: action vocabulary | **Done.** `best.kinds` is saved beside every checkpoint and loaded before the policy. `CW_KIND_SLOTS` widens the kind one-hot: 64 slots could not hold the 93 action kinds in TT games (33 shared 4 hashed slots). 64-slot checkpoints such as R39 migrate into the wider layout. **Effect features done (opt-in, `CW_EFFECTS=1`):** each candidate is also described by what it does (26 inputs: my and the opponents' change in power, doom, Elder Signs, spellbooks, requirements met, gates and units by type; whose decision is next; battle, pending roll/draw, game over/win). Measured from a copy of the game that performs the action; about 0.8 ms per candidate. Checkpoints without the block migrate in with zero weights on it. | `ActionEffects.scala`, `EngineGlobals.scala`, `ActionFeatures.scala`, `Checkpoint.scala`, `EncodingLayout.scala` |
| Effects, measured | Human TT corpus (38 games, 2,991 TT decisions, holdout 306 from whole held-out games), 12 epochs, lr 1e-4. Policy top-1 on held-out games, chance 18.7%: cold start 18.3% without effects, **23.2% with**; from R39 21.6% both, holdout NLL 3.50 → 3.46. Small holdout, so a modest signal; the bot corpus is the real test. `build/run1-iter0.sh` now sets `CW_EFFECTS=1` by default. | |
| New: engine globals shared by copies | **Guarded.** TT (pre-patch engines), TS and DS keep per-game state on global objects that `Cloning.copy` shares with the real game; a look-ahead on a copy changed the real game (TT game 797 diverged at action 890). `EngineGlobals.guarded` saves and restores those fields around every look-ahead, out-of-turn exploration and MCTS simulation. | `EngineGlobals.scala`, `MCTS.scala`, `GameLog.scala` |
| New: replay matching was random | **Fixed.** The auction menus (Thousand Forms, Ghroth, Azathoth Synthesis, Entropy Siphon) jitter a hidden `time` argument with `random()`, so which recorded offers matched changed from run to run. Matching now ignores that argument. Extraction is deterministic. | `GameLog.scala` |
| C: keep complete games | **Partly.** The pipeline accepts losses and samples with `--max-games`. Moving the corpus off the Mac is still pending. | |
| D: human games weighted | **Done.** Manifest `value_weight` / `policy_weight`; policy only from TT's seat (`--focus TT`). | |
| E: TT thresholds | **Done.** Derived from the corpus. Any faction can now have `CW_MIN_SCORE_<CODE>` and `CW_KILL_MIN_AP`. See `tt-corpus/TT-THRESHOLDS.md`. | `EarlyTermination.scala`, `CorpusCurves.scala` |
| F: evaluation | **Done.** `CW_FOCUS=TT` seats TT against random tuned-bot opponents. `FocusArena` reports WIN / LOSS / NOWINNER / UNFINISHED per tribe. Arena traces write UNFINISHED instead of LOSS, plus winners, seating, and the 6-spellbook flag. `ALL_DOOM` no longer assumes base-4 (it would have crashed on a TT game). | `FocusArena.scala`, `SelfPlay.scala`, `PolicyRun.scala` |
| New: menu loops | **Fixed.** The TT brain stalled to the decision cap in 3 of 4 games: Idolatry cancel → main → Idolatry, then source↔unit and add↔undo cycles inside the menu. `LoopGuard` drops custom `*CancelAction` back-outs when other choices exist, and `CycleBreaker` forces an untried option after a decision repeats. Now 8/8 games finish. | `Engine.scala` |

### Measured on this setup (cloud container, no bot corpus)
- The TT corpus on the pinned engine yields 6,779 value and 1,489 TT policy examples from 17 games. The old code produced a handful.
- 8 of the 17 finished games replay to GameOver with the recorded winner. The others stop where they use actions that were later renamed or removed (`TTSycophancy*`, `TTIdolatryTargetAreaAction`, `AnimatedRushUnlockMainAction`, ...). Their decisions up to that point are kept, labelled from the manifest's known result.
- R39 iter11 warm-start loads (777/128/256). It migrates to 160 kind slots. Value holdout loss drops 0.90 → 0.79 in one epoch on 16 games.
- The TT brain (greedy, trained only on these 17 games) plays complete 4-player games against the tuned bots. It loses all of them, about 6–16 doom by round 8. That is the expected starting point, not a result.

### Next, once the bot corpus is reachable
1. `build/run1-iter0.sh --bot-corpus <traces> --shards 8 --max-bot-games 10000` (set `CW_KIND_SLOTS=256` for the whole run).
2. Self-play + arena loop with `CW_FOCUS=TT CW_KIND_SLOTS=256 CW_CKPT_DIR=<iter0 dir>`, kills set per `TT-THRESHOLDS.md`.
3. 5-player maps: most human TT games are 5-player Earth 5-5. The encoder caps are 17 regions and 4 factions, so the 5th seat and extra regions are dropped. Raise `CW_MAX_FACTIONS`/`CW_MAX_REGIONS` (checkpoints migrate) before training on 5-player games in earnest.
4. Upstream engine patch 0001 to the fork. It is a real bug for live games too: undo rebuilds `Game` but kept the old TT flags.

## Run 1 result: bot corpus then human TT games (Dec 2026)

Same 38 human TT games, same holdout (3 games, 306 TT decisions, chance 18.7%), 12 epochs, lr 1e-4,
256 kind slots, effect features on.

| Start | Bot pre-training | TT top-1 before TT training | TT top-1 after | TT NLL after |
|---|---|---|---|---|
| R39 | none | 19.0% | 21.6% | 3.463 |
| `checkpoints/Run1bot_stageA` | 8,000 bot games (`bot-corpus/`), 1 decision in 64, 3 epochs | 50.0% | **50.7%** | **1.724** |

Stage A alone (bot games only, no TT data) already predicts the human TT move half the time, so
most of the gain is general Cthulhu Wars play, not TT-specific play. Bot holdout top-1 went
34.4% -> 52.8% over 3 epochs and was still rising.

Caveats: the TT holdout is only 3 games (about +/-3 points of noise; the 29-point gap is far
outside it). The mixed vocabulary has 273 kinds, so 21 overflow into shared slots at 256;
raise `CW_KIND_SLOTS` to 320 for the next run. A 13 GB heap with 110k examples was killed
by the 15 GB container; 11 GB with 88k examples fits.

Next: more stage-A epochs and all 9,997 games (needs a streaming loader or a bigger box);
cross-validate the TT fine-tune across several holdout splits; then the self-play + arena loop
with `CW_FOCUS=TT` from `checkpoints/Run1tt_stageB`.

### 5-fold cross-validation (all 38 TT games, each held out once; `traintrace --fold K/5`)

| Fold | TT holdout decisions | stage A -> TT, top-1 / NLL | R39 -> TT, top-1 / NLL | chance |
|---|---|---|---|---|
| 0 | 703 | 47.5% / 1.850 | 24.9% / 3.318 | 19.5% |
| 1 | 644 | 47.2% / 2.027 | 30.6% / 3.177 | 20.1% |
| 2 | 679 | 42.6% / 2.149 | 25.3% / 3.444 | 20.5% |
| 3 | 270 | 51.1% / 1.894 | 25.2% / 3.234 | 18.7% |
| 4 | 508 | 46.3% / 2.047 | 23.8% / 3.181 | 20.5% |
| all | 2,804 | **46.4%** | **26.1%** | ~20% |

Bot pre-training wins every fold by 17-26 points. The single split above (50.7%) was an easy one.

### First real games: greedy Leng vs tuned bots (`FocusArena`, `CW_TT_TRIBE=Leng`, 4 players, 20 games each)

| Brain | TT doom avg | TT spellbooks avg | best opponent doom avg | wins |
|---|---|---|---|---|
| `Run1tt_stageB` (bot games + human TT) | 9.2 | 2.4 | 43.0 | 0/20 |
| R39 only | 5.4 | 2.8 | 37.9 | 0/20 |

Imitation alone does not win. Before these games could finish, three brain-only loops had to be
fixed (commit 85b6dd63): Idolatry add/undo, swapping which own unit holds a gate, and alternating
picks at a repeated menu. Self-play from `Run1tt_stageB` started 2026-12-22 into
`checkpoints/Run1tt_selfplay` (starts as a copy of stage B):
`PolicyRun selfplay 16 1 256 par 0.0001 32 10 12 32 2` with `CW_FOCUS=TT CW_TT_TRIBE=Leng`.
