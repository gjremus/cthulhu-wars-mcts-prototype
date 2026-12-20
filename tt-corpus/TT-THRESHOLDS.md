# Tcho-Tcho progress curves and early-termination thresholds

Computed from the human TT corpus replayed on the harness engine:
`sbt "runMain cws.CorpusCurves ../tt-corpus TT"` → `tt-progress-curves.tsv`.
`est_ap` = actions / 32, the same estimate `EarlyTermination` uses. `shaping` = TT's
`Trajectory.score` (0–1), the quantity the kill threshold is compared against.

## Shaping score of games worth keeping (wins + strong losses)

| est. AP | games | min | p10 | median | weak losses (median) |
|---:|---:|---:|---:|---:|---:|
| 5 | 14 | 0.010 | 0.011 | 0.036 | 0.050 |
| 10 | 14 | 0.053 | 0.084 | 0.189 | 0.057 |
| 15 | 13 | 0.081 | 0.148 | 0.268 | 0.131 |
| 20 | 12 | 0.087 | 0.215 | 0.407 | 0.349 |
| 25 | 11 | 0.245 | 0.394 | 0.436 | 0.352 |
| 30 | 11 | 0.249 | 0.396 | 0.562 | 0.352 |
| 35 | 10 | 0.433 | 0.540 | 0.600 | 0.564 |
| 40 | 9 | 0.435 | 0.435 | 0.623 | 0.560 |

## TT wins: state at the end of each round (median [min–max])

| round | doom | spellbooks |
|---:|---|---|
| 2 | 2 [0–4] | 2 [1–4] |
| 3 | 6 [2–9] | 4 [2–5] |
| 4 | 13.5 [7–17] | 5 [4–6] |
| 5 | 23 [14–34] | 6 [4–6] |

Final: wins average about 34 doom with all 6 spellbooks (see `summary.json`).

## Recommendation
The shaping score starts very low for every TT game: 0.01 at AP 5, even in games TT won.
A threshold that applies from AP 5, as the base-4 setup does, would kill good TT games. For Run 1:

    CW_KILL_MIN_AP=20  CW_MIN_SCORE_TT=0.08

This kills only a game still below the worst kept game at AP 20 (0.087). Revisit with
self-play data. 14 games is a thin basis, so if in doubt leave kills off (`CW_MIN_SCORE_TT=0`).
Curriculum targets for TT: about 6 doom and 4 spellbooks by the end of round 3, about 13 and 5
by round 4.
