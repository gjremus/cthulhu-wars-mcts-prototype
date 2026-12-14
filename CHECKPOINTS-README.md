# Brain Training Checkpoints

## Overview

This directory contains saved policy and value network weights from brain training runs. Each checkpoint represents a snapshot of the brain at a specific training iteration.

## Checkpoint Structure

Each checkpoint directory contains:
- `checkpoint.meta` - Metadata (run name, iteration, timestamp, metrics)
- `checkpoint.policy` - Policy network weights (action selection)
- `checkpoint.value` - Value network weights (position evaluation)

## Special Checkpoints

### Current Working Checkpoints
- **best.{meta,policy,value}** - Best performing checkpoint (highest win rate)
- **current.{meta,policy,value}** - Most recent checkpoint from active training
- **standard_baseline.{meta,policy,value}** - Baseline checkpoint for comparisons

### Training Run Checkpoints

#### Run 28 (R28_iter*)
Early training run with 71+ iterations. Focus on baseline behavior learning.

#### Run 30 (R30_iter*)
Continued training with refined reward shaping. 17 iterations preserved.

#### Run 31-32 (R31_iter*, R32_iter*)
Short experimental runs testing reward adjustments.

#### Run 34 (R34_iter*)
7 iterations - documented as catastrophic failure (see memory: project_r34_catastrophic_bootstrap_error.md)
- Cold start policy gradient delivered brain self-play instead of bot bootstrap
- Learned nothing (flat gradient) due to binary win/loss + all stalemates

#### Run 36 Direct (R36_direct_iter*)
29 iterations with direct policy optimization approach.

#### Run 37 (R37_iter*)
30 iterations with continued refinement.

#### Run 38 (R38_iter*)
3 iterations (early termination).

#### Run 39 (R39_iter*)
14 iterations including:
- **R39_iter13** - Latest working checkpoint before plateau
- **R39_iter14_BAD_DELETE** - Known bad checkpoint (should be deleted)

#### Run 40 (R40_iter*)
Current curriculum-based run:
- **R40_iter1** - Initial curriculum checkpoint
- **R40_iter2_DEGRADED** - Performance degradation detected
- Target: 12-stage curriculum progression (≥70% threshold advancement)

## Checkpoint Naming Convention

Format: `R{run}_{type}{iter}_{timestamp}`

- **R{run}**: Run number (e.g., R28, R39, R40)
- **{type}**: Usually blank for regular iterations, or descriptor (e.g., "direct")
- **{iter}**: Iteration number within run
- **{timestamp}**: YYYYMMDD_HHMMSS format

Examples:
- `R28_iter53_20260826_214559` - Run 28, iteration 53
- `R36_direct_iter10_20260906_205736` - Run 36 direct, iteration 10
- `R40_iter1_20260928_211655` - Run 40, iteration 1

## Backup Directories

- **bootstrap_backups/** - Backups from initial bot-bootstrap phase
- **prereward_backup_20260802_121220/** - Pre-reward-shaping checkpoint
- **champion_R16it36_backup/** - Backup of champion checkpoint from Run 16
- **save_2026-08-26/** - Manual save from August 26

## Loading Checkpoints

### In PolicyRun (Training)
```scala
// Load specific checkpoint for continued training
sbt "runMain cws.PolicyRun loadcheckpoint /path/to/checkpoint/dir"

// Load best checkpoint
sbt "runMain cws.PolicyRun loadcheckpoint checkpoints/best"
```

### In Brain Play
```scala
// Use checkpoint for brain-driven games
sbt "runMain cws.PolicyRun braingames <num_games> <checkpoint_path>"
```

### In Online Game
Brain player loads from configured checkpoint path in game settings.

## Checkpoint Management

### Creating New Checkpoint
Checkpoints are automatically saved after each training epoch.  
See: project_checkpoint_epoch_saving.md in memory.

### Promoting to Best
When a checkpoint outperforms current best:
```bash
cd /Users/gremus/cthulhu-wars-mcts-prototype/checkpoints

# Backup current best
cp best.meta best.meta.backup_iter{N}
cp best.policy best.policy.backup_iter{N}
cp best.value best.value.backup_iter{N}

# Promote new best
cp {checkpoint_dir}/checkpoint.meta best.meta
cp {checkpoint_dir}/checkpoint.policy best.policy
cp {checkpoint_dir}/checkpoint.value best.value
```

### Cleaning Old Checkpoints
Keep:
- All checkpoints from last 3 runs
- Best performing checkpoints from each run
- Baseline checkpoints
- Special/named checkpoints

Delete:
- Intermediate checkpoints from runs >3 iterations old
- Known bad checkpoints (e.g., R39_iter14_BAD_DELETE)

## Run 1 - Corpus Generation (IN PROGRESS)

### Status
Currently generating 110k bot game corpus (10k wins per faction).

### Planned Checkpoints
- **Run1_iter0** - Initial training on bot corpus (not yet created)
- **Run1_iter1+** - Iterative training on brain-generated traces

### Location
All Run1 checkpoints will be saved in this directory following the naming convention.

---

## For New Machine Setup

1. Clone this repository
2. All checkpoints are in `checkpoints/` directory
3. Load desired checkpoint with PolicyRun commands above
4. For corpus generation, see: `/Users/gremus/claude-projects/cthulhu-wars/sim/RUN1-CORPUS-GENERATION-COMPLETE.md`

## Related Documentation
- Sim corpus generation: `cthulhu-wars/sim/RUN1-CORPUS-GENERATION-COMPLETE.md`
- Memory: `~/.claude/projects/-Users-gremus/memory/`
  - `project_selfplay_checkpoint_persistence.md`
  - `project_checkpoint_epoch_saving.md`
  - `project_r34_catastrophic_bootstrap_error.md`
  - `project_r40_curriculum_progression.md`
