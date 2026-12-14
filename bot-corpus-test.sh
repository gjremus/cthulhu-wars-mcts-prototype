#!/bin/bash
# Bot Corpus Generator - Phase 1: Speed Test and Win Rate Analysis
# Run 1000 test games to measure actual bot speed and faction win rates

set -e

cd "/Users/gremus/cthulhu-wars-mcts-prototype/build"

TEST_GAMES=1000
OUTPUT_DIR="../../bot-corpus-test"
mkdir -p "$OUTPUT_DIR"

echo "=== BOT CORPUS TEST RUN ==="
echo "Games: $TEST_GAMES"
echo "Output: $OUTPUT_DIR"
echo ""

START_TIME=$(date +%s)

# CRITICAL: Set environment variable to save traces for training
export CW_SAVE_TRACES=1
export CW_RUNTAG=bot_corpus_test

# Run SimRunner with random faction combinations
# Earth 3.5 map, 4 players, no neutrals/HP/iGOO
# Use --save-all to get trace files for TRAINING
sbt "runMain cws.SimRunner 4 $TEST_GAMES --save-all" 2>&1 | tee "$OUTPUT_DIR/test-run.log"

END_TIME=$(date +%s)
ELAPSED=$((END_TIME - START_TIME))

echo ""
echo "=== TEST COMPLETE ==="
echo "Elapsed: $ELAPSED seconds"
echo "Avg per game: $(echo "scale=2; $ELAPSED / $TEST_GAMES" | bc) seconds"
echo ""

# Parse results for win rates
echo "Analyzing win rates..."
python3 - << 'EOF'
import re
import sys
from collections import defaultdict

log_path = "../../bot-corpus-test/test-run.log"

wins = defaultdict(int)
games_played = defaultdict(int)
total_games = 0

with open(log_path, 'r') as f:
    for line in f:
        # Parse GAME| lines from SimRunner output
        # Format: GAME|factions=GC,BG,YS,CC|players=4|winner=GC|turns=8
        if line.startswith('GAME|'):
            parts = {}
            for part in line.strip().split('|')[1:]:
                if '=' in part:
                    k, v = part.split('=', 1)
                    parts[k] = v

            if 'factions' in parts and 'winner' in parts:
                factions = parts['factions'].split(',')
                winner = parts['winner']

                for f in factions:
                    games_played[f] += 1
                wins[winner] += 1
                total_games += 1

print(f"Total games parsed: {total_games}")
print()
print("Win rates:")
for faction in sorted(wins.keys()):
    wr = wins[faction] / games_played[faction] * 100 if games_played[faction] > 0 else 0
    print(f"  {faction}: {wins[faction]:4d} wins / {games_played[faction]:4d} games ({wr:5.1f}%)")

print()
print("Games needed for 10k wins per faction:")
for faction in sorted(wins.keys()):
    wr = wins[faction] / games_played[faction] if games_played[faction] > 0 else 0.25
    needed = int(10000 / wr) if wr > 0 else 40000
    print(f"  {faction}: {needed:6d} games")

print()
avg_wr = sum(wins.values()) / sum(games_played.values()) if sum(games_played.values()) > 0 else 0.25
print(f"Average win rate: {avg_wr * 100:.1f}%")
total_needed = int(10000 * len(wins) / avg_wr) if avg_wr > 0 else 440000
print(f"Total games for balanced corpus: {total_needed:,}")
EOF

echo ""
echo "Test complete. Review results above."
echo "Next: Run full corpus generation with balanced faction distribution."
