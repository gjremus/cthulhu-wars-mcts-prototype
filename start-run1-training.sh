#!/bin/bash
# Superseded: this script ran traintrace on the trace dir alone (no checkpoint, built
# every game as base-4) and then waited for a brain-model.onnx nothing produces.
# See build/run1-iter0.sh. Bot corpus location on the Mac, for reference:
#   /Users/gremus/claude-projects/cthulhu-wars/sim/traces
exec "$(cd "$(dirname "$0")" && git rev-parse --show-toplevel)/build/run1-iter0.sh" "$@"
