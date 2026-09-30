#!/usr/bin/env python3
"""
Build R40 iter 2 training corpus:
- 1626 R40 iter 1 games (weighted -1 to +1)
- 139 bot games (all +1.0)
"""

import json
from pathlib import Path

ARENA_TRACES_DIR = Path('/Users/gremus/cthulhu-wars-mcts-prototype/arena-traces')
BOT_REPLAYS_DIR = Path('/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/admin/sim/bot-replays')
OUTPUT_FILE = Path('/tmp/iter2-training-corpus.txt')

def calculate_r40_weight(doom, sbs):
    """Calculate weight for R40 game using formula."""
    base_score = (doom - 8) / 8.0
    sb_bonus = (sbs - 1.5) * 0.2
    final_score = max(-1.0, min(1.0, base_score + sb_bonus))
    return final_score

def main():
    print("Building R40 iter 2 training corpus...")

    corpus_lines = []

    # Add R40 iter 1 games (weighted)
    print("\n=== R40 Iter 1 Games ===")
    r40_traces = sorted(ARENA_TRACES_DIR.glob('arena-R40-iter1-*-game*.txt'))
    print(f"Found {len(r40_traces)} R40 iter 1 trace files")

    for trace in r40_traces:
        # Skip "all-games" summary files
        if 'all-games' in trace.name:
            continue

        # Parse filename to get doom
        # Format: arena-R40-iter1-bg-game1-d10.txt
        parts = trace.stem.split('-')
        doom_part = parts[-1]  # e.g., "d12"

        if not doom_part.startswith('d'):
            print(f"Warning: skipping {trace.name} (no doom value)")
            continue

        doom = int(doom_part[1:])

        # Read trace to get spellbooks
        with open(trace, 'r') as f:
            content = f.read()
            # Find "Spellbooks: X" line
            sbs = 0
            for line in content.split('\n'):
                if line.startswith('Spellbooks:'):
                    sbs = int(line.split(':')[1].strip())
                    break

        weight = calculate_r40_weight(doom, sbs)
        corpus_lines.append(f"{trace}\t{weight:.3f}\n")

    print(f"Added {len(r40_traces)} R40 games with weighted scores")

    # Add bot games (all +1.0)
    print("\n=== Bot Corpus Games ===")
    bot_files = sorted(BOT_REPLAYS_DIR.glob('*.html'))
    print(f"Found {len(bot_files)} bot replay files")

    for bot_file in bot_files:
        corpus_lines.append(f"{bot_file}\t1.000\n")

    print(f"Added {len(bot_files)} bot games (all weight=+1.0)")

    # Write output
    with open(OUTPUT_FILE, 'w') as f:
        f.writelines(corpus_lines)

    print(f"\n=== CORPUS BUILT ===")
    print(f"Total games: {len(corpus_lines)}")
    print(f"R40 games: {len(r40_traces)} (weighted -1 to +1)")
    print(f"Bot games: {len(bot_files)} (all +1.0)")
    print(f"Bot ratio: {len(bot_files)/len(corpus_lines)*100:.1f}%")
    print(f"\nOutput: {OUTPUT_FILE}")
    print(f"Format: <path>\\t<weight>")

if __name__ == '__main__':
    main()
