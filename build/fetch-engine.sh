#!/bin/bash
# Fetch the game engine the harness compiles against.
#
# The harness used to compile a Mac-only, untracked `engine-copy/` (whatever
# solo/ happened to be there).  It now pins a commit of the fork's `homebrew`
# branch, which carries every faction (incl. TT, BB, DC, FM, TB, XSS, CS, SW).
#
#   ./fetch-engine.sh            # pinned commit from ENGINE_COMMIT below
#   ./fetch-engine.sh <commit>   # any other commit / branch of the fork
#
# Then applies build/engine-patches/*.patch (harness fixes awaiting upstream).
# Result: build/engine/solo/*.scala  (gitignored).  build.sbt reads
# CW_ENGINE_DIR if set, otherwise build/engine/solo.
set -euo pipefail
ENGINE_REPO="${ENGINE_REPO:-https://github.com/gjremus/cthulhu-wars.git}"
ENGINE_COMMIT="${1:-$(cat "$(dirname "$0")/ENGINE_COMMIT")}"
HERE="$(cd "$(dirname "$0")" && pwd)"
CACHE="$HERE/engine/.repo"
if [ ! -d "$CACHE/.git" ]; then
  git clone --filter=blob:none --no-checkout "$ENGINE_REPO" "$CACHE"
fi
git -C "$CACHE" fetch -q origin homebrew main-build 2>/dev/null || true
git -C "$CACHE" fetch -q origin "$ENGINE_COMMIT" 2>/dev/null || true
SHA=$(git -C "$CACHE" rev-parse "$ENGINE_COMMIT^{commit}")
rm -rf "$HERE/engine/solo"; mkdir -p "$HERE/engine/solo"
# top-level solo/*.scala only (solo/HB is a separate homebrew copy -> duplicate defs)
git -C "$CACHE" archive "$SHA" solo | tar -x -C "$HERE/engine" --wildcards 'solo/*.scala' 'solo/common.sbt'
find "$HERE/engine/solo" -mindepth 2 -delete 2>/dev/null || true
find "$HERE/engine/solo" -mindepth 1 -type d -empty -delete
echo "$SHA" > "$HERE/engine/solo/ENGINE_SHA"
# Harness-side engine fixes not (yet) upstream in the fork - see engine-patches/README.md.
# CW_NO_ENGINE_PATCHES=1 builds the stock engine.
if [ -z "${CW_NO_ENGINE_PATCHES:-}" ]; then
  for p in "$HERE"/engine-patches/*.patch; do
    [ -e "$p" ] || continue
    if patch -d "$HERE/engine" -p1 --forward --silent < "$p"; then echo "applied $(basename "$p")"
    else echo "PATCH FAILED: $(basename "$p") (engine commit drifted? see engine-patches/README.md)"; exit 1; fi
  done
fi
echo "engine: $SHA  ($(grep "version :=" "$HERE/engine/solo/common.sbt" | head -1))  -> $HERE/engine/solo"
