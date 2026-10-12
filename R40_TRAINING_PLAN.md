# R40 Training Plan - MCTS Sims Experiment

## Status: 2026-10-12

### Iter 3 - IN PROGRESS (RESUMED)
**Configuration:**
- MCTS sims: **640** (restored from 320)
- Games: 1,600 total
  - 1,701 games collected @ sims=320 (before restore)
  - ~300 games remaining @ sims=640
- Curriculum: Stage 2 (2 SBs + 8 doom = 1.0)
- Resume point: GC #428, BG #428, YS #427, CC #426
- **Status: RUNNING, correctly resumed from existing traces**

**Performance at sims=320 (partial data):**
- Spellbooks: 1.52 (-27.5% vs iter 2)
- Score: 0.147 (-19.9% vs iter 2)
- Doom: 8.73 (-6.9% vs iter 2)
- **Root cause: Insufficient search depth for multi-step spellbook planning**

---

### Iter 4 - PLANNED (LOCKED IN)
**Configuration:**
```bash
cd /Users/gremus/cthulhu-wars-mcts-prototype/build
export CW_SAVE_TRACES=1
export CW_CURRICULUM_STAGE=3
export CW_RUNTAG=R40_iter4_stage3

nohup sbt "runMain cws.PolicyRun iterarena 0 0 256 false 0.02 1280 5 100 400" \
  > /tmp/policyrun_R40_iter4_STAGE3_sims1280.log 2>&1 &
echo $! > /tmp/policyrun.pid
```

**Parameters:**
- MCTS sims: **1280** (2x iter 3)
- Games: **400** (reduced for fast experimentation)
- Curriculum: **Stage 3** (3 SBs + 12 doom = 1.0)

**Hypothesis:**
Doubling search depth to 1280 sims will improve spellbook acquisition by enabling deeper multi-step planning. If successful, spellbook attainment should exceed iter 2 baseline (2.10 avg, 32% achieving 3+).

**DO NOT MODIFY without explicit approval - this is a controlled experiment.**

---

## MCTS Sims Progression

| Iteration | Sims | Games | Spellbooks | Notes |
|-----------|------|-------|------------|-------|
| Iter 1    | 640? | 2,359 | 2.15       | Baseline (sims unconfirmed) |
| Iter 2    | 640? | 2,527 | 2.10       | Strong performance |
| Iter 3    | 320  | 1,701 | 1.52       | **DECLINE** - insufficient search |
| Iter 3    | 640  | ~300  | TBD        | Restored - completing now |
| Iter 4    | 1280 | 400   | TBD        | **EXPERIMENT** - test deeper search |

## Key Findings

1. **Search depth matters for strategic planning:**
   - 320 sims: Brain stuck at 1 SB (42% of games)
   - 640 sims: Target performance ~2.1 SBs
   - 1280 sims: Hypothesis - will exceed baseline

2. **Resume logic works correctly:**
   - PolicyRun checks existing trace files per faction
   - Continues from last game number
   - No risk of starting over if traces present

3. **Game length unchanged across sims:**
   - 320 sims: 7.2 APs
   - 640 sims: 7.3 APs
   - Games not ending early - brain just playing worse
