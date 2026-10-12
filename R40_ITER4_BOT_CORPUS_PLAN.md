# R40 Iter 4 - Bot Corpus Training Plan
**Created: 2026-10-12**

## Your Questions Answered

### Q1: Should it be 25k per faction or 25k total?

**Answer: 10k PER faction (ALL factions with bots) = 110k total games**

**Revised recommendation (per user clarification):**
- 10,000 bot games per faction: GC, BG, YS, CC, OW, WW, AN, SL, TS, FB, DS
- **Total: 110,000 bot games**
- Include ALL factions with working bots (11 total)

**Why not 25k total?**
- Too thin: only 6,250 games per faction
- Insufficient per-faction depth

**Why not 25k per faction?**
- Storage: 11.5 GB (files are 115 KB each, not 45 KB as initially estimated)
- Generation: 17 days continuous
- 10k per faction is still **25x larger than current arena corpus** (40k vs 1.6k)

**Why 10k instead of 25k per faction?**
- 25k × 11 = 275k games, 31.6 GB storage
- Generation: 47 days serial, or 12 days with 4-core parallel
- 10k provides substantial depth while keeping it manageable

### Q2: How much hard drive space?

**Answer: 12.65 GB for 110k games**

**Verified calculation:**
- Current arena-traces: 2.3 GB for ~20,000 games
- Average per game: **115 KB** (verified from actual files)
- 110,000 games × 115 KB = **12.65 GB**

**Alternate scenarios:**
- Base-4 only (40k games): 4.6 GB
- 25k per ALL 11 factions (275k total): 31.6 GB

**Disk space check:** 12.65 GB is manageable on modern systems.

---

## Pros and Cons

### PROS:

1. **69x larger training corpus**
   - Current: 1,600 arena games
   - Proposed: 110,000 bot games + 1,600 arena games
   - Addresses data scarcity (biggest RL weakness)

2. **All faction strategies included**
   - 11 factions: GC, BG, YS, CC, OW, WW, AN, SL, TS, FB, DS
   - 330 unique 4-player matchup combinations
   - Brain learns expansion faction tactics

3. **Bots encode proven strategies**
   - Gate control patterns
   - Combat tactics
   - Power/doom optimization
   - Brain hasn't discovered these through exploration alone

4. **Parallelizable generation**
   - Bots play 6x faster than MCTS (10-15 sec vs 60 sec per game)
   - 21 days with 4-core parallelization
   - Can run in background, doesn't block iter 4

4. **Winner + loser learning**
   - Train on winning positions (what to do)
   - Train on losing positions weighted lower (what to avoid)
   - Same approach as AlphaGo human game corpus

5. **AlphaGo precedent**
   - AlphaGo trained on 30M human games before self-play
   - Provided strategic foundation
   - Self-play refined beyond human level

6. **Curriculum filtering**
   - Filter to Stage 3+ only (3 SBs + 12 doom)
   - Only learn from high-quality bot games
   - ~30-40% of bot games meet threshold (12-16k games)

7. **Cheap storage**
   - 4.6 GB is trivial on modern systems
   - One-time cost, reusable across iterations

### CONS:

1. **Bot plateau risk**
   - FB bot maxes at ~14.3 doom, 0% wins
   - Brain might learn bot ceiling as target
   - **Mitigation:** Weight arena games 3-5x higher
   - **Mitigation:** Filter to Stage 3+ threshold only

2. **Overfitting to bot strategies**
   - Brain becomes bot-like instead of innovative
   - Copies bot weaknesses (gate-loss patterns)
   - **Mitigation:** Continue arena games in iter 4 (400 @ sims=1280)
   - **Mitigation:** Bot corpus is baseline, not target

3. **Generation time**
   - 7 days continuous (one CPU core per faction)
   - Blocks that CPU for a week
   - **Mitigation:** Can parallelize (4 cores = 2 days)
   - **Mitigation:** Run in background, doesn't block other work
   - **Mitigation:** Start now, use in iter 5 if iter 4 completes first

4. **Curriculum stage mismatch**
   - Bot games span Stages 1-4
   - Iter 4 targets Stage 3
   - Mixing stages dilutes curriculum signal
   - **Mitigation:** Filter to Stage 3 threshold (3 SBs + 12 doom = 1.0)
   - **Mitigation:** Apply same weighting as arena games

