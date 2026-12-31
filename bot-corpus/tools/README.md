# Bot-game tools

- `CorpusGen.scala` + `AllBots.scala`: play bots-only games (compile against a frozen brain build). Mix chosen by the owner on 2026-12-30:
  Earth maps, 3-5 players, 11 factions, the seven core neutral Monsters in 25% of games, no iGOOs, Terrors or neutral Cultists. Fixed settings (each when its faction plays): OW 10 Gates with 4 players, OW Mutants 1 Power, Demand Sacrifice needs Tsathoggua.
- `chk.py <dir> [players]`: per-faction health check (Summons, all 6 books, wins) against healthy bots. Run it after every engine update.
- `negotiations.py` (run inside the set's folder): how often the Daemon Sultan demand is unpaid, and who refuses in each auction.
- `rep.sh <gamesDir> <out>`: replay the games on the brain's engine. `anopt.sh`: The Ancients by option (paths of the first set).
- `gen.sh <games per worker> <workers> <outDir> <tag> [classpath file]`: run the generator in parallel.
