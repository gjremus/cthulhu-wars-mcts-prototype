# Transfer Learning Plan: Bot Corpus → New Faction
**Created: 2026-10-12**
**Target: TT (Tcho-Tcho) as first new faction**

## Goal

Train brain to play factions with **NO hand-coded bot** (TT/BB/FBE/DC) by transferring knowledge from 110k bot games across 11 factions.

## Success Criteria

### Phase 1: Bot-Level Performance (Iter 4-8)
**Target: 2.0 spellbooks + 14 doom**
- Matches current bot performance
- Proves brain can transfer basic strategy
- Baseline milestone

### Phase 2: Mediocre AI (Iter 9-15+)
**Target: 4-5 spellbooks + 15-20 doom**
- **REQUIRED for this to be worthwhile**
- Exceeds current bot performance
- Requires innovation beyond bot patterns
- True test of generalization

## Training Corpus

### Bot Corpus: 110k games
- 10,000 games per faction: GC, BG, YS, CC, OW, WW, AN, SL, TS, FB, DS
- Storage: 12.65 GB
- Generation: 2-3 weeks (pending speed test)
- Filter to Stage 3+: ~33k games (3 SBs + 12 doom)
- **Training weight: 1x**

### User Wins: 7 games (FOUND)
**TT-Leng (2 games):**
- Game 480: 3p win (1470 actions, 6 SBs vs YS=5, SL=4)
- Game 791: 4p win (1846 actions, 6 SBs in 4-way tie)

**TT-Tsang (3 games):**
- Game 486: 1221 actions, 6 SBs
- Game 489: 1841 actions, 6 SBs
- Game 707: 1194 actions, 6 SBs

**TT-Sarkomand (2 games):**
- Game 483: 1183 actions, 6 SBs
- Game 512: 2021 actions, 6 SBs

- High-quality human gameplay
- Tier 1 training data
- **Training weight: 100x**
- **Status:** Exported to bot-corpus-R41/user-wins/

### Arena Games: 1,600 games (from iter 3)
- Brain vs bots (base-4 factions)
- Self-play exploration
- **Training weight: 10x**

### Effective Training Ratio
- Bot corpus: ~33k games × 1x = 33,000 weight-units (97.1%)
- Arena games: 1,600 × 10x = 16,000 weight-units (2.8%)
- User wins: 7 × 100x = 700 weight-units (0.1%)

**Total: ~50k weight-units**

**NOTE:** Found 7 TT wins across all 3 tribes (Leng=2, Tsang=3, Sarkomand=2).
All 7 games included for training - tribes share 3 spellbooks so strategy overlap is high.

## Why This Might Work

### PROS (8):
1. **Tests true generalization** - not just imitation
2. **Scales to all expansions** - no hand-coded bots needed
3. **Bot corpus provides foundation** - 110k games encode strategy
4. **Faster than hand-tuning** - if it works
5. **Forces innovation** - can't just copy bot patterns for 4-5 SBs
6. **User wins are Tier 1** - high-quality supervision
7. **Proves brain END GOAL** - BB/TT/FBE/DC from memory
8. **Natural curriculum** - Stage 3-4 targets achievable

### CONS (7):
1. **Target exceeds bot performance** - 4-5 SBs vs bot 2.1 SBs
2. **Timeline extends dramatically** - 15-20 iterations possible
3. **High failure risk** - brain might not transfer at all
4. **Extreme data imbalance** - 110k vs 12 for new faction
5. **Faction-specific mechanics gap** - TT abilities not in bot corpus
6. **Training instability** - no bot baseline for validation
7. **Feature coverage uncertain** - may need new features

## Why TT First

