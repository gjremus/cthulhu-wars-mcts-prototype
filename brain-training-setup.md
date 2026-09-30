# Brain Training Setup — Iteration 14 Corpus Training

**Setup Date:** September 22, 2026  
**Status:** STAGED (code ready, BLOCKER prevents execution)

---

## Scripts Created

### Trace Filtering Script
- **File:** `/Users/gremus/cthulhu-wars-mcts-prototype/brain-training-scripts/filter_traces_75pct.py`
- **Purpose:** Filters R39 iterations 11–13 arena trace files by 75% performance threshold per faction
- **Process:**
  1. Scans arena-traces/ for files matching `arena-R39-iter1[123]-*.txt` (>50KB)
  2. Extracts iteration number and faction code from filename
  3. Reads last 50 lines to extract `FINAL_SCORE` metric
  4. Groups games by faction (GC, BG, YS, CC)
  5. Per faction: keeps games scoring ≥75% of best score
  6. Outputs filtered corpus list to `/tmp/training_corpus_iter14_75pct_correct/corpus_files.txt`

**Example Output:**
```
GC: 4/N games kept (best=X, threshold=Y)
BG: 8/N games kept
YS: 3/N games kept
CC: 2/N games kept
Total: 17/5175 games (0.3%)
```

### Cumulative Corpus Builder
- **File:** `/Users/gremus/cthulhu-wars-mcts-prototype/build-cumulative-corpus.py`
- **Purpose:** (Deferred) builds cumulative best-games corpus across ALL iterations with re-filtering
- **Process:**
  1. Aggregates traces from arena-traces/ across all R39 iterations
  2. Applies 75% threshold per faction globally (not per-iteration)
  3. Backs up filtered traces to `checkpoint_backups/cumulative_corpus/`
  4. Outputs corpus list to `/tmp/cumulative_filtered_games.txt`
- **Status:** Not yet used; corpus is 75% iter 11–13 only

### Training Command Executor
- **File:** `/Users/gremus/cthulhu-wars-mcts-prototype/train-from-cumulative-corpus.py`
- **Purpose:** (Deferred) would invoke sbt trace training; currently documents the workflow
- **Status:** Exits with "not yet implemented" — suggests Options A (Scala trace replay) or B (start iter 13 fresh)

---

## Trace Files

### Source Directory
- **Location:** `/Users/gremus/cthulhu-wars-mcts-prototype/arena-traces/`
- **Total Files:** 5,175 files from R39 iterations 11–13 (all >50KB, arena format)
- **File Naming:** `arena-R39-iter{11-13}-{faction}-game{N}-d{doom}.txt`

### Trace Format
Each trace file contains:
1. **Action sequence** (lines 1–N): serialized game moves
   - Examples: `StartAction`, `MoveAction(GC, ...)`, `PlayDirectionAction(...)`, etc.
   - Format: Scala `toString()` serialization from Game engine
2. **HTML recap** (lines N+1 onward): optional replay display markup
3. **Metadata footer:**
   - `FINAL_SCORE=X.XXXXXX` (0–1 ranking, higher=better)
   - `BREAKDOWN=...` (component scores)
   - `ALL_DOOM=Faction=N...` (final doom per faction)

### Filtered Corpus (Iteration 14 Training Set)
- **Backed-up List:** `/Users/gremus/cthulhu-wars-mcts-prototype/brain-training-corpus/iter14_75pct_17games.txt`
- **Total Games:** 17 (0.3% of 5,175 source files)
- **Composition:**
  - **GC (Great Cthulhu):** 4 games
  - **BG (Black Goat):** 8 games
  - **YS (Yellow Sign):** 3 games
  - **CC (Crawling Chaos):** 2 games
- **Selection Criteria:** Each faction's top performers (≥75% of best score in iters 11–13)

---

## Checkpoints

