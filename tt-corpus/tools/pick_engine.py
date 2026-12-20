#!/usr/bin/env python3
"""Pick the fork commit whose engine matches each TT game's version.
Needs: <work>/games.tsv, <work>/logs/*.log, a fork checkout with full history of solo/common.sbt
(FORK env, default ~/gjremus/cthulhu-wars). Writes <work>/gamecommit.tsv and <work>/vermap.tsv.
Exact version match where the version bump commit exists; otherwise the last same-family
version deployed before the game's last activity. Long async games can span versions, so
build_tt_corpus.py tries every built engine and keeps the best full replay."""
import os, subprocess, sys, datetime as dt
W = sys.argv[1]; FORK = os.environ.get("FORK", os.path.expanduser("~/gjremus/cthulhu-wars"))
git = lambda *a: subprocess.run(["git", "-C", FORK, *a], capture_output=True, text=True).stdout
vm = {}
for line in git("log", "--all", "--format=%H %ci", "--", "solo/common.sbt").splitlines():
    h, d, t, _ = line.split(" ")
    src = git("show", f"{h}:solo/common.sbt")
    for l in src.splitlines():
        if 'version :=' in l:
            v = l.split('"')[1].replace("Homebrew v ", ""); key = (h, f"{d} {t}")
            if v not in vm or key[1] < vm[v][1]: vm[v] = key
            break
fam = lambda v: "tt" if v.startswith("tcho") else "bb" if v.startswith("bubastis") else "hb" if v[:1] == "2" else "main"
last = {p[0]: int(p[3]) for p in (l.rstrip("\n").split("\t") for l in open(f"{W}/games.tsv")) if len(p) > 3 and p[3].isdigit()}
with open(f"{W}/gamecommit.tsv", "w") as out:
    for fn in sorted(os.listdir(f"{W}/logs"), key=lambda f: int(f.split(".")[0])):
        lines = open(f"{W}/logs/{fn}", encoding="utf-8").read().split("\n")
        if len(lines) < 3 or "TT:" not in lines[2]: continue
        gid = fn.split(".")[0]; v = lines[0].split(" ")[-1]
        n = len([x for x in lines[3:] if x.strip()])
        if v in vm: h, how = vm[v][0], "exact"
        else:
            d = dt.datetime.fromtimestamp(last.get(gid, 0) / 1000).strftime("%Y-%m-%d %H:%M:%S")
            c = [(dd, hh, vv) for vv, (hh, dd) in vm.items() if fam(vv) == fam(v) and dd <= d] or \
                [(dd, hh, vv) for vv, (hh, dd) in vm.items() if dd <= d]
            dd, h, vv = max(c); how = f"nearest:{vv}@{dd}"
        out.write(f"{gid}\t{v}\t{n}\t{h}\t{how}\n")
