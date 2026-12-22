# Training harness: build and run

    cd build
    ./fetch-engine.sh          # pinned fork engine (ENGINE_COMMIT) + engine-patches/
    sbt compile                # engine top-level solo/*.scala + ../mcts-src (+ stubs where needed)

Override the engine with `CW_ENGINE_DIR=/path/to/solo` (any checkout's `solo/`). The
browser-only engine files are excluded, and `engine-stubs/` fill in only the objects that
engine lacks.

## Recorded games → training
    # check that logs replay on this engine (setup read or inferred, legal-move match rate)
    sbt "runMain cws.GameLog ../tt-corpus/games/wins/tt-leng-1014-win-p1.trace"

    # HUMAN games (tt-corpus): extract each game on the engine version it was played on,
    # then train on the caches. Do not train on ../tt-corpus directly: the old logs replay
    # on this engine without errors but diverge from the real games (tt-corpus/README.md).
    ../tt-corpus/tools/era-extract.sh ../checkpoints/Run1_humancache
    CW_KIND_SLOTS=256 java -cp <cp> cws.PolicyRun traintrace ../checkpoints/Run1_humancache \
        ../checkpoint_backups/R39_iter11_20260916_155201 6 256 0.0001 --focus TT \
        --weights ../tt-corpus/manifest.tsv --tag Run1 --iter 0

    # BOT corpora (made on this engine): extract in parallel JVMs, then train on the caches
    java -cp <cp> cws.PolicyRun extract <traces> <ckpt> out/shard0.ex.gz --shard 0/8
    java -cp <cp> cws.PolicyRun traintrace out/ <ckpt> 4 256 0.0001

    # Caches record the action-kind vocabulary at the END of the file (format cw-extract-2) and
    # the CW_KIND_SLOTS they were made with; reading checks it. Caches from before 2026-12-20
    # had an empty vocabulary when extracted cold: re-extract them.

    # Divergence check: per-action state fingerprints on this engine vs an old one
    sbt "runMain cws.SigTraceHead <outDir> <log>..."   # compare with tt-corpus/tools/replay-src/SigTrace.scala

    # whole iteration 0 (bot corpus optional)
    ./run1-iter0.sh [--bot-corpus /path/to/sim/traces]

## Per-faction brain
    CW_FOCUS=TT              # brain plays only TT; opponents sampled from tuned bots
    CW_PLAYERS=4             # 3/4/5 → Earth 3-3 / 3-5 / 5-5
    CW_OPPONENTS=GC,CC,...   # opponent pool (default GC CC BG YS SL OW AN WW FB)
    CW_KIND_SLOTS=256        # action-kind one-hot width (64 = old checkpoints; they migrate)
    CW_EFFECTS=1             # add the 26 effect inputs to each candidate (ActionEffects.scala); checkpoints
                             # without them migrate in; extract caches record the width and must match
    CW_EFFECTS_DEBUG=1       # print every encoded candidate with its non-zero effects
    CW_SAMPLE_EVERY=48       # extract: keep 1 decision in K per game (bot corpus: ~20 per game; a kept
                             # decision is ~40 KB in memory, so all of them do not fit)
    CW_CKPT_DIR=<dir>        # checkpoint to load/save
    CW_MIN_SCORE_TT / CW_KILL_MIN_AP   # early termination, see ../tt-corpus/TT-THRESHOLDS.md

    sbt "runMain cws.FocusArena <ckptDir> <games> <sims> <hidden>"   # sims=0 → greedy

`FocusArena` results: WIN (GameOver, brain among the winners, so the 6-spellbook rule
applies), LOSS, NOWINNER, UNFINISHED (decision cap, not counted as a loss), broken down by tribe.
