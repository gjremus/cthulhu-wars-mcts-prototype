# R41 Dashboard & Admin Console Integration

## COMPLETE STATUS

### ✓ WHAT'S DONE (WORKING NOW)

1. **Best Checkpoint Selected**: R39 iter 11 (bestgame=0.614225)
   - Updated in: `/Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/start-phase3a.sh`

2. **Public Dashboard Link**: **https://cwo.freeddns.org/brainadmin/**

3. **Corpus Statistics Tracking**:
   - Script: `update-corpus-stats.py` ✓ CREATED
   - Tracks bot traces (30k/200k currently)
   - Tracks user wins per faction
   - Calculates ETA
   - Outputs: `corpus_stats.json`

4. **Google Drive Submission Processing**:
   - Script: `process-drive-submissions.py` ✓ CREATED
   - Checks: `/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Brain/user-submissions/`
   - Copies new traces to: `/Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/user-wins/`
   - Logs processed files to avoid duplicates

5. **Cron Integration** (runs every 2 hours):
   - Script: `monitor-corpus.sh` ✓ UPDATED
   - Now calls:
     1. `process-drive-submissions.py` (check for new user traces)
     2. `update-corpus-stats.py` (update stats)
     3. `deploy-dashboard.sh` (deploy to public site)

6. **Automatic Deployment**:
   - Script: `deploy-dashboard.sh` ✓ EXISTS
   - Deploys to: **https://cwo.freeddns.org/brainadmin/**
   - SSH key path: `/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Maps/Library at Celaeno/Server Deployment/oracle_cw_ed25519`
   - Host: `oracle-cw-server@34.27.40.209`

---

## 🚧 WHAT NEEDS TO BE ADDED

### 1. Training Corpus Tab in Dashboard

**File**: `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/server.py`

**Location**: Add after the "Progress Charts" tab, before `</div>` closing the tabs container

**HTML to Add**:
```html
<!-- Training Corpus Tab -->
<div id="corpus-tab" class="tab-content" style="display:none;">
    <h2>Training Corpus - R41</h2>

    <!-- Bot Games Section -->
    <div class="metric-card">
        <h3>Bot Game Traces</h3>
        <div style="font-size: 3em; font-weight: bold; color: #4CAF50;" id="corpus-bot-count">
            Loading...
        </div>
        <div style="font-size: 1.2em; margin-top: 10px;">
            <span id="corpus-bot-progress">0%</span> of 200,000
        </div>
        <div style="margin-top: 10px; color: #888;">
            ETA: <span id="corpus-eta">Calculating...</span>
        </div>
    </div>

    <!-- User Wins Section -->
    <div class="metric-card" style="margin-top: 20px;">
        <h3>User-Submitted Wins</h3>
        <div style="font-size: 2em; font-weight: bold; color: #2196F3;" id="corpus-user-total">
            0
        </div>
        <div style="margin-top: 20px;">
            <!-- Faction Breakdown Table -->
            <table style="width: 100%; border-collapse: collapse;">
                <thead>
                    <tr style="background-color: #f0f0f0;">
                        <th style="padding: 10px; text-align: left;">Faction</th>
                        <th style="padding: 10px; text-align: center;" id="corpus-faction-headers">
                            Loading...
                        </th>
                    </tr>
                </thead>
                <tbody>
                    <tr>
                        <td style="padding: 10px; font-weight: bold;">Wins</td>
                        <td style="padding: 10px; text-align: center;" id="corpus-faction-counts">
                            ...
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>

    <div style="margin-top: 20px; padding: 15px; background-color: #f9f9f9; border-left: 4px solid #4CAF50;">
        <strong>Note:</strong> Bot traces are automatically generated. User wins can be submitted via the admin console "Games" section (Submit Trace button).
    </div>
</div>
```

