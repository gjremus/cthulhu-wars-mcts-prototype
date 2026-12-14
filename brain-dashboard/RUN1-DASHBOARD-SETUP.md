# Run 1 Dashboard Setup - Complete

## Overview
Automated dashboard and monitoring system for Run 1 TchoTcho Leng brain training.

**Status**: ✓ **DEPLOYED AND ACTIVE**

---

## Automatic Updates

### 1. Brain Status (Every 15 minutes)
**What**: Current training phase, progress, iteration, checkpoints
**Script**: `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/update-brain-status.py`
**Deploy**: `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/deploy-brain-status.sh`
**Server**: `/opt/cwo/brain-status.json`
**URL**: https://cwo.freeddns.org/brain-status.json
**Cron**: Every 15 minutes

**Status Fields**:
```json
{
  "phase": "Generating Traces | Initial Training | Brain Playing | Iterative Training",
  "details": "Human-readable description",
  "progress": "5497 / 10,000 (varies by phase)",
  "run_id": "Run 1",
  "iteration": 0 (or 1, 2, 3... for playing/training phases),
  "checkpoint": "Run1_iter0_20261107_120000",
  "checkpoint_time": "2026-11-07T12:00:00"
}
```

### 2. Corpus & Training Monitoring (Every 2 hours)
**What**: Comprehensive check of corpus generation, training status, checkpoints
**Script**: `/Users/gremus/claude-projects/cthulhu-wars/sim/monitor-corpus.sh`
**Log**: `/tmp/corpus-monitor.log`
**Cron**: Every 2 hours (on the hour)

**Monitors**:
- OW favorable batch progress
- Corpus balancing status
- Training process (PolicyRun)
- **Checkpoint existence and integrity**
- **Checkpoint freshness** (alerts if >12h old)
- Missing checkpoint alerts
- Dashboard canonical store

---

## Phases & Progress Tracking

### Phase 1: Generating Traces
**When**: Corpus generation in progress
**Iteration**: null
**Progress**: `OW wins / 10,000`
**Example**: `5497 / 10,000`

### Phase 2: Initial Training (iter 0)
**When**: Training on 200k bot corpus
**Iteration**: 0
**Progress**: `games trained / 200,700`
**Example**: `50,000 / 200,700`
**Checkpoint**: `Run1_iter0_YYYYMMDD_HHMMSS` saved at end

### Phase 3: Brain Playing (iter 1, 2, 3...)
**When**: Brain playing self-play or arena games
**Iteration**: 1, 2, 3...
**Progress**: `games played` or `games / 8` (arena)
**Example**: `45 games` or `6 / 8 games`

### Phase 4: Iterative Training (iter 1, 2, 3...)
**When**: Training on brain-played games
**Iteration**: 1, 2, 3...
**Progress**: `games trained / total`
**Example**: `200 / 1000`
**Checkpoint**: `Run1_iterN_YYYYMMDD_HHMMSS` saved at end

---

## Checkpoint Strategy

### Initial Training
- **Checkpoint**: `Run1_iter0_*`
- **Trigger**: After training on 200k bot games
- **Marker**: `.phase3a-complete` file created
- **Required files**: `best.policy`, `best.value`, `best.meta`

### Continuous Loop (iter 1+)
Each iteration:
1. **Brain Playing**: Load checkpoint N → play games → save traces
2. **Iterative Training**: Train on traces → save checkpoint N+1
3. Loop with N++

**Checkpoints**: `Run1_iter1_*`, `Run1_iter2_*`, etc.

### Monitoring Alerts
- ⚠ Training complete but no checkpoint → **ALERT**
- ⚠ Checkpoint missing required files → **ALERT**
- ⚠ Checkpoint >12h old with training stuck → **ALERT**
- ⚠ iter0 exists but no continuous loop running → **ALERT**

---

## Integration with Admin.html

**Instructions**: `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/ADMIN-INTEGRATION.md`

**Add to SimRunner section**:
1. HTML section with "Brain Training Status" header
2. JavaScript `loadBrainStatus()` function
3. Auto-refresh every 30 seconds
4. Display: Phase (colored), Progress, Details, Run/Iter, Checkpoint, Updated time

---

## Archive & Fresh Start

**Archived**: Pre-Run1 data (R40 and earlier)
**Location**: `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/archive/pre-run1-20261107/`
**Contents**:
- R40 export data
- Old canonical store (if existed)

**Fresh Start**: Run 1 begins with clean slate, preserving historical runs in `../runs/R*/`

---

## Cron Jobs

```bash
# Brain status updates (every 15 minutes)
*/15 * * * * cd /Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard && bash deploy-brain-status.sh >> /tmp/brain-status-cron.log 2>&1

# Corpus & training monitoring (every 2 hours)
0 */2 * * * cd /Users/gremus/claude-projects/cthulhu-wars/sim && bash monitor-corpus.sh >> /tmp/corpus-monitor.log 2>&1
```

**View logs**:
```bash
tail -f /tmp/brain-status-cron.log
tail -f /tmp/corpus-monitor.log
```

---

## Current Status (as of 2026-11-07)

**Phase**: Generating Traces
**Run**: Run 1
**Iteration**: null
**Progress**: 5,497 / 10,000 OW wins
**Checkpoint**: None yet
**Next**: Complete OW favorable test batch → proceed to initial training

---

## Manual Commands

### Update and deploy status now:
```bash
cd /Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard
bash deploy-brain-status.sh
```

### Run monitoring check now:
```bash
cd /Users/gremus/claude-projects/cthulhu-wars/sim
bash monitor-corpus.sh
```

### Check checkpoint status:
```bash
ls -lth /Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/Run1_*
```

### View current status JSON:
```bash
curl https://cwo.freeddns.org/brain-status.json
```

---

## Files Created/Updated

**New Files**:
- `update-brain-status.py` - Status detection script
- `deploy-brain-status.sh` - Deploy to server
- `brain-status.json` - Local status file
- `RUN1-CHECKPOINT-PLAN.md` - Checkpoint & iteration strategy
- `RUN1-DASHBOARD-SETUP.md` - This file
- `ADMIN-INTEGRATION.md` - Instructions for admin.html

**Updated Files**:
- `monitor-corpus.sh` - Added checkpoint monitoring
- Crontab - Two jobs: 15min status, 2hr monitoring

**Archived**:
- `archive/pre-run1-20261107/` - R40 data

---

## Success Criteria

✓ Brain status updates every 15 minutes
✓ Corpus monitoring runs every 2 hours
✓ Checkpoints tracked and monitored
✓ Alerts for missing/stale checkpoints
✓ Phase transitions detected automatically
✓ Progress tracked per phase
✓ Old data archived
✓ Fresh start for Run 1