5. **May learn bot weaknesses**
   - FB: Gate-loss anti-patterns (writhe/strip last keeper)
   - All: Passive play, missed opportunities
   - **Mitigation:** Higher arena weight (3-5x) ensures exploration dominates
   - **Mitigation:** Success = exceed bot performance, not match it

6. **Training weight balance**
   - 86% bot / 14% arena (at 3x arena weight)
   - Bot strategies might dominate
   - **Mitigation:** Experiment with 5-10x arena weight
   - **Mitigation:** Monitor iter 4 for bot-like behavior

7. **Computational cost**
   - 40k games × 12 seconds = 133 hours = 5.5 days @ 100% CPU
   - Times 4 factions = 22 days total (or 5.5 days with 4 cores)
   - **Mitigation:** Bots are lightweight (no MCTS overhead)
   - **Mitigation:** Can parallelize across factions

---

## Training Architecture

### Current Approach (Iter 1-3): Arena Only

```scala
// PolicyRun loads arena games only
val games = loadArenaTraces("arena-traces/")
val trainingBatch = games.map { game =>
  val score = curriculumScore(game)  // doom/40 + SBs/10
  (game, weight = score)
}
trainPolicyValueHeads(trainingBatch)
```

### Proposed Approach (Iter 4): Arena + Bot Corpus

```scala
// PHASE 1: Load arena games (high weight)
val arenaGames = loadArenaTraces("arena-traces/")
val arenaWeight = 3.0  // Tunable: 3x, 5x, or 10x
val arenaBatch = arenaGames.map { game =>
  val score = curriculumScore(game)
  (game, weight = score * arenaWeight)
}

// PHASE 2: Load bot corpus (filtered + weighted)
val botGames = loadBotCorpus("bot-corpus-R40/")
val botWeight = 1.0
val stageThreshold = 1.0  // Stage 3: 3 SBs + 12 doom
val botBatch = botGames
  .filter(g => curriculumScore(g) >= stageThreshold)
  .flatMap { game =>
    val score = curriculumScore(game)
    // Learn from winner (full weight) and losers (reduced weight)
    game.winner.moves.map(m => (m, weight = score * botWeight)) ++
    game.losers.flatMap(_.moves).map(m => (m, weight = score * botWeight * 0.3))
  }

// PHASE 3: Combine and train
val combinedBatch = arenaBatch ++ botBatch
trainPolicyValueHeads(combinedBatch)
```

**Effective training ratio (at 5x arena weight):**
- Arena: 1,600 games × 5.0 = 8,000 weight-units
- Bot corpus: ~33,000 filtered games (30% of 110k meet Stage 3) × 1.0 = 33,000 weight-units
- **Ratio: 80% bot, 20% arena**

**Alternative ratios:**
- 10x arena weight: 67% bot, 33% arena
- 15x arena weight: 55% bot, 45% arena

**Recommendation:** Start with 10x arena weight given larger bot corpus.

---

## Implementation Plan

### Step 1: Check if BotBattle exists

```bash
cd /Users/gremus/cthulhu-wars-mcts-prototype/build
grep -r "object BotBattle" src/
```

If BotBattle doesn't exist, need to create it:
```scala
// src/main/scala/cws/BotBattle.scala
object BotBattle extends App {
  val faction = args(0)  // GC, BG, YS, or CC
  val numGames = args(1).toInt
  
  for (i <- 0 until numGames) {
    val game = runBotGame(faction)
    saveTrace(game, s"bot-corpus-R40/${faction}-game${i}.txt")
    if (i % 100 == 0) println(s"$faction: $i / $numGames complete")
  }
}
```

### Step 2: Generate Bot Corpus (21 days with 4-core parallel)

