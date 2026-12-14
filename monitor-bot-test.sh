#!/bin/bash
# Monitor bot corpus test run progress

LOG_FILE="bot-corpus-test/test-run.log"

if [ ! -f "$LOG_FILE" ]; then
    echo "Test not started yet. Run: ./bot-corpus-test.sh"
    exit 1
fi

echo "=== BOT CORPUS TEST MONITOR ==="
echo ""

# Show last 20 lines
echo "Recent progress:"
tail -20 "$LOG_FILE" | grep -E "GAME\||complete|took|elapsed" || tail -5 "$LOG_FILE"

echo ""
echo "Win counts so far:"
grep "^GAME|" "$LOG_FILE" | grep -o "winner=[A-Z]*" | cut -d= -f2 | sort | uniq -c | sort -rn

echo ""
GAME_COUNT=$(grep -c "^GAME|" "$LOG_FILE" || echo "0")
echo "Games completed: $GAME_COUNT / 1000"

# Estimate time remaining
if [ "$GAME_COUNT" -gt 0 ]; then
    START_LINE=$(head -5 "$LOG_FILE" | grep -n "GAMES" | head -1 | cut -d: -f1)
    if [ -n "$START_LINE" ]; then
        # Rough time estimate based on progress
        PROGRESS=$(echo "scale=1; $GAME_COUNT / 1000 * 100" | bc)
        echo "Progress: $PROGRESS%"
    fi
fi
