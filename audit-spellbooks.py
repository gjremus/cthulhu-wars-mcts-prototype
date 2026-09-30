#!/usr/bin/env python3
"""
Audit spellbook completion from arena trace files.

Parses game trace files to count spellbooks earned by each faction.
Tests on single game first, then expands to full corpus.
"""

import os
import re
import sys
from collections import defaultdict

def parse_trace_file(filepath):
    """
    Parse a single trace file and extract:
    - Brain faction (from filename or metadata)
    - Spellbooks earned by each faction
    - Final doom by faction
    - Game result

    Returns: dict with game metadata
    """
    result = {
        'file': os.path.basename(filepath),
        'brain_faction': None,
        'spellbooks': {'GC': 0, 'CC': 0, 'YS': 0, 'BG': 0},
        'doom': {'GC': 0, 'CC': 0, 'YS': 0, 'BG': 0},
        'winner': None,
        'parse_success': False,
        'score': 0.0
    }

    # Extract brain faction from filename: arena-R39-iter11-gc-game1.txt
    filename = os.path.basename(filepath)
    match = re.search(r'-(gc|cc|ys|bg)-', filename.lower())
    if match:
        result['brain_faction'] = match.group(1).upper()

    try:
        with open(filepath, 'r') as f:
            content = f.read()
            lines = content.split('\n')

        # Parse spellbook actions from action log
        # Format: SpellbookAction(FACTION, SpellbookName, ...)
        for line in lines:
            sb_match = re.search(r'SpellbookAction\((GC|CC|YS|BG),', line)
            if sb_match:
                faction = sb_match.group(1)
                result['spellbooks'][faction] += 1

        # Parse ALL_DOOM line at end
        # Format: ALL_DOOM=YS=58 CC=40 GC=21 BG=1
        for line in lines:
            if line.startswith('ALL_DOOM='):
                doom_str = line.replace('ALL_DOOM=', '')
                # Parse each faction's doom
                for part in doom_str.split():
                    if '=' in part:
                        faction, doom = part.split('=')
                        result['doom'][faction] = int(doom)

        # Parse winner from HTML log
        # Format: <div class='p'><span class='ys inline-block'>Yellow Sign</span> won</div>
        winner_match = re.search(r'<span class=\'(\w+) inline-block\'>.*?</span> won', content)
        if winner_match:
            faction_code = winner_match.group(1).upper()
            result['winner'] = faction_code

        # Parse final score
        # Format: FINAL_SCORE=0.0012449999999999983
        score_match = re.search(r'FINAL_SCORE=([\d.]+)', content)
        if score_match:
            result['score'] = float(score_match.group(1))

        result['parse_success'] = True

    except Exception as e:
        print(f"Error parsing {filepath}: {e}")
        result['parse_success'] = False

    return result


def find_test_game():
    """Find a single completed arena game trace for testing."""
    traces_dir = '/Users/gremus/cthulhu-wars-mcts-prototype/arena-traces'

    for filename in os.listdir(traces_dir):
        if filename.startswith('arena-') and filename.endswith('.txt') and 'KILLED' not in filename:
            return os.path.join(traces_dir, filename)

    return None