### Pre-Training Backup
- **Location:** `/Users/gremus/cthulhu-wars-mcts-prototype/checkpoint_backups/iter11_pre_corpus_training_20260922_0917/`
- **Timestamp:** 2026-09-22 09:17 UTC
- **Contents:**
  - `best.policy` (4.77 MB) — pre-training policy head
  - `best.value` (3.98 MB) — pre-training value head
  - `best.meta` — metadata tag
- **Base:** Iteration 11 checkpoint before any corpus training attempt

### Live Checkpoint Directory
- **Location:** `/Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/R39_iter11_20260916_155201/`
- **Role:** Source checkpoint for trace training (loaded via TrainTrace.run)
- **Architecture:** Policy + Value nets, feature dim 512, hidden 256

### Historical Backups (Reference)
```
checkpoint_backups/
├── iter11_pre_corpus_training_20260922_0917/    [current blocker recovery point]
├── R39_iter13_20260921_002124/                   [iter 13 archived]
├── R39_iter11_20260916_155201/                   [iter 11 archived]
├── R39_iter10_20260911_030316/
├── R39_iter9_20260910_193026/
└── cumulative_corpus/                            [39 backed-up trace files]
```

---

## Code Changes

### New Scala Training Code

#### 1. LearnFromUser.scala
- **Location:** `/Users/gremus/cthulhu-wars-mcts-prototype/mcts-src/LearnFromUser.scala`
- **Purpose:** Convert saved trace action logs to labeled training Examples (supervised learning)
- **Function Signature:**
  ```scala
  def examplesFrom(recorded: Seq[String]): (List[Example], $[Faction])
  ```
- **Algorithm:**
  1. Create new game via `SelfPlay.newGame()`
  2. Seed with `StartAction` (matching Engine.start)
  3. For each line in recorded action log:
     - Parse action via `serializer.parseAction(line)`
     - If current state is a decision (Ask with >1 legal action):
       - Record features, potential, trajectory
       - Emit Example with faction/label
     - Replay the parsed action
  4. Extract winner from terminal `GameOver(winners)` state
  5. Return (labeled examples, faction winners)
- **Key Details:**
  - **Status:** STAGED in `/Users/gremus/cthulhu-wars-mcts-prototype/brain-trainstaging/LearnFromUser.scala` (not in live compile path)
  - **Verified Symbols:** All Game, Serialize, Outcome, Trajectory references cross-checked against live engine
  - **Escape Handling:** Converts `&gt;` back to `>` for HTML-escaped traces

#### 2. TrainTrace.scala
- **Location:** `/Users/gremus/cthulhu-wars-mcts-prototype/mcts-src/TrainTrace.scala`
- **Purpose:** Load checkpoint, convert corpus traces to Examples, train value net for N epochs
- **Function Signature:**
  ```scala
  def run(traceDir: String, ckptDir: String, epochs: Int, hidden: Int, lr: Double): Unit
  ```
- **Algorithm:**
  1. Load policy + value nets from checkpoint
  2. Read trace files (either from `corpus_files.txt` list or directory)
  3. For each trace file:
     - Read all lines
     - Filter out HTML/metadata (lines starting with `<`, `FINAL_SCORE`, `BREAKDOWN`, etc.)
     - Keep only action lines (contain `"Action"` or end with `)`)
     - Call `LearnFromUser.examplesFrom()` to convert to Examples
  4. Accumulate all examples across all traces
  5. Train value net for `epochs` iterations:
     - Compute initial loss
     - For each epoch: iterate through all examples, call `value.train(features, label, lr)`
     - Report loss per epoch
  6. Save trained nets as iter 14 checkpoint to `checkpoints/`
- **Default Args:**
  - `traceDir` = `/tmp/training_corpus_iter14_75pct` (or `corpus_files.txt` within)
  - `ckptDir` = `/Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/R39_iter11_20260916_155201`
  - `epochs` = 12
  - `hidden` = 256
  - `lr` = 0.0001 (learning rate)

