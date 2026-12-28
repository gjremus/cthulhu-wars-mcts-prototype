#!/bin/bash
# era-extract.sh <cache-dir> [ids...]
#
# Turn every game in tt-corpus into training examples ON THE ENGINE VERSION IT WAS PLAYED ON.
#
# Why: the rules changed under these logs (AN Cathedrals became units, Byagoona's awaken,
# Ghatanothoa placement, TT Sycophancy's action shape, Azathoth's choice arg, ...). Since
# Game.perform does not check legality, an old log "replays" on today's engine without an
# error and silently becomes a different game: 534 diverges at action 44, 707 at 64, 1006
# at 98. On its own era engine every game except 545 replays to its last action (see
# README "Every game, on its own engine").
#
# For each manifest row with a file, this builds the harness (mcts-src) against the row's
# `engine` commit (once per commit, under $EB_ROOT/<sha9>) and runs
#   PolicyRun extract <one-game manifest> cold <cache-dir>/tt-<id>.ex.gz --focus TT
# in its own JVM. Train with:
#   PolicyRun traintrace <cache-dir> <ckpt> ... --focus TT --weights tt-corpus/manifest.tsv
# The caches carry each kind's name, so they mix with caches from any engine version.
#
# CW_KIND_SLOTS must match the training run (default here 256: TT games use ~93 action
# kinds; the bot corpus adds ~170 more, so 160 runs out once they are mixed).
# Needs: a cthulhu-wars fork clone with full history at $FORK (blobless is fine),
# sbt at $SBT, ~2 GB disk per engine.  -j N runs N extractions at once (default 4).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; CORPUS="$(dirname "$HERE")"; ROOT="$(dirname "$CORPUS")"
FORK="${FORK:-$HOME/gjremus/cthulhu-wars}"; SBT="${SBT:-/opt/tools/sbt/bin/sbt}"; EB_ROOT="${EB_ROOT:-$HOME/eb}"
export CW_KIND_SLOTS="${CW_KIND_SLOTS:-256}"
J=4; [ "${1:-}" = "-j" ] && { J=$2; shift 2; }
OUT="${1:?usage: era-extract.sh [-j N] <cache-dir> [ids...]}"; shift
mkdir -p "$OUT" "$EB_ROOT"; OUT="$(cd "$OUT" && pwd)"

# id <TAB> engine <TAB> file, for rows that have a file (optionally only the given ids)
rows=$(python3 - "$CORPUS/manifest.tsv" "$@" <<'PY'
import sys
rows=[l.rstrip("\n").split("\t") for l in open(sys.argv[1], encoding="utf-8")]; h=rows[0]; want=set(sys.argv[2:])
for r in rows[1:]:
    d=dict(zip(h,r))
    if d["file"] and d["engine"] and (not want or d["id"] in want): print(d["id"], d["engine"], d["file"], sep="\t")
PY
)

build() {  # build the harness against engine commit $1 -> $EB_ROOT/<sha9>/cp.txt
    local sha=$1 D=$EB_ROOT/$1
    if [ -s $D/cp.txt ]; then
        # Already built: recompile incrementally, so changes to mcts-src are picked up
        # (skipping this left every era engine running the harness as it was first built).
        local ed; ed=$(cat $D/engine-dir.txt 2>/dev/null || echo $D/solo)
        (cd $D/build && CW_ENGINE_DIR=$ed SBT_OPTS="-Xmx6g -Xss16m" "$SBT" -batch compile > $D/recompile.log 2>&1) \
            || { echo "RECOMPILE FAILED for $sha: see $D/recompile.log" >&2; return 1; }
        return 0
    fi
    mkdir -p $D/solo $D/build
    local full; full=$(git -C "$FORK" rev-parse "$sha^{commit}")
    for f in $(git -C "$FORK" ls-tree --name-only $full solo/ | grep -E '\.scala$'); do git -C "$FORK" show $full:$f > $D/solo/$(basename $f); done
    # Old engines: a zero-param case class logged as `X()` parsed to its companion (ClassCastException, game 934)
    sed -i 's|case EApply(f, params) if params.none => parseSymbol(f).getOrElse(|case EApply(f, params) if params.none => parseSymbol(f).filterNot(_.isInstanceOf[scala.runtime.AbstractFunction0[_]]).getOrElse(|' $D/solo/Serialize.scala
    ln -sfn "$ROOT/mcts-src" $D/mcts-src
    cp "$ROOT/build/build.sbt" $D/build/; rm -rf $D/build/project $D/build/engine-stubs
    cp -r "$ROOT/build/project" "$ROOT/build/engine-stubs" "$ROOT/build/engine-tests" $D/build/; rm -rf $D/build/project/target $D/build/project/project
    # Engines whose Host.scala names test bots that are not in solo/: leave Host out, stub askFaction
    if grep -q "TestBotGC" $D/solo/Host.scala 2>/dev/null && ! grep -q "object TestBotGC" $D/solo/*.scala; then
        sed -i 's/val jsSpecific = Set(/val jsSpecific = Set("Host.scala",/' $D/build/build.sbt
        cat > $D/build/HostStub.scala <<'EOF'
package cws
// era-extract build only: log replay never asks a bot
object Host { def askFaction(g : Game, c : Continue) : Action = sys.error("Host stub: no bots in era-engine extraction builds") }
EOF
        echo 'Compile / unmanagedSources += baseDirectory.value / "HostStub.scala"' >> $D/build/build.sbt
    fi
    (cd $D/build && CW_ENGINE_DIR=$D/solo SBT_OPTS="-Xmx6g -Xss16m" "$SBT" -batch "export Runtime/fullClasspath" > $D/build.log 2>&1) \
        || { echo "BUILD FAILED for $sha: see $D/build.log" >&2; return 1; }
    tail -1 $D/build.log > $D/cp.txt
    echo $D/solo > $D/engine-dir.txt
}

for sha in $(echo "$rows" | cut -f2 | sort -u); do echo "== engine $sha"; build $sha; done

extract_one() {
    local id=$1 sha=$2 file=$3 W; W=$(mktemp -d)
    cp "$CORPUS/$file" $W/
    python3 - "$CORPUS/manifest.tsv" $id "$(basename "$file")" > $W/manifest.tsv <<'PY'
import sys
rows=[l.rstrip("\n").split("\t") for l in open(sys.argv[1], encoding="utf-8")]; h=rows[0]
r=[x for x in rows[1:] if x[0]==sys.argv[2]][0]; d=dict(zip(h,r))
r[h.index("file")]=sys.argv[3]; r[h.index("value_weight")]="1"; r[h.index("policy_weight")]="1"
if d["status"]!="finished": r[h.index("field")]=""   # no known outcome: no value labels
print("\t".join(h)); print("\t".join(r))
PY
    java -Xmx3g -Xss16m -cp "$(cat $EB_ROOT/$sha/cp.txt)" cws.PolicyRun extract $W/manifest.tsv cold "$OUT/tt-$id.ex.gz" --focus TT > $W/log 2>&1 || true
    echo "$id $sha $(grep -E '^  (SKIP|FAIL|\S+\.trace)' $W/log | head -1)"
    rm -rf $W
}
export -f extract_one; export CORPUS OUT EB_ROOT
echo "$rows" | xargs -P$J -L1 bash -c 'extract_one "$0" "$1" "$2"' | sort -n | tee "$OUT/extract.txt"
