#!/bin/bash
while true; do
    echo "$(date): Starting canonical store rebuild"
    python3 build_canonical_store.py > /tmp/canonical-auto-$(date +%H%M).log 2>&1
    echo "$(date): Rebuild complete, sleeping 30 min"
    sleep 1800
done
