#!/bin/bash
# BOT TEST WITH TRACES
set -e

cd "/Users/gremus/claude-projects/cthulhu-wars Library at Celaeno/sim"

echo "=== BOT TEST WITH --save-all (TRACES) ==="
echo "10 games WITH trace saving"
echo ""

export CW_SAVE_TRACES=1
export CW_RUNTAG=bot_test_traces

START=$(date +%s)

# Run 10 games WITH --save-all to generate traces
sbt -error "runMain cws.SimRunner 4 10 --save-all" 2>&1 | grep "GAME|"

END=$(date +%s)
ELAPSED=$((END - START))

echo ""
echo "=== RESULT ==="
echo "10 games WITH traces in $ELAPSED seconds"
echo "Average: $(echo "scale=2; $ELAPSED / 10" | bc) sec/game"
echo ""
echo "Checking for trace files..."
find traces -name "bot_test_traces*.trace" -type f 2>/dev/null | wc -l | awk '{print $1 " trace files created"}'
ls -lh traces/bot_test_traces*.trace 2>/dev/null | head -5