#### 3. PolicyRun.scala — TrainTrace Mode
- **Location:** `/Users/gremus/cthulhu-wars-mcts-prototype/mcts-src/PolicyRun.scala` (lines 103–117)
- **Purpose:** Entry point for trace training via sbt
- **Mode:** `"traintrace"`
- **Invocation:**
  ```scala
  def main(args: Array[String]): Unit = {
    if (mode == "traintrace") {
      TrainTrace.run(traceDir, ckptDir, trainEpochs, hiddenArg, lrArg)
      return
    }
    // ... rest of PolicyRun modes
  }
  ```
- **Argument Parsing:**
  - `args(0)` = trace directory (default: `/tmp/training_corpus_iter14_75pct`)
  - `args(1)` = checkpoint directory
  - `args(2)` = epochs (default: 12)
  - `args(3)` = hidden size (default: 256)
  - `args(4)` = learning rate (default: 0.0001)

---

## Training Command

### Scala SBT Build & Run

**Prerequisites:**
- Scala 2.13, sbt installed
- Working directory: `/Users/gremus/cthulhu-wars-mcts-prototype/`

**Command (all iterations):**
```bash
cd /Users/gremus/cthulhu-wars-mcts-prototype
sbt "runMain cws.PolicyRun traintrace /tmp/training_corpus_iter14_75pct /Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/R39_iter11_20260916_155201 12 256 0.0001"
```

**Breakdown:**
- `sbt "runMain cws.PolicyRun"` — invoke Scala main class
- `traintrace` — select trace training mode (not behavior-cloning or arena)
- `/tmp/training_corpus_iter14_75pct` — corpus directory (reads `corpus_files.txt` if present)
- `/Users/gremus/.../R39_iter11_...` — source checkpoint to load
- `12` — epochs to train value net
- `256` — hidden layer size
- `0.0001` — learning rate

**Expected Output (if successful):**
```
========== TRAIN ON TRACE CORPUS ==========
trace dir: /tmp/training_corpus_iter14_75pct
checkpoint: /Users/gremus/.../R39_iter11_20260916_155201
epochs: 12, hidden: 256, lr: 0.0001

Found 17 trace files

loaded 17 games (N examples, M with winners)

Training value net for 12 epochs on N examples...
  initial loss: X.XXXXXX
  epoch  1 | loss: X.XXXXXX
  ...
  epoch 12 | loss: X.XXXXXX

Final loss: X.XXXXXX (delta: X.XXXXXX)

Saving trained checkpoint as R39_iter14...
Saved to /Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/best.*
Archived to /Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/R39_iter14_YYYYMMDD_HHmm/
```

---

## Current Status (Updated 2026-09-25)

### What Happened to Iter 14
**FAILURE:** Iter 14 training was aborted at game 110/400 due to under-training.
- **Intended corpus:** Top 100 games per faction (400 total)
- **Actual corpus used:** Only 17 games (75% threshold per faction was too aggressive)
- **Result:** Severely under-trained checkpoint entered arena, experienced 97% kill rate
- **Decision:** Aborted iter 14; reverted to iter 11 as stable reference

### Degradation Pattern (Iters 11-14)
| Iteration | Completion | Status |
|-----------|------------|--------|
| 11 | 100% | ✓ Stable |
| 12 | 85% | Degrading |
| 13 | 3% | Critical |
| 14 | 9% (stopped) | Failed |

**Root causes identified:**
1. Wrong early termination thresholds (0.28/0.10/0.16/0.14 instead of 0.50→0.15)
2. No score-weighting in training (all examples same gradient strength)
3. Corpus construction too aggressive on filtering

### What's Working
- ✓ **Iter 11 checkpoint:** Stable baseline, now used as reference post-recovery
- ✓ **AdaptiveRollout.scala:** Undo-on-bad-outcome system implemented (threshold 0.10, max 2 retries)
- ✓ **Dashboard fixes:** Result column, filtering by Won/Lost/Killed
- ✓ **Canonical store rebuild:** Now syncs with actual trace files
- ✓ **Checkpoint cloning:** Via Cloning.copy() for state restoration