**TT (Tcho-Tcho) advantages:**
- ✓ Normal ritual (like all bot factions)
- ✓ No unique mechanics like BB's Bastet Power
- ✓ Memory confirms: TT has NO hecatomb (that's TS)
- ✓ Easiest transfer - brain can use bot-learned ritual strategies
- ✓ User has 12 wins available

**BB (Black Brotherhood) comparison:**
- ✗ Alternative ritual (Bastet Power)
- ✗ Positional scoring may not be in features
- ✗ Harder transfer
- ✓ But if BB works, proves robustness

**Start with TT. If TT succeeds, BB/FBE/DC follow.**

## Implementation Timeline

### Phase 0: Bot Corpus Generation (NOW - Week 3)
**Status: Test run in progress (1000 games)**
- Measure actual bot game speed
- Track win rates by faction
- Calculate balanced distribution for 10k wins/faction
- Generate full 110k corpus
- Filter to Stage 3+ (~33k games)

### Phase 1: Bot-Level Performance (Week 4 - Week 10)

**Iter 4: Initial Transfer Test**
- Load combined corpus (bot + arena + user wins)
- Brain plays TT vs bots (400 games @ sims=1280)
- Target: 0.5-1.0 SBs, 5-8 doom (exploration)
- Metric: Does brain complete games without crashing?

**Iter 5-6: Stabilization**
- Train on iter 4 TT games
- Brain plays TT vs bots (400 games each)
- Target: 1.0-1.5 SBs, 8-12 doom
- Metric: Game length stable? Doom improving?

**Iter 7-8: Bot-Level Achievement**
- Train on cumulative TT corpus (1,600 games)
- Brain plays TT vs bots (400 games each)
- **Target: 2.0 SBs + 14 doom** (bot-level)
- **Milestone: Phase 1 complete**

### Phase 2: Push to Mediocre (Week 11 - Week 25+)

**Iter 9-12: Beyond Bot Performance**
- Curriculum advances to Stage 4 (4 SBs + 15 doom)
- MCTS sims increase to 1920-2560
- Target: 2.5-3.5 SBs, 14-17 doom
- Metric: Spellbook acquisition improving?

**Iter 13-15: Approach Mediocre**
- Curriculum Stage 5 (5 SBs + 18 doom)
- MCTS sims 2560-3200
- Target: 3.5-4.5 SBs, 16-19 doom
- Metric: Win rate vs bots increasing?

**Iter 16+: Mediocre Achievement**
- **Target: 4-5 SBs + 15-20 doom** (mediocre)
- **Milestone: Exercise is worthwhile**
- Brain becomes usable AI for TT
- Repeat process for BB/FBE/DC

## Key Decisions

### Training Weight Tuning
- **Current plan: 100x user, 10x arena, 1x bot**
- If brain copies bot patterns (plateaus at 2 SBs):
  - Increase user weight to 200x or 500x
  - Increase arena weight to 20x
  - Decrease bot weight to 0.5x or 0.3x
- If brain is unstable/random:
  - Increase bot weight to 2x or 3x
  - Provides more foundation

### MCTS Sims Progression
- Iter 4: 1280 sims (test baseline)
- Iter 5-8: 1280 sims (bot-level phase)
- Iter 9-12: 1920 sims (+50%)
- Iter 13-15: 2560 sims (+100% from baseline)
- Iter 16+: 3200 sims (if needed)

Hypothesis: Deeper search enables multi-step planning for spellbook acquisition.

### Curriculum Advancement
- Stage 3 (iter 4-8): 3 SBs + 12 doom = 1.0
- Stage 4 (iter 9-12): 4 SBs + 15 doom = 1.0
- Stage 5 (iter 13+): 5 SBs + 18 doom = 1.0

Don't advance until 70% of games hit threshold.

### Feature Engineering
Before iter 4, audit Features.scala for:
- Faction-agnostic coverage (gates, cultists, power, doom)
- Missing TT-specific state (unit types, abilities)
- Add features if major gaps found

### Validation Strategy
**Quantitative (dashboard):**
- Track 10 intermediate metrics
- Spellbooks, doom, APs, placement
- Compare to Stage targets

**Qualitative (user testing):**
- User plays vs TT brain every 2-3 iters
- Assess: sensible moves? strategic play? challenge level?
- Report: "better than before" or "still random"

## Fallback Plans

### If Brain Plateaus at Bot-Level (2 SBs)
1. **More user games**: Collect 50-100 TT wins instead of 12
2. **Higher user weight**: 500x or 1000x
3. **Reduce bot corpus influence**: 0.3x bot weight
4. **Feature engineering**: Add faction-specific features

### If Brain Can't Transfer at All
1. **Hybrid approach**: Hand-code minimal TT bot (50% capability)
2. **Brain learns on top**: Combines bot baseline + exploration
3. **Accept longer timeline**: 25-30 iterations

### If Transfer Fundamentally Doesn't Work
1. **Admit defeat**: Faction-specific bots required
2. **Bot corpus still valuable**: Use for base-4 factions
3. **Pivot to bot tuning**: Traditional hand-coded approach

## Success Metrics by Iteration

| Iter | Phase | Target SBs | Target Doom | Notes |
|------|-------|------------|-------------|-------|
| 4    | Transfer test | 0.5-1.0 | 5-8 | Does it work at all? |
| 5-6  | Stabilization | 1.0-1.5 | 8-12 | Learning basic strategy |
| 7-8  | Bot-level | 2.0 | 14 | **Phase 1 complete** |
| 9-12 | Beyond bots | 2.5-3.5 | 14-17 | Innovation begins |
| 13-15 | Approach mediocre | 3.5-4.5 | 16-19 | Strategic depth |
| 16+ | Mediocre | 4-5 | 15-20 | **Exercise worthwhile** |

## Next Steps

1. **Complete bot corpus test** (1-3 hours)
   - Measure actual game speed
   - Calculate win rate balance
   - Verify traces saved for training

2. **Generate full bot corpus** (2-3 weeks)
   - 110k games, balanced for 10k wins/faction
   - Filter to Stage 3+ (~33k games)
   - Store in bot-corpus-R40/

3. **Collect user TT wins** (~12 games)
   - High-quality wins only
   - Convert to training format
   - Weight 100x in training

4. **Audit Features.scala**
   - Verify faction-agnostic coverage
   - Check for TT-specific gaps
   - Add features if needed

5. **Modify PolicyRun.scala**
   - Add bot corpus loading
   - Add weight parameters (arena, bot, user)
   - Test combined training

6. **Run Iter 4** (after iter 3 completes)
   - Brain plays TT vs bots
   - 400 games @ sims=1280
   - Evaluate transfer success

## Critical Requirements

✓ **Bot corpus test saves traces** (CW_SAVE_TRACES=1 in script)
✓ **All games saved for training** (--save-all flag)
✓ **Balanced for 10k wins/faction** (no wasted games)
✓ **Phase 1 = bot-level** (2 SBs, 14 doom)
✓ **Phase 2 = mediocre** (4-5 SBs, 15-20 doom) - **REQUIRED FOR WORTHWHILE**

## Open Questions

1. Will 12 user wins be enough? Or need 50-100?
2. Can features capture TT-specific state without hand-coding?
3. How many iterations to reach mediocre (4-5 SBs)?
4. Does transfer learning work at all, or is this fundamentally flawed?

**This is HIGH RISK, HIGH REWARD. But if it works, it scales to all future expansions without hand-coded bots.**
