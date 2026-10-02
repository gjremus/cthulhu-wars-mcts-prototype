#!/bin/bash
# Auto-update public dashboard every 15 minutes
set -e

cd /Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard

# Rebuild canonical store
python3 build_canonical_store.py > /tmp/dashboard_update.log 2>&1

# Build performance history
python3 build_perf_history.py >> /tmp/dashboard_update.log 2>&1

# Generate static snapshot
python3 generate-static-snapshot.py >> /tmp/dashboard_update.log 2>&1

# Deploy to public server
SSH_KEY="/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Maps/Library at Celaeno/Server Deployment/oracle_cw_ed25519"
scp -i "$SSH_KEY" export/dashboard-static.html oracle-cw-server@34.27.40.209:/opt/cwo/brainadmin/index.html >> /tmp/dashboard_update.log 2>&1

echo "$(date): Dashboard updated" >> /tmp/dashboard_update.log