### Lessons Learned

#### Problem 1: Unparseable Trace Content → CommentAction(Parse error)

**Issue:** Trace files mix action lines with HTML markup and metadata. When TrainTrace loads traces:
- It attempts to filter out HTML (lines starting with `<`)
- But HTML spans multiple lines (`<div>...</div>`)
- Partial lines or lingering markup slip through
- LearnFromUser.examplesFrom() calls `serializer.parseAction(line)` on non-action strings
- Serializer chokes: `CommentAction(Parse error: ...)`
- Training fails with unparseable examples

**Example Problematic Line:**
```
<div class='p'><span class='gc inline-block'>Great Cthulhu</span> got <span class='doom'>1 Doom</span></div>
```

**Current Filter (Insufficient):**
```scala
val actionLines = lines.filter { line =>
    val trimmed = line.trim
    if (trimmed.isEmpty) false
    else if (trimmed.startsWith("<")) false
    else if (trimmed.startsWith("FINAL_SCORE")) false
    else if (trimmed.startsWith("BREAKDOWN")) false
    else if (trimmed.startsWith("ALL_DOOM")) false
    else if (trimmed.contains("Action")) true
    else false
}
```

**Blocker Details:**
- HTML recap section is NOT cleanly separated from action lines
- No clear delimiter marks "end of actions, start of HTML"
- Relying on heuristics (contains "Action", startswith "<") is brittle
- Traces built by build-replay.py mix content freely

### Solution Required

**Fix Strategy:** Strip ALL non-action lines BEFORE feeding to LearnFromUser

**Proposed Implementation:**
1. **Find action boundary:** Last line with identifiable action format (ends with `)` or known phase markers like `StartAction`, `DoomPhaseAction`, etc.)
2. **Slice corpus:** Only pass lines[0..actionBoundary] to LearnFromUser
3. **Validate action strings:** In TrainTrace, reject lines that parseAction() fails on

**Cleaner Approach (Recommended):**
- Modify build-replay.py to save actions + metadata to separate sections or files
- Or: Have LearnFromUser.examplesFrom() gracefully skip unparseable lines and log warnings

---

## File Locations Summary

### Scripts & Configuration
| Item | Path | Type |
|------|------|------|
| Trace Filter (75% per faction) | `/Users/gremus/cthulhu-wars-mcts-prototype/brain-training-scripts/filter_traces_75pct.py` | Python script |
| Cumulative Corpus Builder | `/Users/gremus/cthulhu-wars-mcts-prototype/build-cumulative-corpus.py` | Python script |
| Training Invoker | `/Users/gremus/cthulhu-wars-mcts-prototype/train-from-cumulative-corpus.py` | Python script |

### Training Corpus
| Item | Path | Type |
|------|------|------|
| Filtered Corpus List (iter14) | `/Users/gremus/cthulhu-wars-mcts-prototype/brain-training-corpus/iter14_75pct_17games.txt` | Text file (17 paths) |
| Source Traces (iter 11–13) | `/Users/gremus/cthulhu-wars-mcts-prototype/arena-traces/` | Directory (5,175 files) |
| Backed-up Cumulative Traces | `/Users/gremus/cthulhu-wars-mcts-prototype/checkpoint_backups/cumulative_corpus/` | Directory (39 files) |

### Scala Code (Training)
| Item | Path | Type | Status |
|------|------|------|--------|
| LearnFromUser.scala | `/Users/gremus/cthulhu-wars-mcts-prototype/mcts-src/LearnFromUser.scala` | Scala | STAGED (live) |
| TrainTrace.scala | `/Users/gremus/cthulhu-wars-mcts-prototype/mcts-src/TrainTrace.scala` | Scala | STAGED (live) |
| PolicyRun.scala (traintrace mode) | `/Users/gremus/cthulhu-wars-mcts-prototype/mcts-src/PolicyRun.scala` (lines 103–117) | Scala | STAGED (live) |
| LearnFromUser.scala (backup) | `/Users/gremus/cthulhu-wars-mcts-prototype/brain-trainstaging/LearnFromUser.scala` | Scala | Reference copy |