```bash
cd /Users/gremus/cthulhu-wars-mcts-prototype/build

# Create corpus directory
mkdir -p ../bot-corpus-R40

# BATCH 1: Base-4 factions (7 days with 4 cores)
export CW_SAVE_TRACES=1
nohup sbt "runMain cws.BotBattle GC 10000" > /tmp/bot_gc.log 2>&1 &
nohup sbt "runMain cws.BotBattle BG 10000" > /tmp/bot_bg.log 2>&1 &
nohup sbt "runMain cws.BotBattle YS 10000" > /tmp/bot_ys.log 2>&1 &
nohup sbt "runMain cws.BotBattle CC 10000" > /tmp/bot_cc.log 2>&1 &

# Wait for batch 1 to complete, then BATCH 2: Expansions 1-4 (7 days)
nohup sbt "runMain cws.BotBattle OW 10000" > /tmp/bot_ow.log 2>&1 &
nohup sbt "runMain cws.BotBattle WW 10000" > /tmp/bot_ww.log 2>&1 &
nohup sbt "runMain cws.BotBattle AN 10000" > /tmp/bot_an.log 2>&1 &
nohup sbt "runMain cws.BotBattle SL 10000" > /tmp/bot_sl.log 2>&1 &

# Wait for batch 2 to complete, then BATCH 3: Recent factions (7 days)
nohup sbt "runMain cws.BotBattle TS 10000" > /tmp/bot_ts.log 2>&1 &
nohup sbt "runMain cws.BotBattle FB 10000" > /tmp/bot_fb.log 2>&1 &
nohup sbt "runMain cws.BotBattle DS 10000" > /tmp/bot_ds.log 2>&1 &

# Monitor progress
tail -f /tmp/bot_*.log
```

**Timeline:** 
- Serial (1 core): 77 days
- Parallel (4 cores, 3 batches): 21 days
- Parallel (11 cores): 7 days

### Step 3: Filter Corpus (after generation)

```python
#!/usr/bin/env python3
# filter-bot-corpus.py

import os
import json

corpus_dir = "bot-corpus-R40"
filtered_dir = "bot-corpus-R40-filtered"
os.makedirs(filtered_dir, exist_ok=True)

threshold = 1.0  # Stage 3: 3 SBs + 12 doom
kept = 0
total = 0

for filename in os.listdir(corpus_dir):
    if not filename.endswith('.txt'):
        continue
    
    total += 1
    path = os.path.join(corpus_dir, filename)
    
    # Parse game outcome
    with open(path) as f:
        lines = f.readlines()
        # Extract doom and spellbooks from final state
        doom = extract_doom(lines)
        spellbooks = extract_spellbooks(lines)
        score = doom / 40.0 + spellbooks / 10.0
        
        if score >= threshold:
            # Copy to filtered directory
            with open(os.path.join(filtered_dir, filename), 'w') as out:
                out.writelines(lines)
            kept += 1
    
    if total % 1000 == 0:
        print(f"Processed {total}, kept {kept} ({100*kept/total:.1f}%)")

print(f"\nFinal: kept {kept} / {total} games ({100*kept/total:.1f}%)")
```

### Step 4: Modify PolicyRun.scala (add bot corpus support)

```scala
// Add command-line parameters
case class CorpusConfig(
  arenaPath: String = "arena-traces",
  botCorpusPath: Option[String] = None,
  arenaWeight: Double = 5.0,
  botWeight: Double = 1.0,
  botThreshold: Double = 1.0
)

// Modify training loop
def loadTrainingData(cfg: CorpusConfig): Seq[(Game, Double)] = {
  // Load arena games
  val arenaGames = loadTraces(cfg.arenaPath).map { game =>
    val score = curriculumScore(game)
    (game, score * cfg.arenaWeight)
  }
  
  // Load bot corpus if provided
  val botGames = cfg.botCorpusPath match {
    case Some(path) =>
      loadTraces(path)
        .filter(g => curriculumScore(g) >= cfg.botThreshold)
        .flatMap { game =>
          val score = curriculumScore(game)
          // Winner at full weight, losers at 30%
          game.winnerMoves.map(m => (m, score * cfg.botWeight)) ++
          game.loserMoves.map(m => (m, score * cfg.botWeight * 0.3))
        }
    case None => Seq.empty
  }
  
  arenaGames ++ botGames
}
```

### Step 5: Run Iter 4 with Bot Corpus

