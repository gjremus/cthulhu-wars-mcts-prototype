# TT Wins Search - Complete Summary

**Date:** 2026-10-12  
**Objective:** Find completed TT games on CWO server for R41 training corpus

## Results

**Found:** 7 TT wins across all 3 tribes (Leng, Tsang, Sarkomand)

## Process

### 1. Server Access
```bash
SSH_KEY="/path/to/oracle_cw_ed25519"
scp -i "$SSH_KEY" oracle-cw-server@34.27.40.209:/opt/cwo/data/cwo.script /tmp/
```

Downloaded 19 MB HSQLDB database containing 373 total games.

### 2. Database Parsing

Created Python scripts to parse HSQLDB format:
- Database structure: `INSERT INTO "Logs" VALUES(game_id, action_num, 'faction', 'action')`
- Key patterns:
  - Tribe selection: `TTChooseTribeAction(TT, Tribe[Leng|Tsang|Sarkomand])`
  - Spellbooks: `SpellbookAction(TT, <spellbook_name>, ...)`
  - Win condition: 6 spellbooks AND (sole winner OR tied for most)

### 3. Results by Tribe

| Tribe | Total Games | Wins | Win Rate |
|-------|-------------|------|----------|
| Leng | 12 | 2 | 17% |
| Tsang | 12 | 3 | 25% |
| Sarkomand | 8 | 2 | 25% |
| **Total** | **32** | **7** | **22%** |

### 4. Exported Games

All 7 games exported to `bot-corpus-R41/user-wins/`:

1. **Game 480** (TT-Leng)
   - 1469 actions
   - 3-player: TT vs SL/YS
   - TT: 6 SBs (Hierophants, TerrorSB, Soulless, SurpriseSB, DarkRituals, Fulmination)
   - Winner: TT (YS=5 SBs, SL=4 SBs)

2. **Game 791** (TT-Leng)
   - 1845 actions
   - 4-player: TT vs GC/BB/FBE (all human)
   - TT: 6 SBs (Hierophants, SurpriseSB, TerrorSB, DarkRituals, Fulmination, Soulless)
   - Winner: 4-way tie at 6 spellbooks

3. **Game 483** (TT-Sarkomand)
   - 1189 actions
   - 6 spellbooks

4. **Game 486** (TT-Tsang)
   - 1220 actions
   - 6 spellbooks

5. **Game 489** (TT-Tsang)
   - 1840 actions
   - 6 spellbooks

6. **Game 512** (TT-Sarkomand)
   - 2054 actions (longest game)
   - 6 spellbooks

7. **Game 707** (TT-Tsang)
   - 1203 actions
   - 6 spellbooks

**Rejected:**
- Game 797 (TT-Leng): TT got 6 SBs but FB won with 7 SBs - NOT a win

### 5. Training Corpus Integration

**File format:** TSV (tab-separated values)
```
action_num \t faction \t action
```

**Location:** `bot-corpus-R41/user-wins/tt-[tribe]-win-[NNN].trace`

**Training weight:** 100x (Tier 1 user gameplay)

**Tribes included:** All 3 TT tribes
- Rationale: Each tribe shares 3 of 6 spellbooks with the others
- Strategic patterns overlap significantly
- Total games (7) still small relative to bot corpus (110k)

## Scripts Created

Located in `/tmp/`:

1. **extract-tt-leng-wins-v3.py**
   - Parses cwo.script database
   - Identifies TT games by tribe
   - Counts spellbooks per faction
   - Determines winners

2. **export-all-tt-wins.py**
   - Extracts full game logs for winning games
   - Exports as .trace files
   - TSV format compatible with PolicyRun

## Database Statistics

- **Total games:** 373
- **Total log entries:** 275,779
- **Average actions per game:** 739
- **TT games:** 32 (8.6% of all games)
- **TT win rate:** 22% (7/32)

## Next Steps

1. ✅ User TT wins corpus: COMPLETE (7 games, 451 KB)
2. ⏳ Bot corpus generation: 110k games (10k wins × 11 factions)
3. ⏳ R41 launch: TT-Leng brain with combined training corpus

## Admin Token Location

Token stored at:
```
/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Maps/Library at Celaeno/Server Deployment/owner-admin-token.txt
```

For future queries to server admin API (though SSH to database proved more reliable).
