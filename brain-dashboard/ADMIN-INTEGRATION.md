# Brain Status Integration for Admin.html

## Overview
Brain training status is automatically updated every 15 minutes via cron job.
Status file location: `/opt/cwo/brain-status.json` on server.

## How to Add to Admin.html

### 1. Add HTML to SimRunner section

Find the "Current / latest run" section in admin.html (around line 390) and add this BEFORE the existing `<div id="sim-current-run">`:

```html
<h3 style="margin-top:24px;">Brain Training Status <button class="small" style="margin-left:8px;" onclick="loadBrainStatus()">Refresh</button></h3>
<div id="brain-status" style="background:var(--bg-card);border:1px solid var(--border);border-radius:6px;padding:10px 12px;">
  <p class="empty">Loading brain status...</p>
</div>
```

### 2. Add JavaScript function

Add this function somewhere in the `<script>` section (around line 550+):

```javascript
async function loadBrainStatus() {
  const div = document.getElementById('brain-status');
  if (!div) return;

  try {
    const response = await fetch(`${SERVER}/brain-status.json`);
    if (!response.ok) {
      div.innerHTML = '<p class="empty">Brain status not available</p>';
      return;
    }

    const status = await response.json();

    const phaseColors = {
      'Generating Traces': '#f59e0b',
      'Initial Training': '#3b82f6',
      'Brain Playing': '#10b981',
      'Iterative Training': '#8b5cf6',
      'Ready to Train': '#6366f1',
      'Idle': '#6b7280'
    };

    const phaseColor = phaseColors[status.phase] || '#6b7280';

    let html = `
      <div style="display:grid;grid-template-columns:auto 1fr;gap:8px 12px;font-size:9pt;">
        <div style="color:var(--text-muted);">Phase:</div>
        <div style="color:${phaseColor};font-weight:600;">${esc(status.phase)}</div>

        <div style="color:var(--text-muted);">Progress:</div>
        <div style="font-weight:600;">${esc(status.progress || 'N/A')}</div>

        <div style="color:var(--text-muted);">Details:</div>
        <div>${esc(status.details)}</div>

        <div style="color:var(--text-muted);">Run:</div>
        <div>${esc(status.run_id)}${status.iteration ? ' iter ' + status.iteration : ''}</div>

        <div style="color:var(--text-muted);">Updated:</div>
        <div>${new Date(status.last_updated).toLocaleString()}</div>
      </div>
    `;

    div.innerHTML = html;
  } catch (err) {
    div.innerHTML = `<p class="err">Failed to load brain status: ${esc(err.message)}</p>`;
  }
}
```

### 3. Auto-load on page load

Find the `signIn()` function (around line 500) and add this line after the section that loads games:

```javascript
loadBrainStatus();
```

Also add auto-refresh every 30 seconds by adding this to the `signIn()` function:

```javascript
setInterval(loadBrainStatus, 30000);  // Refresh every 30 seconds
```

## Status JSON Format

```json
{
  "phase": "Generating Traces | Initial Training | Brain Playing | Iterative Training",
  "details": "Human-readable description",
  "progress": "5497 / 10,000 | games / total",
  "last_updated": "2026-11-07T09:50:48.418571",
  "run_id": "R41",
  "iteration": 1
}
```

## Phases

1. **Generating Traces**: Creating bot game corpus
   - Progress: OW wins / 10,000

2. **Initial Training**: Training on bot corpus (Phase 3a)
   - Progress: games / 200,700

3. **Brain Playing**: Self-play or arena evaluation
   - Progress: games played (or games / 8 for arena)

4. **Iterative Training**: Training on brain games
   - Progress: games / total

## Deployment

Status updates automatically every 15 minutes via cron:
```bash
*/15 * * * * cd /Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard && bash deploy-brain-status.sh
```

Manual update:
```bash
cd /Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard
bash deploy-brain-status.sh
```
