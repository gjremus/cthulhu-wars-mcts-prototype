#!/bin/bash
# Safe wrapper for PolicyRun with proper environment variables
# Usage: ./run-policyrun-safe.sh <runtag> <mode> <args...>

if [ $# -lt 2 ]; then
    echo "Usage: $0 <runtag> <mode> [args...]"
    echo "Example: $0 R39 iterarena 2000 6 256 true 0.0001 640 5 100 1600"
    exit 1
fi

RUNTAG="$1"
shift

# Set required environment variables
export CW_RUNTAG="$RUNTAG"
export CW_SAVE_TRACES="yes"

# Set faction-specific score thresholds - DATA-DRIVEN adjustment 2026-09-25
export CW_MIN_SCORE_GC=0.28   # 28.6% completion in 27-game test
export CW_MIN_SCORE_CC=0.10   # Was 16.7%, lowered for 30% target
export CW_MIN_SCORE_YS=0.16   # Was 85.7%, raised significantly for 30% target
export CW_MIN_SCORE_BG=0.14   # Was 14.3%, lowered for 30% target

echo "================================================================================"
echo "Running PolicyRun with:"
echo "  CW_RUNTAG=$CW_RUNTAG"
echo "  CW_SAVE_TRACES=$CW_SAVE_TRACES"
echo "  Faction-specific score thresholds (30% completion target):"
echo "    CW_MIN_SCORE_GC=$CW_MIN_SCORE_GC"
echo "    CW_MIN_SCORE_CC=$CW_MIN_SCORE_CC"
echo "    CW_MIN_SCORE_YS=$CW_MIN_SCORE_YS"
echo "    CW_MIN_SCORE_BG=$CW_MIN_SCORE_BG"
echo "  Mode: $@"
echo "================================================================================"

# Run sbt with all environment variables
# Build the full command as a single string for sbt to parse
CMD="runMain cws.PolicyRun"
for arg in "$@"; do
    CMD="$CMD $arg"
done
exec sbt "$CMD"