```bash
cd /Users/gremus/cthulhu-wars-mcts-prototype/build
export CW_SAVE_TRACES=1
export CW_CURRICULUM_STAGE=3
export CW_RUNTAG=R40_iter4_stage3

# Run arena + bot corpus training
nohup sbt "runMain cws.PolicyRun iterarena 0 0 256 false 0.02 1280 5 100 400 \
  --bot-corpus ../bot-corpus-R40-filtered \
  --arena-weight 10.0 \
  --bot-weight 1.0" \
  > /tmp/policyrun_R40_iter4_STAGE3_sims1280.log 2>&1 &

echo $! > /tmp/policyrun.pid
```

---

## Success Criteria

**Iter 4 SUCCEEDS if:**
1. ✓ Stage 3 attainment > iter 3 baseline (1.52 SBs @ sims=320)
2. ✓ Spellbook acquisition > iter 2 baseline (2.10 SBs)
3. ✓ Doom > iter 2 baseline (9.4 doom)
4. ✓ Brain treats bot performance as FLOOR, not CEILING
5. ✓ Brain innovates beyond bot strategies (gate retention, planning)
6. ✓ No regression in game length (maintain 7-8 APs)

**Iter 4 FAILS if:**
1. ✗ Brain copies bot weaknesses (FB gate-loss patterns)
2. ✗ No improvement over iter 3 arena-only
3. ✗ Doom plateaus at bot-level 14-15
4. ✗ Brain becomes passive/defensive like bots
5. ✗ Spellbook acquisition regresses below iter 2

**Rollback plan:**
If iter 4 shows bot-like weaknesses:
- Iter 5: Return to pure arena training (no bot corpus)
- OR: Reduce bot weight to 0.3x (make it minimal influence)
- OR: Filter more strictly (Stage 4+ only: 4 SBs + 15 doom)

---

## Timeline

### Parallel Track (Bot corpus doesn't block iter 4)

**Now → Day 2:**
- ✓ Complete iter 3 (1,600 games @ sims=640) - IN PROGRESS
- ▶ Start bot corpus generation Batch 1 (GC/BG/YS/CC, 40k games)

**Day 2 → Day 3:**
- Train on iter 3 data (epochs 1-12)
- Bot corpus Batch 1 continues

**Day 3 → Day 5:**
- Run iter 4 arena (400 games @ sims=1280)
- Bot corpus Batch 1 continues (~Day 9)

**Day 9 → Day 16:**
- Bot corpus Batch 2 (OW/WW/AN/SL)

**Day 16 → Day 23:**
- Bot corpus Batch 3 (TS/FB/DS)

**Day 5:**
- **Decision point:**
  - If bot corpus ready: Train on arena + bot corpus
  - If not ready: Train on arena only, defer to iter 5

**Day 5 → Day 6:**
- Train on iter 4 data (with or without bot corpus)

**Day 6:**
- Evaluate iter 4 performance
- Compare to iter 2/3 baselines
- Decide: Keep bot corpus for iter 5, or drop it?

---

## Recommendation Summary

**DO THIS:**
1. **Generate 10k games per ALL 11 factions** (110k total, 12.65 GB)
2. **Run in 3 batches** with 4-core parallelization (21 days total)
3. **Filter to Stage 3+ threshold** (3 SBs + 12 doom, expect ~33k games)
4. **Weight arena 10x higher** than bot corpus (33% arena / 67% bot by weight)
5. **Run iter 4 as planned** (400 games @ sims=1280) while bot corpus generates
6. **Train on combined corpus** when ready (likely iter 5 or later)

**WHY:**
- 69x larger training corpus addresses data scarcity
- All 11 faction strategies included (330 matchup combinations)
- Bots provide strategic foundation (like AlphaGo's human games)
- Arena games drive innovation beyond bot level
- Manageable storage (12.65 GB) and generation time (21 days)
- No risk: If it fails, return to arena-only

**METRICS TO WATCH:**
- Spellbook acquisition (target: > 2.10)
- Doom (target: > 9.4, path to 15+)
- Bot-like weaknesses (gate-loss, passivity)
- Innovation beyond bot strategies

**DECISION GATE:**
If iter 4 with bot corpus succeeds → continue hybrid approach
If iter 4 with bot corpus fails → return to arena-only
