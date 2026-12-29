## 2026-12-29 - Books worth more each time, interim Elder Sign goals, placement needs all 6 (owner approved)

A win needs all 6 spellbooks. In 202 training games TT met "Own 3+ Elder Signs" in 22% and "Earn an Elder Sign"
in 50%, and got all 6 books in 4 of 48 full-strength arena games.

| Score | Before | After |
|---|---|---|
| End of game, books 1-6 (doom) | 8, 8, 8, 8, 12, 16 | 4, 6, 8, 10, 14, 18 (total still 60) |
| Move by move, books 1-6 (points of 100) | 5.5 each | 2, 3, 4, 6, 8, 10 (total still 33) |
| End of game, TT Elder Signs 1-3 (doom) | 1.66 each | 1.66 plus 1, 6, 2 = 2.66, 7.66, 3.66; later signs 1.66 |
| Move by move, TT Elder Signs held 1-3 | nothing | 1, 6, 2 doom until "Own 3+" is met, then the credit stays |
| Placement bonus (0.1 per place) | every non-winner | only with all 6 books |

The owner asked for sign values that fit the model. In 330 training games the win rate was 9% overall, 20% once TT
held 1 sign, 34% from 2 and 51% from 3. That makes the signs worth about 6.7, 8.5 and 10.4 doom move by move. The 1st
and 3rd already pay a book, the 2nd pays nothing, so the extras fill the gaps. Strong games also earn more signs, so
the 2nd is held below its measured value.

Other factions keep 1.66 per sign and have no interim goals. The book values and the placement rule apply to all.
Code: `mcts-src/FactionScoring.scala`, one place for faction-specific goals. Test: `runMain cws.ScoringTest`.

## 2026-08-14 - New Gate Rewards

### Overview
Two new gate-focused rewards were added to enhance the brain's gate-control strategy.

### New Rewards

**r:buildGate (0.2 weight, BEHAVIOR)**
- Rewards building and controlling a new gate
- Capped at 3 controlled gates to prevent over-focus
- Encourages early gate expansion without runaway accumulation

**r:EndAPGates (0.8 weight, RESULT)**
- Rewards holding gates during the doom phase (end-of-action-point observations)
- No upper cap; rewards consistent gate maintenance
- Higher weight (0.8) emphasizes gate control as a key endgame strategy

### Implementation
Both rewards were implemented in `Shaping.scala` (located in both `mcts-src/` and `brain-web/` directories).

### Dashboard Changes
- **Breakdown display format**: Changed to show `name: count = 0.XXX` format for clearer reward contribution visualization
- **Doom ranking extraction**: Added extraction of doom rankings from trace files for comparative analysis
- **Placement calculation**: Added calculation of final placement from trace data
- **Winner column**: Fixed to distinguish Learning vs Champion outcomes
- **Sort order**: Corrected to DESCENDING by run then iteration for chronological review