### Checkpoints
| Item | Path | Type |
|------|------|------|
| Pre-Training Backup (iter 11) | `/Users/gremus/cthulhu-wars-mcts-prototype/checkpoint_backups/iter11_pre_corpus_training_20260922_0917/` | Checkpoint (3 files) |
| Source Checkpoint (iter 11) | `/Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/R39_iter11_20260916_155201/` | Checkpoint (3 files) |
| All Checkpoint Backups | `/Users/gremus/cthulhu-wars-mcts-prototype/checkpoint_backups/` | Directory |
| Live Checkpoints | `/Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/` | Directory |

### Documentation & Logs
| Item | Path | Type |
|------|------|------|
| This File | `/Users/gremus/cthulhu-wars-mcts-prototype/brain-training-setup.md` | Markdown |

---

## Recovery Plan: Iter 15+ (2026-09-22 Onward)

### Iter 15 Corpus Correction
- **New method:** Top 100 games per faction (not %)
- **Result:** 400 games total across iters 11-14 (balanced, fixed quantity)
- **Training:** 3 epochs on iter 11 checkpoint (avoid iter 14 corruption)

### Recommended Improvements Before Iter 16+
Per BRAIN_ITERATION_GUIDE recommendations:

**#1 - Score-Weighted Learning:**
```scala
val effectiveLR = lr * (gameScore / 0.5)
```
Scale gradients by actual game score (0.35→0.7×, 0.75→1.5×).

**#2 - Bot Corpus Anchoring:**
Mix 80% bootstrap bot examples with 20% arena examples to prevent catastrophic forgetting.

**#3 - Raise Score Threshold:**
Only train on games scoring ≥0.60 (near-wins), not ≥0.35 (barely acceptable).

### Early Termination Threshold Correction
**Replace wrong values (0.28/0.10/0.16/0.14) with:**
- AP ~5: doom ≥ 0.50
- AP ~10: doom ≥ 0.25
- AP ~15: doom ≥ 0.20
- AP ~20+: doom ≥ 0.15

This prevents premature game termination.

## Next Steps (Revised)

### Immediate (Before Iter 16)
1. **Fix trace parsing:** Modify TrainTrace.scala to skip unparseable lines or add pre-filtering
2. **Implement score-weighting:** Add gameScore field to PolicyExample, apply in training loop
3. **Implement bot mixing:** Save bootstrap corpus, mix 80:20 with arena examples
4. **Update thresholds:** Replace all early termination threshold constants

### After Iter 15 Evaluation
1. **Monitor degradation:** If iters 16-18 continue declining, revert to simpler corpus (50 games/faction)
2. **Measure undo frequency:** If >10% of decisions use undo, threshold may be too tight (try 0.12)
3. **Compare vs iter 11:** Target: >0.75 average score per game to exceed baseline

### Future Corpus Expansion
1. **Cumulative corpus:** Run `build-cumulative-corpus.py` after each arena completes
2. **Iterative tuning:** Re-filter + train every 2–3 iterations with score-weighting enabled
3. **User games:** Once `/brain/` is live, feed successful user replays into corpus via LearnFromUser

---

## Reference: Why Trace Training Matters

This setup enables **supervised learning from demonstrations** — teaching the brain to match human (or bot) decision patterns. Unlike pure RL (which learns from outcomes), trace training lets us:
- Lock strong tactical patterns from high-scoring games
- Bootstrap new factions before self-play data exists
- Debug bot behavior by replicating decision traces

The 17-game corpus is intentionally small (0.3%) — high-quality demos, not quantity.
