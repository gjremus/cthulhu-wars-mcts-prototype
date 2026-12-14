#!/usr/bin/env python3
"""
Process user-submitted game traces from Google Drive.
Copies new traces to the user-wins directory for R41 training.
"""

import shutil
from pathlib import Path
import datetime

# Paths
DRIVE_SUBMISSIONS = Path("/Users/gremus/Library/CloudStorage/GoogleDrive-gremus@salesforce.com/My Drive/Personal/Games/Cthulhu Wars/Brain/user-submissions")
USER_WINS_DIR = Path("/Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/user-wins")
PROCESSED_LOG = Path("/Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/processed-submissions.log")

def main():
    print("=" * 60)
    print("PROCESSING USER-SUBMITTED TRACES")
    print("=" * 60)
    print()

    # Create directories if needed
    USER_WINS_DIR.mkdir(parents=True, exist_ok=True)
    DRIVE_SUBMISSIONS.mkdir(parents=True, exist_ok=True)

    # Load already-processed files
    processed = set()
    if PROCESSED_LOG.exists():
        with open(PROCESSED_LOG, 'r') as f:
            processed = set(line.strip() for line in f if line.strip())

    # Find new submissions
    new_traces = []
    if DRIVE_SUBMISSIONS.exists():
        for trace_file in DRIVE_SUBMISSIONS.glob("*.trace"):
            if trace_file.name not in processed:
                new_traces.append(trace_file)

    if not new_traces:
        print("No new submissions found")
        print()
        return

    print(f"Found {len(new_traces)} new submission(s):")
    for trace in new_traces:
        print(f"  - {trace.name}")
    print()

    # Copy to user-wins directory
    copied = 0
    for trace_file in new_traces:
        dest = USER_WINS_DIR / trace_file.name

        # If file already exists, add timestamp to avoid overwrite
        if dest.exists():
            timestamp = datetime.datetime.now().strftime("%Y%m%d_%H%M%S")
            stem = trace_file.stem
            dest = USER_WINS_DIR / f"{stem}_{timestamp}.trace"

        try:
            shutil.copy2(trace_file, dest)
            print(f"✓ Copied: {trace_file.name} -> {dest.name}")

            # Mark as processed
            with open(PROCESSED_LOG, 'a') as f:
                f.write(f"{trace_file.name}\n")

            copied += 1
        except Exception as e:
            print(f"✗ Failed to copy {trace_file.name}: {e}")

    print()
    print(f"✓ Processed {copied} new submission(s)")
    print(f"✓ Total user wins: {len(list(USER_WINS_DIR.glob('*.trace')))}")
    print()
    print("=" * 60)

if __name__ == "__main__":
    main()
