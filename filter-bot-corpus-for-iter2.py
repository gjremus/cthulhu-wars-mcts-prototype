#!/usr/bin/env python3
"""
Filter bot corpus for R40 iter 2 training.
Select top ~700 bot games by doom score from existing HTML replay corpus.
"""

import os
import re
from pathlib import Path

BOT_REPLAY_DIR = Path('/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/admin/sim/bot-replays')
OUTPUT_FILE = Path('/tmp/bot-corpus-iter2-filtered.txt')

def parse_bot_replay(html_path):
    """Parse HTML replay to extract winner and doom score."""
    with open(html_path, 'r') as f:
        content = f.read()

    # Find final scores - look for lines like "GC: 45 doom, 6 SBs"
    scores = {}
    for line in content.split('\n'):
        # Match faction scores
        match = re.search(r'(GC|CC|BG|YS|SL|TS):\s*(\d+)\s*doom,\s*(\d+)\s*SB', line, re.IGNORECASE)
        if match:
            faction = match.group(1).upper()
            doom = int(match.group(2))
            sbs = int(match.group(3))
            scores[faction] = {'doom': doom, 'sbs': sbs}

    if not scores:
        return None

    # Winner = 6 SBs
    winner = None
    winner_doom = 0
    for faction, data in scores.items():
        if data['sbs'] == 6:
            winner = faction
            winner_doom = data['doom']
            break

    if not winner:
        return None

    return {
        'path': str(html_path),
        'winner': winner,
        'doom': winner_doom,
        'scores': scores
    }

def main():
    print("Filtering bot corpus for R40 iter 2...")
    print(f"Source: {BOT_REPLAY_DIR}")

    # Parse all HTML replays
    bot_games = []
    html_files = list(BOT_REPLAY_DIR.glob('*.html'))
    print(f"Found {len(html_files)} HTML replay files")

    for html_path in html_files:
        try:
            parsed = parse_bot_replay(html_path)
            if parsed:
                bot_games.append(parsed)
        except Exception as e:
            print(f"Warning: failed to parse {html_path.name}: {e}")

    print(f"Successfully parsed {len(bot_games)} bot games")

    # Sort by doom score (highest first)
    bot_games.sort(key=lambda g: g['doom'], reverse=True)

    # Select top 700 games (or all if less than 700)
    target_count = min(700, len(bot_games))
    selected = bot_games[:target_count]

    print(f"\nSelected top {len(selected)} games")
    print(f"Doom range: {selected[-1]['doom']} to {selected[0]['doom']}")

    # Write output
    with open(OUTPUT_FILE, 'w') as f:
        for game in selected:
            f.write(f"{game['path']}\t{game['winner']}\t{game['doom']}\n")

    print(f"\nWrote filtered corpus to: {OUTPUT_FILE}")
    print(f"Format: <path>\\t<winner>\\t<doom>")

    # Stats
    by_faction = {}
    for game in selected:
        faction = game['winner']
        by_faction[faction] = by_faction.get(faction, 0) + 1

    print(f"\nWinner distribution:")
    for faction, count in sorted(by_faction.items()):
        print(f"  {faction}: {count} games")

if __name__ == '__main__':
    main()
