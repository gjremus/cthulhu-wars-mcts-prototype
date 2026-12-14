# Run 1 - Checkpoint & Iteration Plan

## Overview
Run 1 trains TchoTcho Leng brain through initial bot corpus training followed by continuous self-play iteration.

## Checkpoint Strategy

### Run1_iter0 - Initial Training
**Phase**: Initial Training (training on bot games)

**Input**: 200,000 bot game traces (1x weight) + 7 user TT wins (100x weight) = 200,700 effective examples

**Process**:
1. Start from R39 iter 11 checkpoint (best prior checkpoint)
2. Train for 25 epochs on bot corpus
3. Save checkpoint: `Run1_iter0_YYYYMMDD_HHMMSS`

**Location**: `/Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/Run1_iter0_*/`

**Files**:
- `best.policy` - Policy network weights
- `best.value` - Value network weights
- `best.meta` - Metadata (epoch, loss, timestamp)

**Completion marker**: `/Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/.phase3a-complete`

---

### Run1_iter1, iter2, iter3... - Iterative Training
**Phase**: Continuous loop of Brain Playing → Iterative Training

Each iteration follows this cycle:

#### 1. Brain Playing
- Load previous checkpoint (iter0 for first cycle, then iter1, iter2, etc.)
- Play N games (self-play and/or arena)
- Games saved to selfplay-traces/
- Phase: "Brain Playing"
- Duration: ~2-4 hours depending on game complexity

#### 2. Iterative Training
- Train on games from step 1
- Save checkpoint: `Run1_iterN_YYYYMMDD_HHMMSS`
- Phase: "Iterative Training"
- Duration: ~1-2 hours

#### 3. Loop
- N++
- Goto step 1 with new checkpoint

---

## Checkpoint Naming Convention

Format: `Run1_iter{N}_{YYYYMMDD}_{HHMMSS}`

Examples:
- `Run1_iter0_20261107_120000` - Initial training complete
- `Run1_iter1_20261107_140000` - After 1st self-play cycle
- `Run1_iter2_20261107_180000` - After 2nd self-play cycle

---

## Monitoring Requirements

### Cron Job Must Check:
1. **Checkpoint existence** after each phase
   - After Initial Training: `Run1_iter0_*` must exist
   - After each iteration: `Run1_iterN_*` must exist

2. **Checkpoint freshness**
   - Checkpoint timestamp should be recent (< 6 hours old) when phase completes
   - If training complete but no checkpoint: ALERT

3. **Iteration progression**
   - Latest checkpoint number should increment over time
   - If stuck on same iter for >12 hours: ALERT

4. **File integrity**
   - Each checkpoint must have: best.policy, best.value, best.meta
   - Missing files: ALERT

---

## Training Script Requirements

### Initial Training (Phase 3a)
Script: `/Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/start-phase3a.sh`

Must:
- Save checkpoint as `Run1_iter0_*` after training
- Write completion marker `.phase3a-complete`
- Log checkpoint path

### Iterative Training
Script: TBD (create continuous-training.sh)

Must:
- Load latest checkpoint
- Play games → save traces
- Train on traces → save new checkpoint as `Run1_iterN_*`
- Loop forever with monitoring

---

## Failure Recovery

### If checkpoint save fails:
1. Training completed but no checkpoint written
2. Check disk space
3. Check permissions on checkpoints/
4. Re-run training from last successful checkpoint

### If training crashes mid-iteration:
1. Latest checkpoint is last successful iteration
2. Resume from that checkpoint
3. Discard incomplete traces

### If iteration gets stuck:
1. Check PolicyRun process status
2. Check logs for errors
3. Manual intervention required

---

## Current Status

**Phase**: Generating Traces
**Target**: Get OW to 10,000 wins or proceed with 5,497
**Next**: Run Initial Training (iter 0)
**Checkpoint**: Will be created after initial training completes