def audit_all_traces():
    """Audit all trace files and aggregate statistics."""
    traces_dir = '/Users/gremus/cthulhu-wars-mcts-prototype/arena-traces'

    stats = {
        'total_games': 0,
        'parsed_games': 0,
        'brain_sb_counts': defaultdict(int),  # count of games with N spellbooks
        'bot_sb_counts': defaultdict(int),
        'brain_total_sbs': 0,
        'bot_total_sbs': 0,
        'by_faction': defaultdict(lambda: {'games': 0, 'brain_sbs': 0, 'total_sbs': 0})
    }

    games_with_brain_sbs = []

    for filename in os.listdir(traces_dir):
        if not filename.startswith('arena-') or not filename.endswith('.txt'):
            continue
        if 'KILLED' in filename:
            continue

        stats['total_games'] += 1
        filepath = os.path.join(traces_dir, filename)
        game = parse_trace_file(filepath)

        if not game['parse_success']:
            continue

        stats['parsed_games'] += 1

        brain_faction = game['brain_faction']
        if brain_faction:
            brain_sbs = game['spellbooks'][brain_faction]
            stats['brain_sb_counts'][brain_sbs] += 1
            stats['brain_total_sbs'] += brain_sbs

            # Track faction stats
            stats['by_faction'][brain_faction]['games'] += 1
            stats['by_faction'][brain_faction]['brain_sbs'] += brain_sbs

            # Count bot spellbooks
            for faction, count in game['spellbooks'].items():
                if faction != brain_faction:
                    stats['bot_total_sbs'] += count
                stats['by_faction'][faction]['total_sbs'] += count

            if brain_sbs > 0:
                games_with_brain_sbs.append({
                    'file': filename,
                    'faction': brain_faction,
                    'sbs': brain_sbs,
                    'doom': game['doom'][brain_faction]
                })

    return stats, games_with_brain_sbs


if __name__ == '__main__':
    if len(sys.argv) > 1 and sys.argv[1] == '--test':
        # Test mode: parse single game
        test_file = find_test_game()
        if test_file:
            print(f"Testing on: {test_file}")
            print()
            result = parse_trace_file(test_file)
            print(f"Brain faction: {result['brain_faction']}")
            print(f"Spellbooks: {result['spellbooks']}")
            print(f"Doom: {result['doom']}")
            print(f"Winner: {result['winner']}")
            print(f"Parse success: {result['parse_success']}")
        else:
            print("No test game found")
    else:
        # Full audit
        print("Auditing all arena traces for spellbook completion...")
        print()

        stats, games_with_sbs = audit_all_traces()

        print(f"Total games: {stats['total_games']}")
        print(f"Successfully parsed: {stats['parsed_games']}")
        print()

        print("BRAIN SPELLBOOK DISTRIBUTION:")
        for sb_count in sorted(stats['brain_sb_counts'].keys()):
            games = stats['brain_sb_counts'][sb_count]
            pct = 100 * games / stats['parsed_games'] if stats['parsed_games'] > 0 else 0
            print(f"  {sb_count} SBs: {games} games ({pct:.1f}%)")

        print()
        print(f"Total brain spellbooks earned: {stats['brain_total_sbs']}")
        print(f"Total bot spellbooks earned: {stats['bot_total_sbs']}")

        avg_brain = stats['brain_total_sbs'] / stats['parsed_games'] if stats['parsed_games'] > 0 else 0
        avg_bot = stats['bot_total_sbs'] / (3 * stats['parsed_games']) if stats['parsed_games'] > 0 else 0
        print(f"Avg brain SBs/game: {avg_brain:.3f}")
        print(f"Avg bot SBs/game (per bot): {avg_bot:.3f}")

        print()
        print("BY FACTION (when brain is that faction):")
        for faction in ['GC', 'CC', 'YS', 'BG']:
            f_stats = stats['by_faction'][faction]
            if f_stats['games'] > 0:
                avg = f_stats['brain_sbs'] / f_stats['games']
                print(f"  {faction}: {f_stats['games']} games, {f_stats['brain_sbs']} total SBs, {avg:.3f} avg")

        if games_with_sbs:
            print()
            print(f"GAMES WHERE BRAIN EARNED SPELLBOOKS ({len(games_with_sbs)} games):")
            for g in games_with_sbs[:20]:  # Show first 20
                print(f"  {g['file']}: {g['faction']} earned {g['sbs']} SBs, {g['doom']} doom")
            if len(games_with_sbs) > 20:
                print(f"  ... and {len(games_with_sbs) - 20} more")
        else:
            print()
            print("*** CONFIRMED: Brain earned ZERO spellbooks across all parsed games ***")
