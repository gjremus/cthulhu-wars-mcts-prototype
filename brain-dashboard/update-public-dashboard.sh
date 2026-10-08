#!/bin/bash
# Update public dashboard with latest data
# Usage: ./update-public-dashboard.sh

set -e

cd "$(dirname "$0")"

echo "=== DASHBOARD UPDATE ==="
echo ""

# Step 1: Run audit
echo "Step 1: Running functional audit..."
python3 functional_audit.py > /tmp/audit.log 2>&1

if grep -q "ALL AUDITS PASSED" /tmp/audit.log; then
  echo "✓ All audits passed"
else
  echo "✗ Audit failed:"
  tail -20 /tmp/audit.log
  exit 1
fi

# Step 2: Check if canonical store is recent (< 1 hour old)
if [ -f canonical_games.json ]; then
  age=$(($(date +%s) - $(stat -f %m canonical_games.json)))
  if [ $age -lt 3600 ]; then
    echo "✓ Using existing canonical store (${age}s old)"
  else
    echo "Step 2: Rebuilding canonical store..."
    python3 build_canonical_store.py > /tmp/canonical.log 2>&1
    echo "✓ Canonical store rebuilt"
  fi
else
  echo "Step 2: Building canonical store..."
  python3 build_canonical_store.py > /tmp/canonical.log 2>&1
  echo "✓ Canonical store built"
fi

# Step 3: Build performance history
echo "Step 3: Building performance history..."
python3 build_perf_history.py > /tmp/perf.log 2>&1
echo "✓ Performance history built"

# Step 4: Generate static snapshot
echo "Step 4: Generating static snapshot..."
python3 generate-static-snapshot.py > /tmp/snapshot.log 2>&1
snapshot_size=$(ls -lh export/dashboard-static.html | awk '{print $5}')
echo "✓ Static snapshot generated ($snapshot_size)"

# Step 5: Deploy to public server
echo "Step 5: Deploying to public server..."
SSH_KEY="/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Maps/Library at Celaeno/Server Deployment/oracle_cw_ed25519"

if [ -f "$SSH_KEY" ]; then
  scp -i "$SSH_KEY" export/dashboard-static.html oracle-cw-server@34.27.40.209:/opt/cwo/brainadmin/index.html > /tmp/deploy.log 2>&1
  echo "✓ Deployed to http://34.27.40.209/brainadmin/"
else
  echo "✗ SSH key not found: $SSH_KEY"
  exit 1
fi

echo ""
echo "=== UPDATE COMPLETE ==="
echo "Timestamp: $(date)"
