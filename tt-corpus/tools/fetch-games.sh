#!/bin/bash
# Download every game log from the CWO server.  Needs CWO_ADMIN_TOKEN in the environment
# (the owner admin token); never commit the token.
# usage: CWO_ADMIN_TOKEN=... ./fetch-games.sh <out-dir>
set -e
OUT=${1:-./cwo-games}; mkdir -p $OUT/logs
curl -sS "https://cwo.freeddns.org/admin/$CWO_ADMIN_TOKEN/games" -o $OUT/games.tsv
# games.tsv columns: id, name, role-key, last-activity-ms, ..., site (tt/bb/hb/library/mnu/blank=main)
while IFS=$'\t' read -r id name key rest; do
  [ -z "$key" ] || [ -s $OUT/logs/$id.log ] && continue
  curl -sS --retry 2 "https://cwo.freeddns.org/read/$key/0" -o $OUT/logs/$id.log
done < $OUT/games.tsv
# TT games: line 3 (setup) contains "TT:"
awk 'FNR==3 && /TT:/{print FILENAME}' $OUT/logs/*.log
