# Dashboard Fixes - Iter 15 Recovery
**Date**: 2026-09-22 13:25
**Context**: Post iter-15 training, multiple dashboard fixes requested

## Changes Made

### 1. Dashboard Result Column
**File**: `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/dashboard-static.html`

**Changed** (line ~758):
- **Before**: Showed game TYPE labels ("Best", "Worst", "Top 5%", "Middle")
- **After**: Shows actual game RESULT ("Won", "Lost", "Killed")

**Logic**:
```javascript
const resultLabel = g.result === 'killed' ? 'Killed' :
                   (g.is_win ? 'Won' : 'Lost');
```

### 2. Dashboard Result Filter
**File**: `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/dashboard-static.html`

**Added** (after line 212):
```html
<label style="margin-left:15px;">Result:
    <select id="result-select" onchange="loadGames()">
        <option value="">All</option>
        <option value="won">Won</option>
        <option value="lost">Lost</option>
        <option value="killed">Killed</option>
    </select>
</label>
```

**JavaScript** (line ~710):
```javascript
const result = document.getElementById('result-select').value;
if (result) apiUrl += `&result=${result}`;
```

### 3. Server API Result Filtering
**File**: `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/server.py`

**Added** (after line 1740):
```python
result = qs.get("result", [None])[0]
...
if result:
    if result == "killed":
        all_games = [g for g in all_games if g.get("result") == "killed"]
    elif result == "won":
        all_games = [g for g in all_games if g.get("won") and g.get("result") != "killed"]
    elif result == "lost":
        all_games = [g for g in all_games if not g.get("won") and g.get("result") != "killed"]
```

### 4. Dashboard Server Restart
- Killed old server process (PID 35311)
- Started new server with fixes
- Log: `/tmp/dashboard_server.log`

## KILLED Game Replay Issue

### Current State
- **Iter 15 (R39-final)**: Uses `Arena.evaluateBrainLogged()` which does NOT use early termination
  - All games run to completion or hit decision cap
  - Full action logs ARE saved for all games
  - NO KILLED games generated in this run

- **Previous runs (iter 13-14)**: Used `collectRLArenaGames()` which DOES use early termination
  - KILLED games have minimal traces (345 bytes)
  - Only contain: Brain seat, Result, Doom, Score, Actions taken, AP estimate
  - NO action sequence or HTML logs

### What KILLED Traces Currently Contain
```
Brain seat: YS
Result: KILLED
Doom: 3
Interim Score (0-1): 0.068
Actions taken: 160
Estimated APs: 5
Shaping breakdown: YS=0.07, GC=0.06, BG=0.03, CC=0.02

EARLY TERMINATION REASON:
  Doom too low at AP~5: 3 < 8 (threshold)

This game was killed before completion because it fell below
quality thresholds. Training on hopeless games adds noise.
```

### What Full Traces Contain
```
StartAction
StartingRegionAction(GC, SouthPacific)
[...2800+ action lines...]

<div class='p'>[HTML game log lines]</div>
[...hundreds of log lines...]

FINAL_SCORE=0.2774966666666667
BREAKDOWN=spellbooks=+0.080 doomEarned=+0.055 [...]
ALL_DOOM=BG=53 YS=31 GC=11 CC=4
```

### Fix Required (NOT DONE)
To save full traces for KILLED games:
1. Modify `EarlyTermination.rolloutWithTerminationCheck` to use logged rollout
2. Capture action sequences and HTML logs during rollout
3. Pass these to `EarlyTermination.writeKilledTrace`
4. Write full format (actions + logs + score) instead of summary

**Complexity**: HIGH
- Requires changing core rollout logic
- Must maintain early termination checks while logging
- Only affects code paths that USE early termination (not current iter15)

## Iter 15 Arena Run Status
- **Started**: 2026-09-22 12:54
- **Process**: PID 3623
- **Mode**: iterarena (1 iteration, 4 games per seat = 16 games total)
- **Progress**: YS game 1/4 running as of 13:25
- **Traces**: Full action logs being saved for all games
- **No KILLED games**: This run doesn't use early termination

## Files Modified
1. `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/dashboard-static.html`
2. `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/server.py`

## Testing Required
1. Verify Result column shows "Won"/"Lost"/"Killed" in browser
2. Verify Result filter dropdown filters correctly
3. Test with games from different results
