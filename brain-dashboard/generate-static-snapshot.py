#!/usr/bin/env python3
"""Generate static HTML with ALL canonical data embedded."""

import json
import re
from pathlib import Path

# Paths
DASHBOARD_DIR = Path("/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard")
CANONICAL = DASHBOARD_DIR / "canonical_games.json"
SERVER_PY = DASHBOARD_DIR / "server.py"
OUTPUT = DASHBOARD_DIR / "export" / "dashboard-static.html"

# Load canonical data
print(f"Loading {CANONICAL}...")
with open(CANONICAL, 'r') as f:
    data = json.load(f)
print(f"  {len(data.get('games', []))} games")
print(f"  {len(data.get('performanceHistory', []))} perf history entries")

# Read phase, run_id, progress, details, and eta from local brain-status.json
phase = "-"
run_id = "Run 1"
progress = ""
details = ""
eta = None
try:
    brain_status_file = DASHBOARD_DIR / "brain-status.json"
    if brain_status_file.exists():
        with open(brain_status_file, 'r') as f:
            brain_status = json.load(f)
            phase = brain_status.get('phase', '-')
            run_id = brain_status.get('run_id', 'Run 1')
            progress = brain_status.get('progress', '')
            details = brain_status.get('details', '')
            eta = brain_status.get('eta')
except Exception as e:
    print(f"Warning: Could not read brain-status.json: {e}")

# Build status data from latest performance history
status_data = {
    "running": False,
    "run_tag": run_id,
    "run_mode": "arena",
    "disk_free": "N/A",
    "disk_available_gb": 0,
    "phase": phase,
    "progress": progress,
    "details": details,
    "eta": eta
}

if data.get('performanceHistory'):
    latest = data['performanceHistory'][0]
    status_data.update({
        "current_iter": latest['iter'],
        "current_game": latest['total_games'],
        "total_games": latest['total_games'],
        "arena_wins": latest.get('wins', 0),
        "arena_total": latest['total_games'],
        "arena_win_rate": latest.get('wins', 0) / latest['total_games'] if latest['total_games'] > 0 else 0,
        "avg_doom": latest['avg_doom'],
        "avg_spellbooks": latest['avg_spellbooks'],
        "avg_aps": latest['avg_length'],
        "best_score": latest['avg_score'],
        "best_run_iter": f"{latest['run']} I{latest['iter']}"
    })

data['status'] = status_data

# Extract HTML from server.py
print(f"Extracting HTML from {SERVER_PY}...")
server_code = SERVER_PY.read_text()
match = re.search(r"return '''(<!DOCTYPE html>.*?)'''", server_code, re.DOTALL)
if not match:
    raise ValueError("Could not find HTML template")
html = match.group(1)

# Inject data before </body>
injection = f'''<script>
window.STATIC_DATA = {json.dumps(data, separators=(',',':'))};
window._originalFetch = window.fetch;
window.fetch = function(url) {{
  // Use REAL brain-status.json for current run status
  if (url.includes('/api/status')) {{
    return window._originalFetch('/brainadmin/brain-status.json')
      .then(res => res.json())
      .then(brainStatus => {{
        // Merge brain status with static data
        const status = {{ ...window.STATIC_DATA.status, ...brainStatus }};
        return {{ ok: true, json: () => Promise.resolve(status) }};
      }})
      .catch(() => {{
        // Fallback to static data if fetch fails
        return {{ ok: true, json: () => Promise.resolve(window.STATIC_DATA.status || {{}}) }};
      }});
  }}
  if (url.includes('/api/canonical')) return Promise.resolve({{ok:true,json:()=>Promise.resolve(window.STATIC_DATA)}});
  if (url.includes('/api/performance-history')) return Promise.resolve({{ok:true,json:()=>Promise.resolve(window.STATIC_DATA.performanceHistory||[])}});
  if (url.includes('/api/games')) return Promise.resolve({{ok:true,json:()=>Promise.resolve({{games:window.STATIC_DATA.games||[]}})}});
  if (url.includes('/api/progress')) return Promise.resolve({{ok:true,json:()=>Promise.resolve({{selfplay:window.STATIC_DATA.games.filter(g=>g.type==='selfplay'),arena:window.STATIC_DATA.games.filter(g=>g.type==='arena')}})}});
  return Promise.reject(new Error('Static snapshot'));
}};
</script>
'''
html = html.replace('</body>', injection + '</body>')

# Write
OUTPUT.parent.mkdir(exist_ok=True)
OUTPUT.write_text(html)

size_mb = OUTPUT.stat().st_size / 1024 / 1024
print(f"\n✓ {OUTPUT}")
print(f"  {size_mb:.1f} MB")