**JavaScript to Add** (in the `<script>` section, add this function):
```javascript
async function loadCorpusStats() {
    try {
        const response = await fetch('/api/corpus-stats');
        const data = await response.json();

        // Update bot traces
        document.getElementById('corpus-bot-count').textContent = data.bot_traces.count.toLocaleString();
        document.getElementById('corpus-bot-progress').textContent = data.bot_traces.percent.toFixed(1) + '%';
        document.getElementById('corpus-eta').textContent = data.bot_traces.eta;

        // Update user wins total
        document.getElementById('corpus-user-total').textContent = data.user_wins.total;

        // Build faction table
        const factions = data.factions;
        const userWins = data.user_wins.by_faction;

        let headers = '';
        let counts = '';

        for (const [code, info] of Object.entries(factions)) {
            headers += `<td style="padding: 10px; text-align: center; font-size: 1.5em;">${info.glyph}</td>`;
            const wins = userWins[code] || 0;
            counts += `<td style="padding: 10px; text-align: center; font-size: 1.2em;">${wins}</td>`;
        }

        document.getElementById('corpus-faction-headers').innerHTML = headers;
        document.getElementById('corpus-faction-counts').innerHTML = counts;

    } catch (err) {
        console.error('Failed to load corpus stats:', err);
        document.getElementById('corpus-bot-count').textContent = 'Error';
        document.getElementById('corpus-user-total').textContent = 'Error';
    }
}

// Call on page load
document.addEventListener('DOMContentLoaded', function() {
    // ... existing code ...
    loadCorpusStats();
});
```

**API Endpoint to Add** (in server.py, add this route):
```python
@app.route('/api/corpus-stats')
def api_corpus_stats():
    """Return training corpus statistics."""
    corpus_stats_file = Path(__file__).parent / 'corpus_stats.json'

    if not corpus_stats_file.exists():
        return jsonify({
            "bot_traces": {"count": 0, "target": 200000, "percent": 0, "eta": "Unknown"},
            "user_wins": {"total": 0, "by_faction": {}},
            "factions": {}
        })

    with open(corpus_stats_file, 'r') as f:
        return jsonify(json.load(f))
```

**Tab Button to Add** (in the tab navigation section):
```html
<button class="tab-btn" onclick="switchTab('corpus')">Training Corpus</button>
```

---

### 2. Submit Trace Button in Admin Console

**Location**: Admin console "Games" section (find where "mark broken" button exists)

**Files to Modify**:
- Look in: `/Users/gremus/claude-projects/cthulhu-wars/solo/` for game management UI
- Likely files: `GamesList.scala`, `AdminUI.scala`, or similar

**Button HTML to Add** (to the left of "mark broken"):
```html
<button onclick="submitTrace(gameId)" style="margin-right: 10px; background-color: #4CAF50;">
    Submit Trace
</button>
```

**JavaScript Function to Add**:
```javascript
async function submitTrace(gameId) {
    if (!confirm('Submit this game to the training corpus?')) return;

    try {
        const response = await fetch(`/admin/submit-trace/${gameId}`, {
            method: 'POST'
        });

        if (response.ok) {
            alert('✓ Game trace submitted successfully!');
        } else {
            const error = await response.text();
            alert('Failed to submit trace: ' + error);
        }
    } catch (err) {
        alert('Error: ' + err.message);
    }
}
```

**Backend Endpoint to Add**:
```scala
// In admin routes handler
post("/admin/submit-trace/:gameId") {
    val gameId = params("gameId").toInt
    val game = loadGame(gameId) // Your existing game loading logic

    if (game == null) {
        halt(404, "Game not found")
    }

    // Generate trace file content
    val traceContent = generateTraceForGame(game) // Implement this based on your game log format

    // Save to Google Drive submissions folder
    val driveFolder = "/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Brain/user-submissions"
    val traceFile = new File(s"$driveFolder/admin-game-$gameId-${System.currentTimeMillis()}.trace")

    // Write trace
    val writer = new PrintWriter(traceFile)
    try {
        writer.write(traceContent)
    } finally {
        writer.close()
    }

    Ok(s"Trace submitted: ${traceFile.getName}")
}

def generateTraceForGame(game: Game): String = {
    // Generate trace format (line numbers + actions)
    val actions = game.log // or however you access the game's action log
    val lines = actions.zipWithIndex.map { case (action, idx) =>
        s"${idx + 3}\t$action" // Start at line 3 (after header lines)
    }

    // Add header
    val header = Seq(
        "0\t\tCthulhu Wars HRF",
        "1\t\tEarth",
        s"2\t\t${game.factions.map(_.short).mkString(",")}"
    )

    (header ++ lines).mkString("\n")
}
```

