#!/bin/bash
# Deploy brain training status to admin dashboard
# Run periodically (every 5 minutes) to update phase/progress

set -e

SSH_KEY="/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Maps/Library at Celaeno/Server Deployment/oracle_cw_ed25519"
HOST="oracle-cw-server@34.27.40.209"
LOCAL_DASH="/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard"

# Generate latest status
cd "$LOCAL_DASH"
python3 update-brain-status.py

if [ ! -f brain-status.json ]; then
    echo "ERROR: brain-status.json not generated"
    exit 1
fi

# Upload status JSON to server (both locations)
scp -i "$SSH_KEY" -C "$LOCAL_DASH/brain-status.json" "$HOST:/opt/cwo/brain-status.json"
scp -i "$SSH_KEY" -C "$LOCAL_DASH/brain-status.json" "$HOST:/opt/cwo/brainadmin/brain-status.json"

# Regenerate and deploy full dashboard HTML with latest data
python3 generate-static-snapshot.py > /dev/null 2>&1
scp -i "$SSH_KEY" -C "$LOCAL_DASH/export/dashboard-static.html" "$HOST:/opt/cwo/brainadmin/index.html"

echo "✓ Brain status & dashboard deployed"
cat brain-status.json
