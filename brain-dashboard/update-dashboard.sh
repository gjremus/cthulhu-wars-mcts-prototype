#!/bin/bash
# Update and deploy brain dashboard to public site
set -e

cd "$(dirname "$0")"

echo "=== REBUILDING CANONICAL STORE ==="
python3 build_canonical_store.py

echo ""
echo "=== BUILDING PERFORMANCE HISTORY ==="
python3 build_perf_history.py

echo ""
echo "=== GENERATING STATIC SNAPSHOT ==="
python3 generate-static-snapshot.py

echo ""
echo "=== DEPLOYING TO PUBLIC SERVER ==="
SSH_KEY="/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Maps/Library at Celaeno/Server Deployment/oracle_cw_ed25519"
scp -i "$SSH_KEY" export/dashboard-static.html oracle-cw-server@34.27.40.209:/opt/cwo/brainadmin/index.html

echo ""
echo "✓ Dashboard updated and deployed"
echo "  URL: https://cwo.freeddns.org/brainadmin/"
