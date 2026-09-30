#!/usr/bin/env python3
"""Filter R39 iter 11-13 trace files by 75% rule per faction."""

import os
import re
import glob
from collections import defaultdict

# Find all R39 iter 11-13 trace files >50K
trace_dir = "/Users/gremus/cthulhu-wars-mcts-prototype/arena-traces"
pattern = os.path.join(trace_dir, "arena-R39-iter1[123]-*.txt")

games = []
for fpath in glob.glob(pattern):
    # Check file size
    if os.path.getsize(fpath) < 50000:
        continue

    # Extract iteration and faction from filename
    fname = os.path.basename(fpath)
    match = re.search(r'iter(\d+)-(\w+)-', fname)
    if not match:
        continue

    iter_num = int(match.group(1))
    faction_code = match.group(2)

    # Map faction codes to full names
    fac_map = {'gc': 'GC', 'bg': 'BG', 'ys': 'YS', 'cc': 'CC'}
    faction = fac_map.get(faction_code)
    if not faction:
        continue

    # Read last 50 lines to get score
    try:
        with open(fpath, 'r', encoding='utf-8', errors='ignore') as f:
            lines = f.readlines()
            last_lines = ''.join(lines[-50:])

            # Extract FINAL_SCORE
            score_match = re.search(r'FINAL_SCORE=([\d.]+)', last_lines)
            if not score_match:
                continue

            score = float(score_match.group(1))
            games.append((fpath, faction, iter_num, score))
    except Exception as e:
        print(f"ERROR reading {fpath}: {e}")
        continue

print(f"Found {len(games)} games from iters 11-13")

# Group by faction
by_faction = defaultdict(list)
for fpath, faction, iter_num, score in games:
    by_faction[faction].append((fpath, iter_num, score))

# Apply 75% filtering per faction
filtered = []
for faction, faction_games in by_faction.items():
    scores = [score for (_, _, score) in faction_games]
    best = max(scores)
    threshold = best * 0.75

    kept = [(fpath, iter_num, score) for (fpath, iter_num, score) in faction_games if score >= threshold]
    filtered.extend(kept)

    print(f"{faction}: {len(kept)}/{len(faction_games)} games kept (best={best:.4f}, threshold={threshold:.4f})")

print(f"\nTotal: {len(filtered)}/{len(games)} games ({100.0*len(filtered)/len(games):.1f}%)")

# Break down by iteration
by_iter = defaultdict(int)
for (fpath, iter_num, score) in filtered:
    by_iter[iter_num] += 1

for iter_num in sorted(by_iter.keys()):
    print(f"  iter {iter_num}: {by_iter[iter_num]} games")

# Write corpus list
corpus_dir = "/tmp/training_corpus_iter14_75pct_correct"
os.makedirs(corpus_dir, exist_ok=True)

with open(os.path.join(corpus_dir, "corpus_files.txt"), 'w') as f:
    for (fpath, iter_num, score) in sorted(filtered, key=lambda x: (x[1], x[2]), reverse=True):
        f.write(f"{fpath}\n")

print(f"\nCorpus file list written to {corpus_dir}/corpus_files.txt")
