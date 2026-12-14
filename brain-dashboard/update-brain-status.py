#!/usr/bin/env python3
"""
Update brain training status for admin dashboard.
Checks current state and writes status JSON file.
"""

import json
import subprocess
from pathlib import Path
from datetime import datetime

def get_brain_status():
    """Determine current brain training phase and status."""

    status = {
        "phase": "Unknown",
        "details": "",
        "last_updated": datetime.now().isoformat(),
        "run_id": "Run 1",
        "iteration": None,
        "progress": "",
        "checkpoint": None,
        "checkpoint_time": None,
        "eta": None
    }

    # Check for latest checkpoint
    checkpoint_dir = Path('/Users/gremus/cthulhu-wars-mcts-prototype/checkpoints')
    if checkpoint_dir.exists():
        run1_checkpoints = sorted(checkpoint_dir.glob('Run1_iter*'),
                                  key=lambda p: p.stat().st_mtime,
                                  reverse=True)
        if run1_checkpoints:
            latest = run1_checkpoints[0]
            status["checkpoint"] = latest.name
            status["checkpoint_time"] = datetime.fromtimestamp(latest.stat().st_mtime).isoformat()

            # Extract iteration from checkpoint name
            import re
            match = re.search(r'iter(\d+)', latest.name)
            if match:
                status["iteration"] = int(match.group(1))

    # Check if corpus generation is running
    result = subprocess.run(['ps', 'aux'], capture_output=True, text=True)
    processes = result.stdout

    # Phase 1: Generating Traces
    if 'balance-to-10k' in processes or 'ow-favorable' in processes or 'SimRunner' in processes:
        status["phase"] = "Generating Traces"

        # Check tally file for progress
        tally_file = Path('/Users/gremus/claude-projects/cthulhu-wars/sim/balance-tally.json')
        history_file = Path('/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/tally-history.json')

        if tally_file.exists():
            with open(tally_file) as f:
                tally = json.load(f)

            # Base OW wins from tally
            ow_wins = tally.get('OW', 0)

            # Add wins from current batch (win-logs not yet converted to traces)
            win_logs_dir = Path('/Users/gremus/claude-projects/cthulhu-wars/sim/win-logs')
            if win_logs_dir.exists():
                import re
                for log_file in win_logs_dir.glob('*.txt'):
                    try:
                        content = log_file.read_text()
                        match = re.search(r"<span class='[^']+'>([^<]+)</span> won", content)
                        if match and match.group(1).strip() == 'Opener of the Way':
                            ow_wins += 1
                    except:
                        pass
            remaining = max(0, 10000 - ow_wins)

            # Load or initialize history
            history = []
            if history_file.exists():
                with open(history_file) as f:
                    history = json.load(f)

            # Track maximum wins seen (to handle fluctuations from batch processing)
            max_ow_wins = ow_wins
            if history:
                max_ow_wins = max(ow_wins, max(h["ow_wins"] for h in history))

            # Add current snapshot
            current_time = datetime.now().isoformat()
            history.append({
                "timestamp": current_time,
                "ow_wins": ow_wins,
                "max_ow_wins": max_ow_wins
            })

            # Keep only last 3 hours of snapshots (12 snapshots at 15-min intervals)
            if len(history) > 12:
                history = history[-12:]

            # Save history
            with open(history_file, 'w') as f:
                json.dump(history, f)

            # Calculate rate and ETA using maximum wins over the whole time window
            eta_text = ""
            if len(history) >= 2:
                # Get the earliest max and current max
                first_max = history[0].get("max_ow_wins", history[0].get("ow_wins", 0))
                current_max = max_ow_wins

                if current_max > first_max:
                    from datetime import datetime as dt
                    first_time = dt.fromisoformat(history[0]["timestamp"])
                    last_time = dt.fromisoformat(history[-1]["timestamp"])
                    time_delta_minutes = (last_time - first_time).total_seconds() / 60

                    if time_delta_minutes > 0:
                        wins_gained = current_max - first_max
                        wins_per_minute = wins_gained / time_delta_minutes

                        if wins_per_minute > 0.01:  # Avoid division by zero / very small numbers
                            remaining_from_max = max(0, 10000 - current_max)
                            minutes_to_completion = remaining_from_max / wins_per_minute
                            hours = int(minutes_to_completion / 60)
                            mins = int(minutes_to_completion % 60)

                            if hours > 0:
                                eta_text = f" (ETA: {hours}h {mins}m)"
                                status["eta"] = f"{hours}h {mins}m"
                            else:
                                eta_text = f" (ETA: {mins}m)"
                                status["eta"] = f"{mins}m"

            status["details"] = f"OW wins: {ow_wins:,} / 10,000{eta_text}"
            status["progress"] = f"{ow_wins} / 10,000"
        else:
            # Check total traces
            sim_dir = Path('/Users/gremus/claude-projects/cthulhu-wars/sim/traces')
            if sim_dir.exists():
                trace_count = len(list(sim_dir.glob('*.trace')))
                status["details"] = f"{trace_count:,} traces generated"
                status["progress"] = f"{trace_count:,} / 220,000"

        return status

    # Phase 2: Initial Training (traintrace mode)
    if 'PolicyRun' in processes and 'traintrace' in processes:
        status["phase"] = "Initial Training"
        status["iteration"] = 0  # Initial training is iter 0

        # Check training logs for progress
        log_file = Path('/tmp/r41-phase3a-training.log')
        if log_file.exists():
            lines = log_file.read_text().split('\n')
            # Look for games played in training
            games_trained = 0
            total_games = 200700  # 200k bot + 700 user win copies

            for line in reversed(lines[-200:]):
                if 'Game' in line and '/' in line:
                    # Try to extract "Game X / Y" pattern
                    import re
                    match = re.search(r'Game (\d+)\s*/\s*(\d+)', line)
                    if match:
                        games_trained = int(match.group(1))
                        total_games = int(match.group(2))
                        break

            status["details"] = f"Training on 200k bot corpus"
            status["progress"] = f"{games_trained:,} / {total_games:,}"
        else:
            status["details"] = "Bot corpus pre-training"
            status["progress"] = "0 / 200,700"

        return status

    # Phase 3: Brain Playing (selfplay/arena)
    if 'PolicyRun' in processes:
        status["phase"] = "Brain Playing"

        # Check for iteration number
        runtag_file = Path('/tmp/cw_runtag.txt')
        if runtag_file.exists():
            status["run_id"] = runtag_file.read_text().strip()

        # Check canonical store for latest iteration
        store_file = Path('/Users/gremus/cthulhu-wars-mcts-prototype/brain-dashboard/canonical-store.json')
        if store_file.exists():
            with open(store_file) as f:
                store = json.load(f)

            if store:
                latest = store[0]
                iter_num = latest.get('iter', '?')
                game_type = latest.get('type', 'unknown')
                game_count = latest.get('game_count', 0)

                status["iteration"] = iter_num

                if game_type == 'arena':
                    win_rate = latest.get('arena_win_rate', 0) * 100
                    status["details"] = f"Iter {iter_num}: Arena evaluation ({win_rate:.0f}% win rate)"
                    status["progress"] = f"{game_count} / 8 games"  # Arena is typically 8 games
                else:
                    status["details"] = f"Iter {iter_num}: Self-play training"
                    # Self-play varies, show current count
                    status["progress"] = f"{game_count} games"
        else:
            status["details"] = "Self-play in progress"
            status["progress"] = "0 games"

        return status

    # Phase 4: Iterative Training (training on brain games between self-play)
    # Check if training is happening on selfplay/arena traces
    if 'PolicyRun' in processes:
        # Check if this is training mode (not selfplay/arena mode)
        # Look for training logs
        train_log = Path('/tmp/cw_training.log')
        if train_log.exists():
            lines = train_log.read_text().split('\n')
            # Look for training progress
            games_trained = 0
            total_games = 1000  # Default estimate

            for line in reversed(lines[-100:]):
                if 'Training' in line or 'Epoch' in line:
                    status["phase"] = "Iterative Training"
                    # Try to extract game count
                    import re
                    match = re.search(r'(\d+)\s*/\s*(\d+)', line)
                    if match:
                        games_trained = int(match.group(1))
                        total_games = int(match.group(2))
                    break

            if status["phase"] == "Iterative Training":
                status["details"] = "Training on self-play games"
                status["progress"] = f"{games_trained} / {total_games}"
                return status

    # Check if we have recent checkpoint indicating iterative phase
    checkpoint_dir = Path('/Users/gremus/cthulhu-wars-mcts-prototype/checkpoints')
    if checkpoint_dir.exists():
        # Find latest R41 checkpoint
        r41_checkpoints = sorted(checkpoint_dir.glob('R41_iter*'),
                                key=lambda p: p.stat().st_mtime,
                                reverse=True)

        if r41_checkpoints:
            latest_ckpt = r41_checkpoints[0].name
            # Extract iteration number
            import re
            match = re.search(r'iter(\d+)', latest_ckpt)
            if match:
                iter_num = int(match.group(1))
                if iter_num > 1:  # Iter 1 is initial training
                    status["phase"] = "Iterative Training"
                    status["iteration"] = iter_num
                    status["details"] = f"Completed iter {iter_num}"
                    status["progress"] = f"Iter {iter_num}"
                    return status

    # Check if corpus is complete but training hasn't started
    marker_file = Path('/Users/gremus/cthulhu-wars-mcts-prototype/bot-corpus-R41/.corpus-200k-ready')
    if marker_file.exists():
        status["phase"] = "Ready to Train"
        status["details"] = "Corpus generation complete, waiting for training to start"
        status["progress"] = "100%"
        return status

    # Default: Idle
    status["phase"] = "Idle"
    status["details"] = "No active brain training detected"

    return status


if __name__ == "__main__":
    status = get_brain_status()

    # Write to local file
    output_file = Path(__file__).parent / 'brain-status.json'
    with open(output_file, 'w') as f:
        json.dump(status, f, indent=2)

    print(f"Brain status updated: {status['phase']}")
    print(f"  Details: {status['details']}")
    if status['progress']:
        print(f"  Progress: {status['progress']}")
