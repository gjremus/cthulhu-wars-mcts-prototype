# Generalist bot plan: new factions without hand-tuning

**Written:** 2026-12-20, from a review of this repo, the game fork's branches, the tools repo
and every game on the CWO server.
**Replaces:** R41-PLAN.md, TRANSFER_LEARNING_PLAN.md, R40_ITER4_BOT_CORPUS_PLAN.md and the
"Run 1" corpus plan. Read this first.

## Goal
Bots for factions that have no hand-tuned bot (TT, BB, DC, FM, TB, XSS, and later CS and
SW), without tuning each one by hand.

## Constraints
1. **Very few human games.** On the server, long games (1,000+ actions) with a human
   playing the faction: BB 35, TT 22, DC 10, TB 9, CS 4, XSS 3, FM 2, SW 0.
2. **Bot games are easy to generate, but only for the 11 hand-tuned factions** (GC CC BG YS
   WW OW SL AN DS FB TS), never for the targets.
3. **New factions often work in completely different ways.** That's the point of them. No
   corpus of other factions can show what a unique ability is for.
4. **Winning needs all 6 spellbooks and the highest doom.** Highest score alone is not a
   win (the engine's rule: `contenders = hasAllSB; winners = max doom among them`).

---

## Part 1: Review of where things stand

### Results so far: the brain has never been competitive
Arena results from `arena-traces/` (20,606 games) and the checkpoint metadata:

| Run | Brain's average place (4 players) | Brain's average doom | Win rate |
|---|---|---|---|
| R37 (iterations 0–9) | 3.9 | ~5 | 0 |
| R39 (iterations 1–12) | 3.8 | ~9 | 0 |
| R40 iteration 2–3 | 3.8 | ~9 | 0 |

R40 iteration 1 *looks* better (70% "highest doom"), but those games were cut off early:
the top doom in a game averaged 10. Every `best.meta` records `winrate=0.0`. After about
40 runs the brain finishes last against hand-tuned bots that reach 30–45 doom.

### The 200k bot corpus
- The newest status in git (`sim/RUN1-CORPUS-GENERATION-COMPLETE.md` on the fork's
  `run1-corpus-generation` branch, Dec 14): 354k traces, **only 140k complete (60%
  incomplete)**, FB winning 47% of the complete games, DS with 0 wins, generation
  still running.
- **It isn't on GitHub or in Google Drive.** It lives only on the Mac (~58 GB). GitHub
  rejects repositories that size, so pushing it to git was never going to work, and that
  is probably why the push failed. Store it as compressed shards in Drive or a cloud bucket.
- The plan was to keep only the top 10k **wins** per faction. That discards exactly what a
  value net needs: losing positions labelled as losses. Keep every complete game.
- The matchup scripts force FB into most games, which skews the data.
- The R41 audit's corpus maths is wrong: it projects 67–82% "win rates" per faction.

### The training code can't learn from new-faction games yet
| Problem | Where | Effect |
|---|---|---|
| Replays every log into a fixed GC/BG/YS/CC game, ignoring the setup line | `LearnFromUser.examplesFrom` → `SelfPlay.newGame()` | Non-base games turn into near-empty example lists, silently |
| The brain's `engine-copy` has no TT, BB, DC, FM, TB or XSS | build/build.sbt `engine-copy/solo` | Can't encode, replay or play the target factions |
| Action-type numbering assigned by first sight, never saved, only 64 slots | `ActionFeatures.kindSlot` | Action-type slots can mean different things in each process. The homebrew engine has hundreds of action classes, so most collide into 4 shared slots |
| Engine state leaks between games in one JVM | engine singletons (see the Game.scala note "singleton persists across `new Game()`") | Batch replays fail on games that replay fine alone (confirmed: TT 1006, 1057) |
| `traintrace` trains the **value net only**, and always saves as "R39 iter 14" | `TrainTrace.scala` | No policy learning from the corpus; overwrites the wrong lineage |
| Plan expected the brain to work on 7 TT wins at 100× weight | R41-PLAN | Because of the first row, those wins contributed almost nothing |

### What's good and worth keeping
- **The state encoder is faction-agnostic by design.** Seats are relative ("me", "left of
  me"), units are encoded by role, and it never says "if faction == X". This is the right
  foundation.
- `EncodingLayout` already supports growing capacities and warm-starting.
- **The engine is a perfect simulator for every faction, new ones included.** It produces
  every legal move, handles every unique ability and scores the game exactly. This is the
  most valuable asset here.
- **Every target faction already has a basic bot** (`BotTT` 429 lines, BB 224, DC 247,
  FM 146, XSS 195, CS 341, SW 136, TB 1,285; the tuned bots are 730–3,200). They're weak
  but legal, so they can generate games for the target factions.
- The TT corpus (`tt-corpus/`): 11 wins and 6 graded losses, each replayed and checked on
  the engine version it was played on.

---

## Part 2: Strategy

**Imitation can't produce a bot for a faction whose abilities nobody has demonstrated.** The
only thing that knows what a unique ability does is the engine. The bot's strength has to
come from **search on the real engine**, guided by a **faction-agnostic evaluation** learned
from bot games of other factions. Then the bot **improves itself by self-play** in the
target faction. This is the AlphaZero / expert-iteration recipe, with the bot corpus as a
head start rather than as the bot.

```
  bot corpus (11 factions)  ──►  generic value net + generic move prior  ──┐
  human games (few)         ──►  checks and calibration only               │
                                                                           ▼
  engine (any faction) ──►  MCTS search on the real rules  ──►  self-play in the target faction
                                                                           │
                                            retrain value net + prior  ◄───┘  (repeat)
```

### Key design decisions

**1. Describe actions by what they do, not by their name.** This is how unique abilities are
handled. For each legal action, clone the game, perform it, and record the change in
generic quantities:
- power, doom, Elder Signs
- units on the map and by role, units killed and lost
- gates controlled and contested
- spellbook requirements fulfilled
- power and doom taken from opponents
- whether a battle starts, and where it is relative to my units and gates

Add only a small learned embedding of the action-class name; never rely on the name alone.
A brand-new ability such as "TT Sycophancy: give doom, lose doom" then shows up as
*-1 doom to me, +1 doom to an enemy, +X power*, and the network already knows what that
means from the other 11 factions. `Cloning.scala` and `CloneStepBench` already exist for
this. This replaces the unstable 64-slot action-type numbering.

**2. Make the win rule part of the target.**
- Train the value net on **P(win)**, where win means the game's `GameOver(winners)`, so
  "all 6 spellbooks and top doom" is built in.
- Add two auxiliary outputs that make the rule learnable:
  - P(I end with all 6 spellbooks)
  - final doom margin against the leader
- Add generic spellbook features: requirements still unmet, requirements met this turn,
  spellbooks owned, and the same for every opponent.
- Keep shaping **potential-based** (Φ = requirement progress, plus doom relative to the
  leader), so it can't change which play is best. A position with high doom and 3
  spellbooks must evaluate as losing late in the game.

**3. Keep losses, and use outcomes rather than just "wins".** Value training needs both
sides of every game. For the move prior, weight moves by outcome (wins full weight, close
losses partial, blowouts near zero), as in `tt-corpus/`.

**4. The real test is a faction the brain hasn't seen.** "Train on all 11, test on one of
the 11" proves nothing about TT. Use **leave-one-faction-out**: train without faction X,
then play X with MCTS and the brain against the hand-tuned bots. X's own tuned bot is the
bar to reach. Repeat for 3–4 different X, choosing the most unusual factions (FB, TS, DS,
OW). If this doesn't work, TT won't either.

**5. Human games are for checking, not the main data source.** Use them to:
- check that the value net predicts who wins (calibration)
- measure how often the brain's top move matches the human's
- fine-tune at a small weight

There are too few to drive training, especially for FM, XSS, CS and SW.

**6. Opponents.** Use the hand-tuned bots as the opponent model inside search (they're
fast) and as arena opponents. Mix in past brain checkpoints later, so the brain doesn't
overfit to bot habits.

---

## Part 3: Milestones (each has a pass/fail exit)

### M0: Fix the foundations (about 1 week)
- [ ] Replace `engine-copy` with the current fork engine (homebrew branch, which has every faction).
- [ ] `LearnFromUser`: build the game from the log's setup line (see `tt-corpus/tools/replay-src/Replay.scala`).
- [ ] Find and reset the engine state that leaks between games, or run one JVM per game.
- [ ] Save the action vocabulary with each checkpoint (stop-gap until M2).
- [ ] `TrainTrace`: take the run tag and iteration as arguments; also train the policy.
- [ ] **Evaluation harness:** N games per (faction, seat count, map) against the tuned bots. Report win rate under the real rule, average place, doom, spellbooks and turn count. Discard or flag games that end early. Write one results file per checkpoint; the dashboard reads only that.
- [ ] Move the corpus to compressed shards in Drive or a cloud bucket. Commit only a manifest (game id, factions, seed, outcome, complete?) to git.
- **Exit:** with all four seats played by tuned bots, the harness reproduces the per-faction win rates of the 10k baseline (within noise).

### M1: Baselines with no learning (a few days)
- [ ] MCTS with the hand-written heuristic evaluation (no net) playing TT, BB and one tuned faction against the tuned bots.
- [ ] The existing basic bots (BotTT, BotBB, …) in the same harness.
- **Exit:** a table of win rates. These are the numbers everything later has to beat. Search alone may already beat the basic bots for new factions.

### M2: Generic evaluation from the bot corpus
- [ ] Action-effect features (decision 1) and spellbook features (decision 2).
- [ ] Train the value net and move prior on all complete bot games, balanced by faction and outcome.
- [ ] Leave-one-faction-out for FB, TS, DS and OW.
- **Exit:** on a held-out faction, MCTS with the brain reaches ≥ 50% of that faction's tuned-bot win rate, and beats the M1 heuristic search.

### M3: Tcho-Tcho
- [ ] Warm-start from M2 (trained on all 11 factions).
- [ ] Self-play loop: MCTS-brain TT against the tuned bots of the other factions, then retrain, then repeat.
- [ ] Generate extra TT positions with BotTT, for coverage only, at low weight.
- [ ] Add `tt-corpus/` at small weight; check the value net's calibration on it.
- **Exit:** TT win rate ≥ 1/N (a fair share) in N-player games against the tuned bots, and above BotTT's.

### M4: Roll out
BB → DC → TB → FM → XSS, then CS and SW once their rules are finished. Each new faction is
config only: warm-start, self-play, the same exit as M3. **No per-faction code.** If a
faction needs code, the encoder is missing something generic; fix that for everyone.

### Ongoing rules for whoever runs this (human or Claude)
- A run that doesn't improve its milestone's exit number after 3 iterations stops. Write up
  why before starting another run.
- Commit code and plans to git. Never commit corpora or logs; commit manifests and results
  tables instead.
- The dashboard shows only harness numbers.

---

## Open questions for you
1. Is "TBB" the faction coded `TB` in the engine (it has a 1,285-line bot)? Is that bot already tuned?
2. Which machine runs self-play? MCTS self-play is CPU-heavy; this decides how many games per iteration are realistic.
3. Should other people's games on the server be usable for training? The tt-corpus removes player names; the plan assumes yes, anonymized.
