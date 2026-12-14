#!/usr/bin/env python3
"""
Update Training Corpus statistics for dashboard.
Checks:
- Bot game traces progress (corpus generation)
- User-submitted wins per faction
- Overall corpus status for R41
"""

import json
import os
from pathlib import Path
from collections import defaultdict
import datetime

# Paths
BOT_CORPUS_DIR = Path("/Users/gremus/claude-projects/cthulhu-wars/sim/traces")
USER_WINS_DIR = Path("/Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/user-wins")
DRIVE_SUBMISSIONS = Path("/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Brain/user-submissions")
OUTPUT_FILE = Path("/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/corpus_stats.json")

# Faction mapping for display
FACTIONS = {
    "GC": {"name": "Great Cthulhu", "glyph": "🐙"},
    "CC": {"name": "Crawling Chaos", "glyph": "🌌"},
    "BG": {"name": "Black Goat", "glyph": "🐐"},
    "YS": {"name": "Yellow Sign", "glyph": "👑"},
    "SL": {"name": "Sleeper", "glyph": "💤"},
    "WW": {"name": "Windwalker", "glyph": "🌪️"},
    "OW": {"name": "Opener", "glyph": "🚪"},
    "AN": {"name": "Ancients", "glyph": "🏛️"},
    "TS": {"name": "Tombstalker", "glyph": "⚰️"},
    "FB": {"name": "Firstborn", "glyph": "🔥"},
    "DS": {"name": "Daemon Sultan", "glyph": "👹"}
}

def count_bot_traces():
    """Count bot game traces."""
    if not BOT_CORPUS_DIR.exists():
        return 0
    return len(list(BOT_CORPUS_DIR.glob("*.trace")))

def count_user_wins_by_faction():
    """Count user-submitted wins per faction."""
    wins = defaultdict(int)

    # Check existing user wins directory
    if USER_WINS_DIR.exists():
        for trace_file in USER_WINS_DIR.glob("*.trace"):
            # Parse faction from filename (e.g., "tt-leng-win-001.trace")
            name = trace_file.stem.lower()
            if "tt-" in name or "tcho" in name:
                wins["TT"] += 1
            elif "bb-" in name or "bubastis" in name:
                wins["BB"] += 1
            elif "gc" in name or "cthulhu" in name:
                wins["GC"] += 1
            elif "cc" in name or "chaos" in name:
                wins["CC"] += 1
            elif "bg" in name or "goat" in name:
                wins["BG"] += 1
            elif "ys" in name or "yellow" in name:
                wins["YS"] += 1
            elif "sl" in name or "sleeper" in name:
                wins["SL"] += 1
            elif "ww" in name or "wind" in name:
                wins["WW"] += 1
            elif "ow" in name or "opener" in name:
                wins["OW"] += 1
            elif "an" in name or "ancient" in name:
                wins["AN"] += 1
            elif "ts" in name or "tomb" in name:
                wins["TS"] += 1
            elif "fb" in name or "firstborn" in name:
                wins["FB"] += 1
            elif "ds" in name or "daemon" in name:
                wins["DS"] += 1

    # Check Drive submissions folder
    if DRIVE_SUBMISSIONS.exists():
        for trace_file in DRIVE_SUBMISSIONS.glob("*.trace"):
            name = trace_file.stem.lower()
            # Same parsing logic
            for faction_code in ["TT", "BB", "GC", "CC", "BG", "YS", "SL", "WW", "OW", "AN", "TS", "FB", "DS"]:
                if faction_code.lower() in name:
                    wins[faction_code] += 1
                    break

    return dict(wins)

def calculate_eta():
    """Calculate ETA to 200k bot traces."""
    bot_count = count_bot_traces()
    if bot_count >= 200000:
        return "Complete"

    # Estimate based on 2.23 sec/game
    remaining = 200000 - bot_count
    seconds = remaining * 2.23
    hours = seconds / 3600
    days = hours / 24

    if days >= 1:
        return f"{days:.1f} days"
    else:
        return f"{hours:.1f} hours"

def main():
    print("=" * 60)
    print("UPDATING TRAINING CORPUS STATISTICS")
    print("=" * 60)
    print()

    # Count bot traces
    bot_count = count_bot_traces()
    print(f"Bot game traces: {bot_count:,} / 200,000")

    # Count user wins
    user_wins = count_user_wins_by_faction()
    total_user_wins = sum(user_wins.values())
    print(f"User wins: {total_user_wins}")

    # Build stats
    stats = {
        "last_updated": datetime.datetime.now().isoformat(),
        "bot_traces": {
            "count": bot_count,
            "target": 200000,
            "percent": round(bot_count / 200000 * 100, 1),
            "eta": calculate_eta()
        },
        "user_wins": {
            "total": total_user_wins,
            "by_faction": user_wins
        },
        "factions": FACTIONS
    }

    # Save to JSON
    OUTPUT_FILE.parent.mkdir(parents=True, exist_ok=True)
    with open(OUTPUT_FILE, 'w') as f:
        json.dump(stats, f, indent=2)

    print()
    print(f"✓ Stats saved to {OUTPUT_FILE}")
    print()

    # Print user wins breakdown
    if user_wins:
        print("User wins by faction:")
        for faction_code, count in sorted(user_wins.items()):
            faction_info = FACTIONS.get(faction_code, {"name": faction_code, "glyph": "❓"})
            print(f"  {faction_info['glyph']} {faction_info['name']}: {count}")
    else:
        print("No user wins yet")

    print()
    print("=" * 60)

if __name__ == "__main__":
    main()
