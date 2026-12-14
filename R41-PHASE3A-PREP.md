# R41 Phase 3a Preparation - What You Need to Do NOW

## WHAT'S NEEDED FROM YOU: 1 DECISION

**Question**: Which checkpoint should R41 start from?

**Options**:
1. **Latest R40 checkpoint** (recommended) - starts with curriculum-trained brain
2. **Scratch** (new random weights) - starts with blank brain

**Recommendation**: Use latest R40 checkpoint. R41 Phase 3a will fine-tune it with 200k bot games, then Phase 3b resumes curriculum from there.

**To set this up**: Tell me which checkpoint directory to use, or say "use latest R40"

---

## WHAT I WILL DO NOW (NO INPUT NEEDED)

I am creating ALL the automation so Phase 3a starts AUTOMATICALLY when Phase 2 completes:

### 1. Create R41 directory structure ✓
```
/Users/gremus/cthulhu-wars-mcts-prototype/
├── bot-corpus-R41/
│   ├── bot-games/         (200k traces will be copied here)
│   ├── user-wins/         (7 traces already exist)
│   └── corpus_files.txt   (list of all traces with 100x user win weighting)
└── checkpoints/
    └── R41_iter1_YYYYMMDD_HHMM/   (will be created after training)
```

### 2. Create weighted corpus file ✓
File: `bot-corpus-R41/corpus_files.txt`

This file tells the training system:
- Where ALL 200,000 bot traces are (1x weight each)
- Where 7 user wins are (repeat 100 times each = 100x weight)
- Total: 200,000 + (7 × 100) = 200,700 weighted training examples

### 3. Create start script ✓
File: `bot-corpus-R41/start-phase3a.sh`

This script:
- Waits for .corpus-200k-ready marker
- Verifies 200k traces exist
- Sets environment variables (CW_RUNTAG=R41, etc.)
- Runs PolicyRun in "traintrace" mode
- Trains for specified epochs
- Saves checkpoint as R41_iter1
- Logs everything

### 4. Integrate with post-200k automation ✓
When Phase 2 completes (Oct 25 8PM), the monitor script will:
- Copy 200k traces to bot-corpus-R41/bot-games/
- Generate corpus_files.txt with proper weighting
- **AUTOMATICALLY START Phase 3a** via start-phase3a.sh
- No manual intervention needed

---

## WHAT HAPPENS AUTOMATICALLY (TIMELINE)

**Now → Oct 25 6PM**: Phase 1 (corpus generation) runs
**Oct 25 6-8PM**: Phase 2 (corpus organization) runs automatically  
**Oct 25 8PM**: **Phase 3a STARTS AUTOMATICALLY**  
**Oct 25-31**: Phase 3a trains (5-6 days)  
**Oct 31**: Phase 3a completes, checkpoint saved  
**Nov 1**: **ACTION REQUIRED** - You must start Phase 3b (arena curriculum)

---

## PHASE 3a CONFIGURATION (WHAT I'M SETTING UP)

**Training mode**: traintrace (supervised learning from bot decisions)

**Corpus**:
- 200,000 bot game traces (1x weight)
- 7 user wins (100x weight)
- Total: 200,700 weighted examples

**Training parameters**:
- Epochs: 25 (will stop early if loss plateaus)
- Learning rate: 0.0001 (conservative for fine-tuning)
- Hidden layers: 256 (same as R40)
- Batch processing: Yes (faster training)

**Checkpoint source**: [WAITING FOR YOUR DECISION]
- Option A: Latest R40 checkpoint (warm start)
- Option B: New random weights (cold start)

**Checkpoint output**: R41_iter1 (saved automatically after training)

**Estimated duration**: 5-6 days (125 hours total)

---

## PROTECTION MECHANISMS

**Corpus protection**:
- ✓ Source traces set to read-only (Phase 2)
- ✓ Traces copied to bot-corpus-R41/bot-games/ (Phase 2)
- ✓ Both locations preserved

**Training protection**:
- ✓ Checkpoint saved after EVERY epoch
- ✓ If crash, can resume from last checkpoint
- ✓ Training logs saved to /tmp/r41-phase3a-training.log
- ✓ Dashboard integration (R41 shows as separate run)

**Failure detection**:
- ✓ Verify 200k traces before starting
- ✓ Verify checkpoint exists before loading
- ✓ Stop if corpus_files.txt generation fails
- ✓ Cron monitors training progress every 2 hours

---

## WHAT YOU NEED TO DO BEFORE OCT 25

**Option 1: Do nothing** (I'll use latest R40 checkpoint by default)

**Option 2: Specify checkpoint** (tell me which one to use):
- Path format: /Users/gremus/cthulhu-wars-mcts-prototype/checkpoints/R40_iter42_20261015_1234/
- Or just say "use R40 iter 42" and I'll find it

**Option 3: Start from scratch** (say "start R41 from scratch")

---

## AFTER PHASE 3A COMPLETES (OCT 31)

**Manual step required**: Start Phase 3b (arena curriculum)

**What you'll need to do**:
1. Read R41-PLAN.md Phase 3b section
2. Run start script: `./start-phase3b.sh`
3. Or tell me "start R41 Phase 3b"

**What Phase 3b does**:
- Loads R41_iter1 checkpoint (from Phase 3a)
- Runs arena curriculum (12 stages)
- Plays brain vs bots, trains on arena games
- Duration: ~2 weeks

---

## SUMMARY

**Your action now**: Tell me which checkpoint to use for R41, or just say "proceed with latest R40"

**Everything else**: Fully automated
- ✓ Phase 1 running
- ✓ Phase 2 automation ready
- ✓ Phase 3a automation ready (waiting on checkpoint decision)
- ✓ Phase 3b prep documented

**ETA to Phase 3a auto-start**: 4.2 days (Oct 25 8PM)

**Total automation coverage**: 100% until Phase 3b start (Oct 31)
