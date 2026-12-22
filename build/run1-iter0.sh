#!/bin/bash
# Run 1, iteration 0: pretrain the per-faction brain from recorded games.
#
#   build/run1-iter0.sh [--bot-corpus DIR] [--from CKPT|cold] [--faction TT] [--shards N]
#                       [--max-bot-games N] [--hidden 256] [--epochs E] [--lr LR]
#                       [--human-cache DIR]   (caches from tt-corpus/tools/era-extract.sh)
#
# Stage A (only with --bot-corpus): replay the tuned-bot corpus (Run-1 200k traces, all
#   factions WITH tuned bots) and train value + policy on every seat -> <tag>_base.
#   Extraction runs as N separate JVMs (one shard each): no cross-game engine state, and
#   parallel. Traces carry no setup, so seating is inferred (see mcts-src/GameLog.scala).
# Stage B: fine-tune on the human corpus for the target faction (tt-corpus manifest
#   weights: wins 10, strong losses 4, ...; unfinished games and openings policy-only),
#   policy from that faction's seat only -> <tag>_iter0. The games are extracted on the
#   engine version each was played on (era-extract.sh; needs the fork clone, see there).
#
# Replaces start-run1-training.sh / start-run1-iter0.sh, which called traintrace with the
# trace dir only and then waited for a brain-model.onnx that nothing produced.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$(dirname "$HERE")"
export PATH="/opt/tools/sbt/bin:$PATH"
BOT=""; FROM="$ROOT/checkpoint_backups/R39_iter11_20260916_155201"; FACTION=TT; SHARDS=4
MAXBOT=10000; HIDDEN=256; EPOCHS_A=4; EPOCHS_B=6; LR=0.0001; TAG=Run1
HUMAN="$ROOT/tt-corpus"; HUMAN_CACHE=""
# Kind slots must be the same for every extract and train step (TT games use ~93 kinds).
export CW_KIND_SLOTS="${CW_KIND_SLOTS:-256}"
# Effect features (ActionEffects.scala) for every candidate action. Caches record the width,
# so a human/bot cache extracted with a different setting is refused at read time.
export CW_EFFECTS="${CW_EFFECTS:-1}"
while [ $# -gt 0 ]; do case "$1" in
  --bot-corpus) BOT="$2"; shift 2;;   --from) FROM="$2"; shift 2;;
  --faction) FACTION="$2"; shift 2;;  --shards) SHARDS="$2"; shift 2;;
  --max-bot-games) MAXBOT="$2"; shift 2;; --hidden) HIDDEN="$2"; shift 2;;
  --epochs) EPOCHS_B="$2"; shift 2;;  --lr) LR="$2"; shift 2;;
  --human-corpus) HUMAN="$2"; shift 2;; --tag) TAG="$2"; shift 2;;
  --human-cache) HUMAN_CACHE="$2"; shift 2;;
  *) echo "unknown arg $1"; exit 2;; esac; done
CK="$ROOT/checkpoints"; mkdir -p "$CK"; STAMP=$(date +%Y%m%d_%H%M)
cd "$HERE"
[ -d engine/solo ] || ./fetch-engine.sh
SBT_OPTS="-Xmx4g -Xss16m" sbt -batch compile >/dev/null
CP=$(SBT_OPTS="-Xmx2g" sbt -batch -error "export Runtime/fullClasspath" | tail -1)
JAVA="java -Xmx6g -Xss16m -cp $CP cws.PolicyRun"

START="$FROM"
if [ -n "$BOT" ]; then
  CACHE="$CK/${TAG}_botcache_$STAMP"; mkdir -p "$CACHE"
  echo "== Stage A: extracting up to $MAXBOT bot games from $BOT in $SHARDS shards -> $CACHE"
  PER=$(( (MAXBOT + SHARDS - 1) / SHARDS ))
  for i in $(seq 0 $((SHARDS-1))); do
    $JAVA extract "$BOT" "$FROM" "$CACHE/shard$i.ex.gz" --shard $i/$SHARDS --max-games $PER --hidden $HIDDEN > "$CACHE/shard$i.log" 2>&1 &
  done
  wait
  grep -h "SKIP\|FAIL" "$CACHE"/shard*.log | head -5 || true
  $JAVA traintrace "$CACHE" "$FROM" $EPOCHS_A $HIDDEN $LR --tag $TAG --iter -1 --out "$CK/${TAG}_base_$STAMP" | tee "$CK/${TAG}_base_$STAMP.log"
  START="$CK/${TAG}_base_$STAMP"
fi

# Stage B trains on the human games as replayed by THEIR OWN engine versions (rules changed
# under the old logs; replayed on today's engine they silently turn into different games).
# tt-corpus/tools/era-extract.sh builds those caches once; reuse them with --human-cache.
if [ -z "$HUMAN_CACHE" ]; then
  HUMAN_CACHE="$CK/${TAG}_humancache"
  [ -f "$HUMAN_CACHE/extract.txt" ] || "$HUMAN/tools/era-extract.sh" "$HUMAN_CACHE"
fi
echo "== Stage B: $FACTION human corpus $HUMAN (era caches $HUMAN_CACHE) from $START"
$JAVA traintrace "$HUMAN_CACHE" "$START" $EPOCHS_B $HIDDEN $LR --focus $FACTION --weights "$HUMAN/manifest.tsv" \
      --tag $TAG --iter 0 --out "$CK/${TAG}_iter0_$STAMP" | tee "$CK/${TAG}_iter0_$STAMP.log"
echo "iter0 checkpoint: $CK/${TAG}_iter0_$STAMP   (use with CW_CKPT_DIR=... for self-play/arena)"
