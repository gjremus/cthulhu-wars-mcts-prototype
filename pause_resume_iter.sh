#!/bin/bash
# Pause/resume iteration with faction-specific score thresholds for 30% completion

ACTION="$1"  # pause or resume
GAME_NUM="$2"  # current game number for resume

if [ "$ACTION" = "pause" ]; then
    echo "Pausing PolicyRun..."
    pkill -TERM -f "PolicyRun iterarena"
    sleep 3
    if pgrep -f "PolicyRun iterarena" > /dev/null; then
        echo "WARNING: PolicyRun still running, sending KILL..."
        pkill -KILL -f "PolicyRun iterarena"
    fi
    echo "PolicyRun paused"

elif [ "$ACTION" = "resume" ]; then
    if [ -z "$GAME_NUM" ]; then
        echo "ERROR: Must specify game number to resume from"
        echo "Usage: $0 resume <game_num>"
        exit 1
    fi

    echo "Setting faction-specific score thresholds for 30% completion:"
    export CW_MIN_SCORE_GC=0.25   # Raise for GC (currently 67%, target 30%)
    export CW_MIN_SCORE_CC=0.08   # Lower for CC (currently 3.3%, target 30%)
    export CW_MIN_SCORE_YS=0.12   # Lower for YS (currently 3.3%, target 30%)
    export CW_MIN_SCORE_BG=0.15   # Lower for BG (currently 4.9%, target 30%)

    echo "  GC: $CW_MIN_SCORE_GC"
    echo "  CC: $CW_MIN_SCORE_CC"
    echo "  YS: $CW_MIN_SCORE_YS"
    echo "  BG: $CW_MIN_SCORE_BG"

    echo "Resuming PolicyRun from game $GAME_NUM..."
    cd /Users/gremus/cthulhu-wars-mcts-prototype/build

    # Resume with same parameters, starting from game $GAME_NUM
    # iterarena <games> <epochs> <hidden> [par] [lr] [sims] [perSeat] [iters] [gamesPerIter]
    nohup sbt "runMain cws.PolicyRun iterarena 2000 6 256 true 0.0001 640 5 100 1600" \
        >> /tmp/sp_R39_iter14.log 2>&1 &

    echo "PolicyRun resumed (PID: $!)"
    echo "Monitor with: tail -f /tmp/sp_R39_iter14.log"

else
    echo "Usage: $0 {pause|resume} [game_num]"
    echo "  pause              - stop the current run"
    echo "  resume <game_num>  - resume from specific game number"
    exit 1
fi
