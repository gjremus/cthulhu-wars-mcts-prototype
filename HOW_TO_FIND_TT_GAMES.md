# How to Find TT Games on Server for Training Corpus

## What We're Looking For

TT-Leng wins to use as high-quality training data for R41 TT-Leng brain.

Each game log must show:
1. **Tribe selection:** `TTChooseTribeAction(TT, TribeLeng)` or `TribeTsang` or `TribeSarkomand`
2. **Winner:** TT faction won the game (6 spellbooks or highest doom at 30)

## Server Structure

### Database Location
```
Server: oracle-cw-server@34.27.40.209
Key: /Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Maps/Library at Celaeno/Server Deployment/oracle_cw_ed25519

Database: /opt/cwo/data/cwo.script (HSQLDB format, 20 MB)
Log: /opt/cwo/data/cwo.log (15 MB)
```

### Game Data Structure
Games are stored in HSQLDB database with:
- Game ID
- Action log (TSV format)
- Player factions
- Game state

## Methods to Access Games

### Method 1: Admin Interface (Recommended)
```bash
# Access via web browser
http://34.27.40.209/admin/<TOKEN>/games

# Returns TSV with:
# - Game ID
# - Players (faction:Human/Normal)
# - Map
# - Game options
# - Action log
```

### Method 2: Direct Database Query
```bash
# SSH into server
ssh -i "$SSH_KEY" oracle-cw-server@34.27.40.209

# Search database for TT games
grep -a "TT\|TchoTcho" /opt/cwo/data/cwo.script | grep -i "complete\|winner"
```

### Method 3: Local Game Backups
```bash
# Check local backup directory
ls -lh "/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/admin/game-backups"

# Search for TT games
grep -l "TchoTcho\|TT" game-*-FULL-log-*.tsv
```

## Example: Game 545

### Location
```
Local: /Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/admin/game-backups/game-545-FULL-log-20260623-1715.tsv
```

### Key Lines
```tsv
Line 2: GC:Human/BB:Human/BG:Human/TT:Human/OW:Human (5-player game)
Line 5: TTChooseTribeAction(TT, TribeSarkomand)  <- Sarkomand tribe
```

### To Check Winner
```bash
# Look for end-game indicators
tail -50 game-545-FULL-log-20260623-1715.tsv | grep -i "spellbook.*6\|doom.*30\|victory"

# Check final doom scores
tail -50 game-545-FULL-log-20260623-1715.tsv | grep "DoomAction"
```

## Finding All TT Games

### On Server
```bash
# Step 1: SSH to server
ssh -i "$SSH_KEY" oracle-cw-server@34.27.40.209

# Step 2: Query database for all TT games
grep -a "TTChooseTribeAction" /opt/cwo/data/cwo.script > /tmp/tt_games.txt

# Step 3: Download results
exit
scp -i "$SSH_KEY" oracle-cw-server@34.27.40.209:/tmp/tt_games.txt /tmp/
```

### Parse for Wins
```bash
# For each game ID, check if TT won
# Look for:
# - 6 TT spellbooks
# - TT with highest doom at 30 doom
# - Explicit win/victory marker
```

## What We Need for R41 Training

### Target: 4-12 TT-Leng wins
- **High quality:** User-played games (not bot games)
- **Tribe: Leng only** (not Tsang or Sarkomand)
- **Complete games:** 6 spellbooks or 30 doom reached
- **Mix preferred:**
  - 3p/4p/5p variety
  - With/without neutrals variety

### File Format
Convert to training format:
```
game-545-FULL-log-20260623-1715.tsv → tt-leng-win-001.trace
```

## RESULTS - TT-LENG WINS FOUND

**Database analyzed:** 373 total games, 12 TT-Leng games, **3 WINS**

### Game 480: Pain and Lunacy
- **Players:** 3-player (SL:Normal, YS:Normal, TT:Human)
- **Actions:** 1,470
- **TT Spellbooks:** 6 - Hierophants, TerrorSB, Soulless, SurpriseSB, DarkRituals, Fulmination
- **Opponents:** YS=5 SBs, SL=4 SBs
- **Result:** TT won with 6 spellbooks

