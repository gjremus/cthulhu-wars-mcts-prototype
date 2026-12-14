#!/bin/bash
# Start Run 1 Iter 0 - Initial training on bot corpus

cd /Users/gremus/cthulhu-wars-mcts-prototype/build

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
    TRACE_DIR="/Users/gremus/claude-projects/cthulhu-wars/sim/traces"
    TRACE_COUNT=$(find "$TRACE_DIR" -name "*.trace" -type f | wc -l | tr -d ' ')
    echo "Bot corpus traces: $TRACE_COUNT"
    echo ""
    echo "Starting PolicyRun in traintrace mode..."
    echo ""

    # Run training
    sbt "runMain cws.PolicyRun traintrace $TRACE_DIR" 2>&1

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

    CHECKPOINT_DIR="../checkpoints"
    mkdir -p "$CHECKPOINT_DIR"

    CHECKPOINT_NAME="Run1_iter0"
    CHECKPOINT_PATH="$CHECKPOINT_DIR/$CHECKPOINT_NAME"

    # Copy the trained model
    if [ -f "brain-model.onnx" ]; then
        mkdir -p "$CHECKPOINT_PATH"
        cp brain-model.onnx "$CHECKPOINT_PATH/"
        cp brain-model-metadata.json "$CHECKPOINT_PATH/" 2>/dev/null || true

        # Also copy to parent checkpoints for easy access
        cp brain-model.onnx "$CHECKPOINT_DIR/${CHECKPOINT_NAME}.onnx"

        echo "✓ Checkpoint saved: $CHECKPOINT_PATH"
    else:
        echo "ERROR: brain-model.onnx not found!"
        exit 1
    fi

    echo ""
    echo "========================================"
    echo "RUN 1 ITER 0 COMPLETE"
    echo "Ready for iterative training loop"
    echo "========================================"

} | tee -a "$LOG_FILE"