---

### 3. Add Public Dashboard Link to Admin Console Menu

**Location**: Admin console menu/navigation bar

**HTML to Add**:
```html
<a href="https://cwo.freeddns.org/brainadmin/" target="_blank" style="display: inline-block; padding: 10px 20px; background-color: #2196F3; color: white; text-decoration: none; border-radius: 4px;">
    🧠 Brain Dashboard
</a>
```

**Or as a menu item** (if using a menu list):
```html
<li>
    <a href="https://cwo.freeddns.org/brainadmin/" target="_blank">
        🧠 Brain Dashboard
    </a>
</li>
```

---

## HOW TO TEST (After Adding Above Changes)

### Test Training Corpus Tab
1. Run: `python3 /Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/update-corpus-stats.py`
2. Check: `corpus_stats.json` created
3. Restart dashboard server (or regenerate static HTML)
4. Visit: https://cwo.freeddns.org/brainadmin/
5. Click "Training Corpus" tab
6. Should show:
   - Bot traces: 30,000 / 200,000 (15.0%)
   - ETA: ~4.2 days
   - User wins: 7 (or current count)
   - Faction breakdown table with glyphs

### Test Submit Trace Button
1. Navigate to admin console Games section
2. Find a completed game
3. Click "Submit Trace"
4. Confirm prompt
5. Check Google Drive folder: `/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Brain/user-submissions/`
6. Verify .trace file created
7. Wait for next cron run (or run manually): `bash /Users/gremus/claude-projects/cthulhu-wars/sim/monitor-corpus.sh`
8. Check: New trace copied to `/Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/user-wins/`
9. Re-run corpus stats update
10. Verify user wins count increased

---

## CRON AUTOMATION (ACTIVE NOW)

**Cron Entry** (already added):
```bash
0 */2 * * * /Users/gremus/claude-projects/cthulhu-wars/sim/monitor-corpus.sh
```

**What It Does Every 2 Hours**:
1. Checks corpus generation progress
2. Processes new user-submitted traces from Google Drive
3. Updates corpus statistics
4. Regenerates static dashboard HTML
5. Deploys to https://cwo.freeddns.org/brainadmin/

**Logs**:
- `/tmp/corpus-monitor-YYYYMMDD-HHMM.log` (monitoring logs)
- `/tmp/r41-phase3a-training.log` (when Phase 3a starts)

---

## FILES CREATED/MODIFIED

### New Files ✓
1. `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/update-corpus-stats.py`
2. `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/process-drive-submissions.py`
3. `/Users/gremus/cthulhu-wars-mcts-prototype/R41-DASHBOARD-ADMIN-INTEGRATION.md` (this file)

### Modified Files ✓
1. `/Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/start-phase3a.sh` (uses R39 iter 11)
2. `/Users/gremus/claude-projects/cthulhu-wars/sim/monitor-corpus.sh` (calls new scripts + deploys)

### Files That Need Updates 🚧
1. `/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/server.py` (add Training Corpus tab)
2. Admin console game management UI (add Submit Trace button) - need to find exact file

---

## SUMMARY

**Working Now**:
- ✓ Best checkpoint selected (R39 iter 11)
- ✓ Corpus statistics tracking
- ✓ Google Drive submission processing
- ✓ Cron automation every 2 hours
- ✓ Automatic dashboard deployment
- ✓ Public dashboard link: https://cwo.freeddns.org/brainadmin/

**Needs Manual Addition**:
- 🚧 Training Corpus tab in server.py (HTML/JS/API provided above)
- 🚧 Submit Trace button in admin console (code provided above)
- 🚧 Brain Dashboard link in admin menu (HTML provided above)

**Next Actions**:
1. Add Training Corpus tab to server.py (copy/paste from above)
2. Find admin console game UI file
3. Add Submit Trace button (copy/paste from above)
4. Test both features
5. Everything else runs automatically

**ETA**: With these additions, full automation is complete until Phase 3b (Oct 31)
