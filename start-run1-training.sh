#!/bin/bash
# Start Run 1 initial training on bot corpus

cd /Users/gremus/cthulhu-wars-mcts-prototype

LOG_FILE="/tmp/run1-iter0-training.log"

{
    echo "========================================"
    echo "STARTING RUN 1 ITER 0 - INITIAL TRAINING"
    echo "$(date)"
    echo "========================================"
    echo ""

    # Set run tag
    echo "Run1" > /tmp/cw_runtag.txt

    # Count traces in corpus
    TRACE_COUNT=$(find /Users/gremus/claude-projects/cthulhu-wars/sim/traces -name "*.trace" -type f | wc -l | tr -d ' ')
    echo "Bot corpus traces: $TRACE_COUNT"
    echo ""

    # Check for user win corpus
    USER_CORPUS="/Users/gremus/cthulhu-wars-mcts-prototype/user-win-corpus"
    USER_COUNT=0
    if [ -d "$USER_CORPUS" ]; then
        USER_COUNT=$(find "$USER_CORPUS" -name "*.trace" -type f | wc -l | tr -d ' ')
        echo "User win traces: $USER_COUNT"
    fi

    TOTAL_TRACES=$((TRACE_COUNT + USER_COUNT))
    echo "Total training corpus: $TOTAL_TRACES traces"
    echo ""

    # Run training in traintrace mode
    echo "Starting PolicyRun in traintrace mode..."
    echo ""

    sbt "runMain cws.PolicyRun traintrace /Users/gremus/claude-projects/cthulhu-wars/sim/traces" 2>&1

    if [ $? -ne 0 ]; then
        echo ""
        echo "ERROR: Training failed!"
        exit 1
    fi

    echo ""
    echo "========================================"
    echo "TRAINING COMPLETE"
    echo "$(date)"
    echo "========================================"
    echo ""

    # Save checkpoint
    echo "Saving Run1_iter0 checkpoint..."

    CHECKPOINT_DIR="checkpoints"
    mkdir -p "$CHECKPOINT_DIR"

    CHECKPOINT_NAME="Run1_iter0_$(date +%Y%m%d_%H%M%S)"
    CHECKPOINT_PATH="$CHECKPOINT_DIR/$CHECKPOINT_NAME"

    # Copy the trained model
    if [ -f "brain-model.onnx" ]; then
        mkdir -p "$CHECKPOINT_PATH"
        cp brain-model.onnx "$CHECKPOINT_PATH/"
        cp brain-model-metadata.json "$CHECKPOINT_PATH/" 2>/dev/null || true

        echo "✓ Checkpoint saved: $CHECKPOINT_PATH"
    else
        echo "ERROR: brain-model.onnx not found!"
        exit 1
    fi

    echo ""
    echo "========================================"
    echo "RUN 1 ITER 0 COMPLETE"
    echo "Ready for iterative training loop"
    echo "========================================"

} | tee -a "$LOG_FILE"
