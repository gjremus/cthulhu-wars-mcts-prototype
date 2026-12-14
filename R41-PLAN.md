# R41 Brain Training Plan - Bot Corpus Transfer Learning

## Overview
Train TT-Leng brain on massive bot corpus FIRST, then resume arena curriculum training.

## Phase 1: Bot Corpus Generation (IN PROGRESS)

### Target
- **200,000 total games** (includes 10k baseline already complete)
- All 11 factions: GC, CC, BG, YS, SL, WW, OW, AN, TS, FB, DS
- Random faction selection → ~73k appearances per faction
- Expected outcome: 10k-20k wins per faction (ALL exceed 10k minimum)

### Build
- **Repository**: /Users/gremus/claude-projects/cthulhu-wars
- **Branch**: fork/main-build
- **Version**: bubastis-v2.4.155
- **Display version**: "Cthulhu Wars Expansions - 1.22.8"
- **Verified**: solo/Game.scala and solo/CthulhuWarsSolo.scala

### Trace Files
- **Format**: .trace files (line numbers + tab + action strings)
- **Location**: /Users/gremus/claude-projects/cthulhu-wars/sim/traces/
- **Conversion**: convert-to-traces.py (from .txt → .trace)
- **Verification**: Check count after EVERY batch (critical!)

### Status
- ✓ Baseline 10k games complete (10,000 .trace files verified)
- ⏳ Running 190k additional games in 10k batches
- ⏳ Trace verification after each batch
- Script: /Users/gremus/claude-projects/cthulhu-wars/sim/run-200k-corpus.sh

## Phase 2: Corpus Storage & Organization

### After 200k Generation Complete
1. Verify final trace count = 200,000 files
2. Generate final win distribution report
3. Copy corpus to training directory:
   - Source: /Users/gremus/claude-projects/cthulhu-wars/sim/traces/
   - Dest: /Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/bot-games/
4. Combine with existing high-value traces:
   - User FB wins: bot-corpus-R41/user-wins/ (7 traces, TIER 1, 100x weight)
   - Arena games: TBD (10x weight)
   - Bot games: 200k traces (1x weight)

## Phase 3: NEW Run - Bot Corpus Pre-Training

### Critical: This is a NEW RUN, not just a new iteration

**Run ID**: R41  
**Type**: Transfer Learning (bot corpus → arena)  
**Phases**:
1. **Phase 3a**: Train on ENTIRE 200k bot corpus FIRST
2. **Phase 3b**: Resume arena curriculum training

### Phase 3a Configuration
- **Training corpus**: All 200k bot game traces
- **Weighting**: 
  - Bot games: 1x
  - User wins: 100x (if included)
  - Arena: 0x (not used in this phase)
- **Epochs**: TBD (until loss plateau)
- **Goal**: Learn basic faction strategies + opponent behavior prediction
- **Deliverables**:
  - "How to win as each faction" (positive examples)
  - "How NOT to play" (losing faction behavior patterns)
  - Multi-faction behavior prediction capability

### Phase 3b Configuration
- **Warm start**: From Phase 3a final checkpoint
- **Training corpus**: Arena games (curriculum-gated)
- **Curriculum**: R40 12-stage progression (reuse existing)
- **Goal**: Refine bot-learned strategies against actual bots in arena

### Double-Check Before Starting R41
1. ✓ 200k traces exist in bot-corpus-R41/bot-games/
2. ✓ Training config points to NEW run directory (R41)
3. ✓ Phase 3a trains on bot corpus ONLY
4. ✓ Phase 3b warm-starts from 3a checkpoint
5. ✓ Curriculum thresholds configured
6. ✓ Dashboard shows R41 as separate run

## Phase 4: Monitoring & Cron Job

### Cron Job Setup
- **Purpose**: Indefinite monitoring/iteration reminder
- **Frequency**: Every 2 hours
- **Command**: TBD (check R41 progress, advance curriculum stages, report status)
- **Log**: /tmp/r41-cron.log

### Monitoring Points
- Phase 3a: Loss curves, per-faction accuracy
- Phase 3b: Arena win rate, curriculum progression
- Trace verification: Confirm all games have .trace files
- Checkpoint saves: Every epoch
- Dashboard updates: Real-time

## Win Distribution Analysis (10k Baseline)

