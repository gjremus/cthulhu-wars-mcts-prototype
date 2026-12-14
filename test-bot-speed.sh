#!/bin/bash
# SIMPLE FAST BOT TEST - NO TRACING
set -e

cd "/Users/gremus/claude-projects/cthulhu-wars Library at Celaeno/sim"

echo "=== FAST BOT SPEED TEST ==="
echo "10 games, NO trace, NO save, pure bot vs bot"
echo ""

START=$(date +%s)

# Run 10 games with PURE bots, NO --trace, NO --save-all
sbt -error "runMain cws.SimRunner 4 10" 2>&1 | grep "GAME|"

END=$(date +%s)
ELAPSED=$((END - START))

echo ""
echo "=== RESULT ==="
echo "10 games in $ELAPSED seconds"
echo "Average: $(echo "scale=2; $ELAPSED / 10" | bc) sec/game"
