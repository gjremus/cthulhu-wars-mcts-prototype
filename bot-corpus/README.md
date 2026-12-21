# Bot corpus for the TT brain (Run 1)

Games played by the tuned bots (GC CC BG YS SL WW OW AN TS FB DS) with
`cthulhu-wars-tools/sim/src/SimRunner.scala`, built against the harness engine
(`build/engine`, pinned commit + patches) so every game replays on it exactly.

Each `.log` is in server-log format: version line, name line, then the setup line
(`BG:Normal/DS:Normal/... HighPriests GateDiplomacy ... MapEarth55 PlayerCount(5)`),
then one action per line. `GameLog` reads the setup directly, so 3- and 5-player
games replay exactly instead of being inferred.

Two SimRunner changes are needed (local copy, not yet in cthulhu-wars-tools):
the setup header above in place of the HTML log, and `--pool=ow,ds,...`
to draw each game's factions only from a given set.

| File | Games | Factions | Options |
|---|---|---|---|
| `run1-phase1.tar.xz` | 5,997 | random 3/4/5 of OW DS GC BG AN YS SL (TT's most common tuned opponents in the human games) | High Priests, Gate Diplomacy, Async Actions; Earth 3-3 / 3-5 / 5-5 by player count |
| `run1-phase2.tar.xz` | ~4,000 | random 3/4/5 of all 11 tuned factions | `--rand-flags`: neutral monsters, High Priests, iGOOs 50% each; other toggles 30% |

    sbt "runMain cws.SimRunner rand 1500 --pool=ow,ds,gc,bg,an,ys,sl --hp --gate-dip --async --save-all"
    sbt "runMain cws.SimRunner rand 1000 --rand-flags --gate-dip --async --save-all"

Unpack with `tar -xJf run1-phase1.tar.xz`, then extract with
`CW_KIND_SLOTS=160 CW_EFFECTS=1 java -cp <cp> cws.PolicyRun extract p1-all <ckpt|cold> out/shardN.ex.gz --shard N/8`.