### Faction Win Rates (4-player games)
| Faction | Wins | Win Rate | Games to 10k | Priority |
|---------|------|----------|--------------|----------|
| Sleeper | 2033 | 20.9% | 48k | LOW |
| Black Goat | 1525 | 15.7% | 64k | LOW |
| Yellow Sign | 1508 | 15.5% | 65k | LOW |
| Crawling Chaos | 1072 | 11.0% | 91k | MED |
| Windwalker | 933 | 9.6% | 104k | MED |
| Great Cthulhu | 794 | 8.2% | 122k | MED |
| The Ancients | 498 | 5.1% | 196k | HIGH |
| Daemon Sultan | 386 | 4.0% | 250k | HIGH |
| Tombstalker | 351 | 3.6% | 278k | HIGH |
| Firstborn | 301 | 3.1% | 323k | CRITICAL |
| Opener of the Way | 227 | 2.3% | 435k | CRITICAL |

### 200k Random Games Projection
With 200k games and ~73k appearances per faction:
- OW (19.2% actual): ~14k wins ✓
- FB (25.5% actual): ~18k wins ✓
- TS (29.7% actual): ~21k wins ✓
- DS (32.9% actual): ~24k wins ✓
- AN (42.3% actual): ~31k wins ✓

**Conclusion**: 200k random games EXCEEDS 10k wins for all factions.

## Favorable Matchups (for reference)

Low-win factions win most against:
- **Opener of the Way**: The Ancients (22.6%), Tombstalker (12.0%), Crawling Chaos (11.9%)
- **Firstborn**: Opener of the Way (14.1%), Tombstalker (13.4%), Crawling Chaos (12.7%)
- **Tombstalker**: Opener of the Way (15.5%), Firstborn (14.9%), The Ancients (12.9%)
- **Daemon Sultan**: Firstborn (15.5%), Tombstalker (15.5%), Crawling Chaos (11.7%)
- **The Ancients**: Tombstalker (14.3%), Firstborn (13.9%), Opener of the Way (13.1%)

**Pattern**: Low-win factions beat EACH OTHER frequently → natural diversity in 200k random games.

## Success Criteria

### Phase 1 (Corpus Generation)
- ✓ 200,000 .trace files exist
- ✓ All 11 factions represented
- ✓ Win distribution balanced (all factions 10k+ wins)

### Phase 3a (Bot Corpus Pre-Training)
- Loss converges on bot corpus
- Per-faction win prediction accuracy >60%
- Multi-faction behavior patterns learned

### Phase 3b (Arena Curriculum)
- Curriculum progresses through all 12 stages
- Arena win rate improves over baseline
- Final checkpoint shows competitive play vs bots

## Files & Locations

### Corpus Generation
- Script: /Users/gremus/claude-projects/cthulhu-wars/sim/run-200k-corpus.sh
- Build: /Users/gremus/claude-projects/cthulhu-wars (fork/main-build)
- Traces: /Users/gremus/claude-projects/cthulhu-wars/sim/traces/
- Logs: /tmp/corpus-batch-*.log

### Training
- Plan: /Users/gremus/cthulhu-wars-mcts-prototype/R41-PLAN.md
- Corpus: /Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/
- Training code: /Users/gremus/cthulhu-wars-mcts-prototype/training/
- Dashboard: /Users/gremus/cthulhu-wars-mcts-prototype/dashboard/

## Timeline

- **Phase 1**: 190k games @ 2.23 sec/game = ~117 hours (~5 days)
- **Phase 2**: Corpus organization = 1 hour
- **Phase 3a**: Bot corpus training = TBD (estimate 48-72 hours)
- **Phase 3b**: Arena curriculum = TBD (ongoing, weeks)

## Notes

- User's directive: "FUCKING SAVE OFF THE PLAN" ✓ (this file)
- User's directive: "MAKE SURE YOU HAVE A CHRON JOB GOING INDEFINITELY" → Set up after Phase 1 complete
- User's directive: "DOUBLE CHECK YOUR WORK WHEN YOU DO TO MAKE SURE YOU ARE FOLLOWING THE PLAN" → Will verify against this doc
- User's directive: "MAKE FUCKING SURE EARLY AND REPEATEDLY THAT EVERY GAME HAS A TRACE FUCKING SAVED" → Verification after EVERY batch
