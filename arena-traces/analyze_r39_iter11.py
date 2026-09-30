#!/usr/bin/env python3
"""Analyze R39 iter 11 arena traces for score patterns."""

import re
from pathlib import Path
from collections import defaultdict

def parse_breakdown(breakdown_str):
    """Parse breakdown string into dict of components."""
    components = {}
    # Match patterns like "key=+0.040" or "p:key=-0.020"
    pattern = r'([a-zA-Z0-9_:]+)=([\+\-]?\d+\.\d+)'
    for match in re.finditer(pattern, breakdown_str):
        key = match.group(1)
        value = float(match.group(2))
        components[key] = value
    return components

def parse_file(filepath):
    """Parse a single all-games file."""
    games = []
    with open(filepath) as f:
        for line in f:
            parts = line.strip().split()
            if not parts:
                continue

            # Extract key fields
            game_num = int(parts[0].split('=')[1])
            doom = int(parts[1].split('=')[1])
            score = float(parts[2].split('=')[1])
            leader_doom = int(parts[4].split('=')[1])

            # Extract breakdown
            breakdown_start = line.index('breakdown=[') + 11
            breakdown_end = line.rindex(']')
            breakdown_str = line[breakdown_start:breakdown_end]
            components = parse_breakdown(breakdown_str)

            games.append({
                'game': game_num,
                'doom': doom,
                'score': score,
                'leader_doom': leader_doom,
                'components': components
            })

    return games

def main():
    base_dir = Path('/Users/gremus/cthulhu-wars-mcts-prototype/arena-traces')
    factions = ['bg', 'cc', 'gc', 'ys']

    all_games = []
    for faction in factions:
        filepath = base_dir / f'arena-R39-iter11-{faction}-all-games.txt'
        games = parse_file(filepath)
        for g in games:
            g['faction'] = faction.upper()
        all_games.extend(games)

    print(f"Total games analyzed: {len(all_games)}")
    print(f"Mean score: {sum(g['score'] for g in all_games) / len(all_games):.4f}")
    print()

    # Score distribution
    score_bins = [0, 0.05, 0.10, 0.15, 0.20, 0.25, 0.30, 0.40, 1.0]
    bin_counts = defaultdict(int)
    for g in all_games:
        for i in range(len(score_bins) - 1):
            if score_bins[i] <= g['score'] < score_bins[i+1]:
                bin_counts[f"{score_bins[i]:.2f}-{score_bins[i+1]:.2f}"] += 1
                break

    print("Score distribution:")
    for bin_label in [f"{score_bins[i]:.2f}-{score_bins[i+1]:.2f}" for i in range(len(score_bins)-1)]:
        count = bin_counts[bin_label]
        pct = 100 * count / len(all_games)
        print(f"  {bin_label}: {count:4d} ({pct:5.1f}%)")
    print()

    # Low score analysis (< 0.15)
    low_score_games = [g for g in all_games if g['score'] < 0.15]
    print(f"Games with score < 0.15: {len(low_score_games)} ({100*len(low_score_games)/len(all_games):.1f}%)")

    # Average doom for low vs high scores
    low_doom_avg = sum(g['doom'] for g in low_score_games) / len(low_score_games)
    high_score_games = [g for g in all_games if g['score'] >= 0.15]
    high_doom_avg = sum(g['doom'] for g in high_score_games) / len(high_score_games)
    print(f"  Avg doom (score < 0.15): {low_doom_avg:.2f}")
    print(f"  Avg doom (score >= 0.15): {high_doom_avg:.2f}")
    print()

    # Penalty analysis
    penalty_keys = [k for k in all_games[0]['components'].keys() if k.startswith('p:')]
    print("Penalty component averages:")
    print("  Low score (<0.15) vs High score (>=0.15):")
    for key in penalty_keys:
        low_avg = sum(g['components'].get(key, 0) for g in low_score_games) / len(low_score_games)
        high_avg = sum(g['components'].get(key, 0) for g in high_score_games) / len(high_score_games)
        diff = low_avg - high_avg
        print(f"    {key:20s}: {low_avg:7.4f} vs {high_avg:7.4f} (diff: {diff:+.4f})")
    print()

    # Reward component averages
    reward_keys = ['doomEarned', 'r:EndAPGates', 'spellbooks', 'ritualValue',
                   'elderSigns', 'gateTaken', 'b:captureEnemy']
    print("Key reward component averages:")
    print("  Low score (<0.15) vs High score (>=0.15):")
    for key in reward_keys:
        all_vals = [g['components'].get(key, 0) for g in all_games]
        if max(all_vals) > 0:  # Only show if component is used
            low_avg = sum(g['components'].get(key, 0) for g in low_score_games) / len(low_score_games)
            high_avg = sum(g['components'].get(key, 0) for g in high_score_games) / len(high_score_games)
            diff = low_avg - high_avg
            print(f"    {key:20s}: {low_avg:7.4f} vs {high_avg:7.4f} (diff: {diff:+.4f})")
    print()

    # Catastrophic drops analysis
    # Since we only have final scores, look at games where penalties > rewards
    print("Catastrophic penalty games (total penalties > 0.03):")
    catastrophic = []
    for g in all_games:
        total_penalty = sum(v for k, v in g['components'].items() if k.startswith('p:'))
        if total_penalty < -0.03:
            catastrophic.append((g['game'], g['faction'], g['doom'], g['score'], total_penalty))

    catastrophic.sort(key=lambda x: x[4])  # sort by penalty magnitude
    print(f"  Found {len(catastrophic)} games with penalties < -0.03:")
    for game, faction, doom, score, penalty in catastrophic[:10]:
        print(f"    Game {game:3d} ({faction}): doom={doom:2d} score={score:.3f} total_penalty={penalty:.4f}")
    print()

    # Doom vs score correlation
    doom_bins = [(0, 5), (6, 10), (11, 15), (16, 20), (21, 30)]
    print("Doom vs score correlation:")
    for low, high in doom_bins:
        bin_games = [g for g in all_games if low <= g['doom'] <= high]
        if bin_games:
            avg_score = sum(g['score'] for g in bin_games) / len(bin_games)
            print(f"  Doom {low:2d}-{high:2d}: n={len(bin_games):3d}  avg_score={avg_score:.4f}")

if __name__ == '__main__':
    main()
