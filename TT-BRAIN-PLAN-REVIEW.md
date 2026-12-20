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

## 6. Open questions for you
1. Is "TBB" the faction coded `TB` in the engine?
2. Is the Mac's `engine-copy` at a version that includes TT?
