#!/bin/bash
# R41 Phase 3a - Bot Corpus Pre-Training
# AUTOMATICALLY TRIGGERED by post-200k automation

set -e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_DIR="/Users/gremus/cthulhu-wars-mcts-prototype"
CORPUS_DIR="$SCRIPT_DIR/bot-games"
USER_WINS_DIR="$SCRIPT_DIR/user-wins"
CORPUS_FILES="$SCRIPT_DIR/corpus_files.txt"
CHECKPOINT_BASE="$PROJECT_DIR/checkpoints"
LOG_FILE="/tmp/r41-phase3a-training.log"

echo "========================================"  | tee -a "$LOG_FILE"
echo "R41 PHASE 3a: BOT CORPUS PRE-TRAINING"    | tee -a "$LOG_FILE"
echo "$(date)"                                   | tee -a "$LOG_FILE"
echo "========================================"  | tee -a "$LOG_FILE"
echo ""                                          | tee -a "$LOG_FILE"

# Wait for corpus to be ready
MARKER="$SCRIPT_DIR/.corpus-200k-ready"
if [ ! -f "$MARKER" ]; then
    echo "ERROR: Corpus not ready yet (missing $MARKER)" | tee -a "$LOG_FILE"
    echo "Phase 2 automation must complete first"         | tee -a "$LOG_FILE"
    exit 1
fi

# Verify corpus exists
BOT_TRACE_COUNT=$(find "$CORPUS_DIR" -name "*.trace" -type f 2>/dev/null | wc -l | tr -d ' ')
USER_TRACE_COUNT=$(find "$USER_WINS_DIR" -name "*.trace" -type f 2>/dev/null | wc -l | tr -d ' ')

echo "Corpus verification:"                              | tee -a "$LOG_FILE"
echo "  Bot traces: $BOT_TRACE_COUNT"                    | tee -a "$LOG_FILE"
echo "  User wins: $USER_TRACE_COUNT"                    | tee -a "$LOG_FILE"
echo ""                                                   | tee -a "$LOG_FILE"

if [ "$BOT_TRACE_COUNT" -lt "200000" ]; then
    echo "ERROR: Expected 200000 bot traces, found $BOT_TRACE_COUNT" | tee -a "$LOG_FILE"
    exit 1
fi

if [ "$USER_TRACE_COUNT" -lt "7" ]; then
    echo "ERROR: Expected 7 user wins, found $USER_TRACE_COUNT" | tee -a "$LOG_FILE"
    exit 1
fi

echo "✓ Corpus verified"                                 | tee -a "$LOG_FILE"
echo ""                                                   | tee -a "$LOG_FILE"

# Verify corpus_files.txt exists
if [ ! -f "$CORPUS_FILES" ]; then
    echo "ERROR: $CORPUS_FILES not found"                | tee -a "$LOG_FILE"
    echo "Run generate-corpus-files.sh first"            | tee -a "$LOG_FILE"
    exit 1
fi

CORPUS_LINE_COUNT=$(wc -l < "$CORPUS_FILES" | tr -d ' ')
echo "Corpus file list: $CORPUS_LINE_COUNT lines"       | tee -a "$LOG_FILE"
echo "  Expected: 200,700 (200k bot + 700 user win copies)" | tee -a "$LOG_FILE"
echo ""                                                   | tee -a "$LOG_FILE"

if [ "$CORPUS_LINE_COUNT" -ne "200700" ]; then
    echo "WARNING: Expected 200700 lines, found $CORPUS_LINE_COUNT" | tee -a "$LOG_FILE"
    echo "Proceeding anyway..."                          | tee -a "$LOG_FILE"
fi

# Load starting checkpoint
# Using BEST checkpoint: R39 iter 11 (bestgame=0.614225, highest score achieved)
STARTING_CHECKPOINT="$CHECKPOINT_BASE/R39_iter11_20260916_155201"

echo "Starting checkpoint: $STARTING_CHECKPOINT"        | tee -a "$LOG_FILE"
if [ ! -f "$STARTING_CHECKPOINT/best.policy" ] || [ ! -f "$STARTING_CHECKPOINT/best.value" ]; then
    echo "ERROR: Checkpoint files not found"            | tee -a "$LOG_FILE"
    echo "  Expected: $STARTING_CHECKPOINT/best.policy" | tee -a "$LOG_FILE"
    echo "  Expected: $STARTING_CHECKPOINT/best.value"  | tee -a "$LOG_FILE"
    exit 1
