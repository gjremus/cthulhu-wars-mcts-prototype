# TT Leng spellbook gap: diagnosis (2026-12-23)

36 games (12 setups, each played 3 times; dice differ), brain `checkpoints/Run1tt_stageB`, greedy (no search), TT Leng vs 3 tuned bots, 4 players.
Tool: `cws.FocusArena` (now prints unmet requirements, Elder Sign / ritual counts, and per action
class how many decisions offered it vs how often the brain chose it).

## Result
- Spellbooks at game end: 1:6  2:12  3:13  4:2  5:3  6:0 games.
- Games end at round 6-11 (median 8) when a bot reaches the doom target.

| Requirement | Unmet (of 36) |
|---|---|
| Own 3+ Elder Signs | 36 |
| Earn an Elder Sign | 32 |
| Awaken Ubbo-Sathla | 28 |
| Remove Start Gate | 19 |
| Any GOO killed in battle | 9 |
| Enemy ritual / 15 doom | 0 (comes free from the bots) |

| Action | Decisions where offered | Times chosen |
|---|---|---|
| TTRemoveGateAction | 542 | 17 (17 games) |
| TTAwakenUbboSathlaChooseHPAction | 118 | 9 (8 games) |
| SacrificeHighPriestAction | 160 | 63 |

## Human comparison (11 finished Leng games in tt-corpus)
- Removed start gate: 11/11.  Awakened Ubbo-Sathla: 7/11.  Across all tribes, 14 of 18 finished human TT games reached all 6 spellbooks.

## Reading
- Three of the six requirements (Awaken Ubbo, earn 1 ES, own 3 ES) are chained through Ubbo-Sathla.
  The brain awakens Ubbo in 22% of games (humans 64%), and it spends High Priests on sacrifices
  (63 times) that Ubbo's awakening needs.
- "Remove Start Gate" is a one-time move humans always make; the brain makes it in 47% of games
  although it is offered at ~15 decisions per game. Picking the single most-likely move each time
  under-picks one-shot moves: a move that is the right choice once per game rarely tops any
  single decision.
- Both actions have their own kind slot, and the effect features already show "requirement met",
  so this is a learned-preference gap, not missing inputs.

## Test: requirement rule (2026-12-25)
`CW_REQ_RULE=1` in FocusArena: if a move meets an open requirement (by class for TT's gate and
Ubbo moves, else by the effect look-ahead), take it; while Ubbo-Sathla is unawakened, never
sacrifice TT's last High Priest on the map. Same brain, same 12 setups x 3 (the arena is seeded by CW_SEED, default 7).

| | Baseline | With rule |
|---|---|---|
| All 6 spellbooks | 0/36 | 12/36 |
| Spellbooks 1/2/3/4/5/6 | 6/12/13/2/3/0 | 0/3/6/0/15/12 |
| TT doom avg | 8.4 | 13.6 |
| TT wins | 0 | 1 |
| Ubbo still unawakened | 28 | 9 |
| Start gate not removed | 19 | 0 |
| Fewer than 3 Elder Signs | 36 | 21 |

The rule overrode the brain about 3 times per game. Spellbooks are mostly fixed; doom is now the gap
(winning bots reach 35-40, TT 14-29 in its all-6 games).

## Test: search with the tuned bots as opponents (2026-12-25)
`CW_SEARCH_BOTS=1`: inside the search, opponents move with the real tuned bots, so the tree
branches only on TT's moves. 32 simulations per move, same brain. Setups by CW_SEED 1-8; the
search+rule row includes 17 games run on the PC (seeds 5-6). (Doom averages here are re-parsed;
the earlier table under-read single-digit doom values, e.g. "doom= 7".)

| Config | Games | TT doom avg | All 6 spellbooks | TT wins |
|---|---|---|---|---|
| Greedy | 36 | 11.4 | 0% | 0 |
| Greedy + rule | 36 | 15.4 | 33% | 1 |
| Search vs bots | 35 | 10.9 | 0% | 0 |
| Search vs bots + rule | 52 | 14.9 | 31% | 3 |

At 32 simulations, searching against the real bots adds nothing over greedy play: the value net's
judgment of positions is too weak for the lookahead to help. The rule is the only gain so far.
Search games take ~3 min vs ~10 s greedy.