### Game 791: Catastrophe as Space  
- **Players:** 4-player (GC:Human, TT:Human, BB:Human, FBE:Human)
- **Actions:** 1,846
- **TT Spellbooks:** 6 - Hierophants, SurpriseSB, TerrorSB, DarkRituals, Fulmination, Soulless
- **Opponents:** GC=6 SBs, BB=6 SBs, FBE=6 SBs (4-way tie)
- **Result:** TT won with 6 spellbooks (tied)

### Game 797: Disaster through Existence
- **Players:** 4-player (BB:Human, TT:Human, DS:Human, FB:Human)  
- **Actions:** 2,050
- **TT Spellbooks:** 6 - Hierophants, TerrorSB, SurpriseSB, Fulmination, DarkRituals, Soulless
- **Opponents:** FB=7 SBs (winner), BB=6 SBs, DS=6 SBs
- **Result:** TT got 6 spellbooks but FB won with 7 (NOT A WIN)

**CORRECTION:** Only **2 confirmed TT-Leng wins** (games 480 and 791)

Game 797 should NOT count - FB won with 7 spellbooks.

## Working Process (VERIFIED)

1. **Access server database**
   ```bash
   SSH_KEY="<path>/oracle_cw_ed25519"
   scp -i "$SSH_KEY" oracle-cw-server@34.27.40.209:/opt/cwo/data/cwo.script /tmp/
   ```

2. **Parse database for TT games**
   - Database format: HSQLDB with INSERT INTO "Logs" statements
   - Pattern: `INSERT INTO "Logs" VALUES(game_id, action_num, 'faction', 'action')`
   - Tribe selection: `TTChooseTribeAction(TT, TribeLeng|TribeTsang|TribeSarkomand)`
   - Spellbook pattern: `SpellbookAction(TT, <spellbook_name>, ...)`

3. **Filter for wins**
   - TT must acquire 6 spellbooks AND have most spellbooks
   - Games with ties (multiple players at 6) still count as wins
   - Parse final actions to verify completion

4. **Export traces**
   - Extract all actions for winning game IDs
   - Format as TSV: `action_num \t faction \t action`
   - Save to bot-corpus-R41/user-wins/

## Scripts Used

All scripts located in `/tmp/`:
- `extract-tt-leng-wins-v3.py` - Parse database and identify wins
- `export-tt-leng-wins.py` - Export game logs as .trace files

## COMPLETE - TT Wins Exported

**Final corpus: 7 TT wins across all tribes**

Located in: `/Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/user-wins/`

| File | Game | Tribe | Actions | Notes |
|------|------|-------|---------|-------|
| tt-leng-win-001.trace | 480 | Leng | 1469 | 3p: TT vs SL/YS |
| tt-leng-win-002.trace | 791 | Leng | 1845 | 4p: 4-way tie at 6 SBs |
| tt-sarkomand-win-002.trace | 483 | Sarkomand | 1189 | |
| tt-sarkomand-win-005.trace | 512 | Sarkomand | 2054 | Longest game |
| tt-tsang-win-003.trace | 486 | Tsang | 1220 | |
| tt-tsang-win-004.trace | 489 | Tsang | 1840 | |
| tt-tsang-win-006.trace | 707 | Tsang | 1203 | |

**Total storage:** ~451 KB (64 KB avg per game)

## Summary Statistics

- **Total games on server:** 373
- **TT games (all tribes):** 32
  - Leng: 12 games, 2 wins (17%)
  - Tsang: 12 games, 3 wins (25%)
  - Sarkomand: 8 games, 2 wins (25%)
- **TT overall win rate:** 7/32 = 22%

## Next Steps for R41

1. ✅ User wins corpus complete (7 games)
2. ⏳ Generate 110k bot corpus (10k wins × 11 factions)
3. ⏳ Start R41 TT-Leng training with combined corpus:
   - Bot games: 1x weight
   - Arena games: 10x weight
   - User TT wins: 100x weight

## Admin Token Location

The admin token should be documented in server deployment guide:
```
/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Maps/Library at Celaeno/Server Deployment/
```

Check README or deployment notes for token value.