fi

# Show checkpoint metadata
if [ -f "$STARTING_CHECKPOINT/best.meta" ]; then
    echo "Checkpoint metadata:"                          | tee -a "$LOG_FILE"
    cat "$STARTING_CHECKPOINT/best.meta"                 | tee -a "$LOG_FILE"
    echo ""                                              | tee -a "$LOG_FILE"
fi

echo "✓ Checkpoint verified"                            | tee -a "$LOG_FILE"
echo ""                                                  | tee -a "$LOG_FILE"

# Training configuration
EPOCHS=25
HIDDEN=256
LEARNING_RATE=0.0001

echo "Training configuration:"                           | tee -a "$LOG_FILE"
echo "  Mode: traintrace (supervised learning)"         | tee -a "$LOG_FILE"
echo "  Corpus: $CORPUS_DIR"                            | tee -a "$LOG_FILE"
echo "  Corpus files: $CORPUS_FILES"                    | tee -a "$LOG_FILE"
echo "  Weighted examples: 200,700"                     | tee -a "$LOG_FILE"
echo "  Epochs: $EPOCHS"                                | tee -a "$LOG_FILE"
echo "  Hidden layers: $HIDDEN"                         | tee -a "$LOG_FILE"
echo "  Learning rate: $LEARNING_RATE"                  | tee -a "$LOG_FILE"
echo "  Starting checkpoint: $STARTING_CHECKPOINT"      | tee -a "$LOG_FILE"
echo "  Output: R41_iter1"                              | tee -a "$LOG_FILE"
echo ""                                                  | tee -a "$LOG_FILE"

# Set environment
export CW_RUNTAG="R41"
echo "R41" > /tmp/cw_runtag.txt

echo "Environment:"                                      | tee -a "$LOG_FILE"
echo "  CW_RUNTAG=$CW_RUNTAG"                           | tee -a "$LOG_FILE"
echo ""                                                  | tee -a "$LOG_FILE"

# Run training
echo "========================================"          | tee -a "$LOG_FILE"
echo "STARTING TRAINING"                                 | tee -a "$LOG_FILE"
echo "$(date)"                                           | tee -a "$LOG_FILE"
echo "========================================"          | tee -a "$LOG_FILE"
echo ""                                                  | tee -a "$LOG_FILE"

cd "$PROJECT_DIR/build"

START_TIME=$(date +%s)

# Run PolicyRun in traintrace mode
# Args: traintrace <traceDir> <ckptDir> <epochs> <hidden> <lr>
sbt "runMain cws.PolicyRun traintrace $SCRIPT_DIR $STARTING_CHECKPOINT $EPOCHS $HIDDEN $LEARNING_RATE --tag R41 --iter 0" 2>&1 | tee -a "$LOG_FILE"

END_TIME=$(date +%s)
DURATION=$((END_TIME - START_TIME))
HOURS=$((DURATION / 3600))
MINUTES=$(((DURATION % 3600) / 60))

echo ""                                                  | tee -a "$LOG_FILE"
echo "========================================"          | tee -a "$LOG_FILE"
echo "PHASE 3a COMPLETE"                                 | tee -a "$LOG_FILE"
echo "$(date)"                                           | tee -a "$LOG_FILE"
echo "========================================"          | tee -a "$LOG_FILE"
echo ""                                                  | tee -a "$LOG_FILE"
echo "Training duration: ${HOURS}h ${MINUTES}m"         | tee -a "$LOG_FILE"
echo "Checkpoint saved: R41_iter1"                      | tee -a "$LOG_FILE"
echo ""                                                  | tee -a "$LOG_FILE"

# Create completion marker
touch "$SCRIPT_DIR/.phase3a-complete"

echo "Next: Start Phase 3b (arena curriculum training)" | tee -a "$LOG_FILE"
echo "See: /Users/gremus/cthulhu-wars-mcts-prototype/R41-PLAN.md" | tee -a "$LOG_FILE"
echo ""                                                  | tee -a "$LOG_FILE"
echo "SUCCESS: Phase 3a complete"                       | tee -a "$LOG_FILE"
