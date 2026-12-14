#!/bin/bash
# Generate corpus_files.txt with proper weighting for R41 Phase 3a training
# Lists: 200k bot traces (1x) + 7 user wins (100x copies each)

set -e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BOT_DIR="$SCRIPT_DIR/bot-games"
USER_DIR="$SCRIPT_DIR/user-wins"
OUTPUT="$SCRIPT_DIR/corpus_files.txt"

echo "========================================"
echo "GENERATING WEIGHTED CORPUS FILE LIST"
echo "========================================"
echo ""

# Verify directories exist
if [ ! -d "$BOT_DIR" ]; then
    echo "ERROR: Bot games directory not found: $BOT_DIR"
    exit 1
fi

if [ ! -d "$USER_DIR" ]; then
    echo "ERROR: User wins directory not found: $USER_DIR"
    exit 1
fi

# Count traces
BOT_COUNT=$(find "$BOT_DIR" -name "*.trace" -type f | wc -l | tr -d ' ')
USER_COUNT=$(find "$USER_DIR" -name "*.trace" -type f | wc -l | tr -d ' ')

echo "Bot traces: $BOT_COUNT"
echo "User wins: $USER_COUNT"
echo ""

if [ "$BOT_COUNT" -lt "200000" ]; then
    echo "ERROR: Expected 200000 bot traces, found $BOT_COUNT"
    exit 1
fi

if [ "$USER_COUNT" -lt "7" ]; then
    echo "ERROR: Expected 7 user wins, found $USER_COUNT"
    exit 1
fi

echo "Generating corpus_files.txt..."
echo "  Bot traces: 1x weight each"
echo "  User wins: 100x weight each (repeat 100 times)"
echo ""

# Clear output file
> "$OUTPUT"

# Add all bot traces (1x weight = appear once)
echo "Adding bot traces..."
find "$BOT_DIR" -name "*.trace" -type f | sort >> "$OUTPUT"

# Add user wins 100 times each (100x weight)
echo "Adding user wins (100 copies each)..."
USER_TRACES=$(find "$USER_DIR" -name "*.trace" -type f | sort)

for i in $(seq 1 100); do
    echo "$USER_TRACES" >> "$OUTPUT"
    if [ $((i % 10)) -eq 0 ]; then
        echo "  $i/100 complete"
    fi
done

# Verify output
LINE_COUNT=$(wc -l < "$OUTPUT" | tr -d ' ')
EXPECTED=$((BOT_COUNT + (USER_COUNT * 100)))

echo ""
echo "========================================"
echo "CORPUS FILE GENERATION COMPLETE"
echo "========================================"
echo ""
echo "Output: $OUTPUT"
echo "Total lines: $LINE_COUNT"
echo "Expected: $EXPECTED (200k bot + 700 user win copies)"
echo ""

if [ "$LINE_COUNT" -ne "$EXPECTED" ]; then
    echo "WARNING: Line count mismatch!"
    echo "  Expected: $EXPECTED"
    echo "  Actual: $LINE_COUNT"
    exit 1
fi

echo "✓ Corpus file verified"
echo ""
echo "Weighting breakdown:"
echo "  200,000 bot game traces (1x weight)"
echo "  +     700 user win copies (7 traces × 100 repeats)"
echo "  = 200,700 total weighted training examples"
echo ""
echo "This gives user wins 100x more influence than bot games"
echo "as specified in R41 plan."
