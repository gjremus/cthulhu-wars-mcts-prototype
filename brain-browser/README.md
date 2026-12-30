# Brain in the browser: speed test

Compiles the pinned engine (`../build/engine/solo`) and the search in `../mcts-src` for the browser with Scala.js.
Not the live game. Blocks marked `JVM-ONLY` in `mcts-src` are left out; `js-src/` replaces what needs Java reflection:
`DeepCopy.scala` copies a position in memory (the old `brain-web/` port replayed the whole game for every search).

    sbt fullLinkJS                        # target/scala-2.13/cw-brain-browser-opt/main.js
    node browser-test.js <data> <main.js> parity 1,2          # write the outputs, then compare.py against the JVM's
    node browser-test.js <data> <main.js> 1:64,4:64 1,2 16    # cores:searches, games, every 16th decision

`<data>` holds `best.policy`, `best.value`, `best.kinds`, and per game `okN.txt` (a self-play trace) and `okN.seat`
(seating, e.g. `YS,TT,FB,AN`). The JVM side is `cws.SpeedProbe`. Only traces that replay to the end are usable.

Results, 2026-12-30: TT Leng brain of restart4 round 8, i7-3770, Chromium 160, training running on all cores:

| Searches per decision | Cores | Mean | Slowest |
|---|---|---|---|
| 16 | 1 | 0.57 s | 1.29 s |
| 64 | 1 | 2.55 s | 5.67 s |
| 64 | 4 | 0.99 s | 2.83 s |
| 160 | 4 | 1.98 s | 4.20 s |
| 320 | 4 | 7.57 s | 15.09 s |

34 decisions from 4 games (the 320 row was measured later, with the PC busier); a TT turn has about 2.4 decisions. All 511 decisions of those games score the same as on
the JVM. With several cores, each runs its own smaller search; merging them, and how well that plays, is not tested.
Field names must survive linking (no Closure compiler, no minifying), or `DeepCopy` and `EngineGlobals` break.
