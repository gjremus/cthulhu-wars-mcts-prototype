#!/usr/bin/env python3
"""Generate HTML replay on-demand for a trace file."""

import sys
import subprocess
from pathlib import Path

MCTS_ROOT = Path("/Users/gremus/cthulhu-wars-mcts-prototype")
TRACES_DIR = MCTS_ROOT / "arena-traces"
BUILD_REPLAY_SCRIPT = Path("/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/admin/Replay/build-replay.py")

def generate_replay(trace_filename):
    """Generate HTML replay for given trace filename if it doesn't exist.

    Args:
        trace_filename: Just the filename (no path), e.g. "arena-R40-iter2-bg-game1-d18.txt"

    Returns:
        Path to generated HTML file, or None if generation failed
    """
    trace_path = TRACES_DIR / trace_filename
    if not trace_path.exists():
        print(f"ERROR: Trace file not found: {trace_path}", file=sys.stderr)
        return None

    # Expected replay HTML path: replay-{stem}.html
    stem = trace_path.stem
    replay_path = TRACES_DIR / f"replay-{stem}.html"

    # If replay already exists, return it
    if replay_path.exists():
        return replay_path

    # Generate replay using build-replay.py
    try:
        result = subprocess.run(
            ["python3", str(BUILD_REPLAY_SCRIPT), str(trace_path), str(replay_path), stem],
            capture_output=True,
            text=True,
            timeout=60
        )

        if result.returncode != 0:
            print(f"ERROR generating replay: {result.stderr}", file=sys.stderr)
            return None

        if replay_path.exists():
            return replay_path
        else:
            print(f"ERROR: Replay generation succeeded but file not found: {replay_path}", file=sys.stderr)
            return None

    except Exception as e:
        print(f"ERROR: Exception during replay generation: {e}", file=sys.stderr)
        return None

if __name__ == "__main__":
    if len(sys.argv) < 2:
        print("Usage: python3 generate_replay_on_demand.py <trace-filename>")
        sys.exit(1)

    trace_filename = sys.argv[1]
    replay_path = generate_replay(trace_filename)

    if replay_path:
        print(str(replay_path))
        sys.exit(0)
    else:
        sys.exit(1)
