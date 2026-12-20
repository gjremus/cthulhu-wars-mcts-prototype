#!/usr/bin/env python3
"""Build the Tcho-Tcho (TT) training corpus from CWO server game logs + engine replays.

Inputs (scratch dir): logs/<id>.log (server log: version, name, setup, actions...),
gamecommit.tsv (id, version, n_actions, matched engine commit, how), replay-merged.tsv
(engine, id, faction, doom, unrevealed_es, total, spellbooks, allSB, gates, over, n, ok, firstErr, err).

Output: <out>/games/*.trace, <out>/manifest.tsv, <out>/corpus_files.txt, <out>/summary.json
"""
import json, os, re, sys, shutil
from collections import defaultdict

S, OUT = sys.argv[1], sys.argv[2]

gc = {}
for l in open(f"{S}/gamecommit.tsv"):
    gid, ver, n, commit, how = l.rstrip("\n").split("\t")
    gc[gid] = dict(version=ver, n=int(n), commit=commit, how=how)

runs = defaultdict(dict)  # (gid, engine) -> faction -> row
for l in open(f"{S}/replay-merged.tsv"):
    p = l.rstrip("\n").split("\t")
    if len(p) < 13 or p[2] == "SETUPFAIL":
        continue
    eng, gid, f = p[0], p[1], p[2]
    runs[(gid, eng)][f] = dict(doom=int(p[3]), es=int(p[4]), score=int(p[5]), sb=int(p[6]),
                               allsb=p[7] == "true", over=p[9], n=int(p[10]), ok=int(p[11]))

def best_run(gid):
    cands = [(eng, fs) for (g, eng), fs in runs.items() if g == gid and "TT" in fs]
    if not cands:
        return None, None
    def key(c):
        eng, fs = c
        t = fs["TT"]
        return (t["over"].startswith("OVER"), t["ok"], gc[gid]["commit"].startswith(eng))
    return max(cands, key=key)

def header(gid):
    lines = open(f"{S}/logs/{gid}.log", encoding="utf-8").read().split("\n")
    tribe = next((m.group(1) for m in (re.search(r"TTChooseTribeAction\(TT, Tribe(\w+)\)", x) for x in lines) if m), "Unknown")
    setup = lines[2]
    seats = [s.split(":") for s in setup.split(" ")[0].split("/")]
    opts = setup.split(" ")[1:]
    mp = next((o for o in opts if o.startswith("Map")), "MapEarth35")
    return lines, tribe, seats, mp, opts

rows = []
for gid in sorted(gc, key=int):
    if gc[gid]["n"] < 1:
        continue
    lines, tribe, seats, mp, opts = header(gid)
    tt_ctrl = dict(seats).get("TT", "?")
    eng, fs = best_run(gid)
    r = dict(id=int(gid), tribe=tribe, players=len(seats), seats="/".join(f"{a}:{b}" for a, b in seats),
             tt_controller=tt_ctrl, map=mp, version=gc[gid]["version"], actions=gc[gid]["n"],
             engine=eng or "", engine_match=bool(eng and gc[gid]["commit"].startswith(eng)))
    if not fs:
        r.update(replayed=0, status="unreplayable")
    else:
        tt = fs["TT"]
        over = tt["over"]
        winners = over.split(":", 1)[1].split(",") if over.startswith("OVER") and ":" in over else []
        finished = over.startswith("OVER")
        scores = {f: v["score"] for f, v in fs.items()}
        # Place: winners first; everyone else by final score (competition ranking)
        order = sorted(fs, key=lambda f: (f not in winners, -scores[f]))
        place = 1 + sum(1 for f in order if (f in winners) > ("TT" in winners) or
                        ((f in winners) == ("TT" in winners) and scores[f] > scores["TT"]))
        top = max(scores[f] for f in fs if f != "TT")
        r.update(replayed=tt["ok"], status="finished" if finished else
                 ("complete_log_no_gameover" if tt["ok"] >= tt["n"] - 20 else "partial_replay"),
                 winners=",".join(winners), tt_won="TT" in winners, tt_place=place, tt_score=scores["TT"],
                 tt_doom=tt["doom"], tt_unrevealed_es=tt["es"], tt_spellbooks=tt["sb"], tt_all6=tt["allsb"],
                 best_opponent_score=top, margin=scores["TT"] - top,
                 field=" ".join(f"{f}={scores[f]}/{fs[f]['sb']}sb" for f in order))
    rows.append(r)

# ---- Tiering -------------------------------------------------------------------
# value_weight : copies in corpus_files.txt for VALUE-net training (TrainTrace). Losses are
#                kept here on purpose: the value net needs losing positions labelled as losses.
# policy_weight: weight if/when TT moves are used for imitation (policy) training. Losses are
#                down-weighted ("suboptimal") or excluded so the brain doesn't copy losing play.
def tier(r):
    if r.get("status") != "finished":
        if r.get("status") == "complete_log_no_gameover" and r.get("actions", 0) >= 1000:
            return "unfinished_long", 0, 0      # kept on disk for reference; no final result, so not trained by default
        return "excluded", 0, 0
    if r["tt_won"]:
        return "win", 10, 1.0
    if r["tt_all6"] and (r["tt_place"] == 2 or r["margin"] >= -5):
        return "strong_loss", 4, 0.5        # all 6 SBs, 2nd / within 5 doom: near-optimal play
    if r["tt_all6"] or (r["tt_spellbooks"] == 5 and r["tt_place"] == 2):
        return "suboptimal_loss", 2, 0.2    # mostly-right plan, lost the race
    return "poor_loss", 1, 0.0              # <=5 SBs and off the pace: value-only negative example

for r in rows:
    r["tier"], r["value_weight"], r["policy_weight"] = tier(r)

# ---- Write outputs -------------------------------------------------------------
os.makedirs(f"{OUT}/games", exist_ok=True)
cols = ["id", "file", "tier", "value_weight", "policy_weight", "status", "tribe", "players", "map", "tt_controller",
        "tt_won", "tt_place", "tt_score", "tt_spellbooks", "tt_all6", "margin", "winners", "field",
        "version", "engine", "engine_match", "actions", "replayed", "seats"]
corpus_rows = None
with open(f"{OUT}/manifest.tsv.tmp", "w") as m:
    m.write("\t".join(cols) + "\n")
    for r in rows:
        m.write("\t".join(str(r.get(c, "")) for c in cols) + "\n")

corpus = []
for r in rows:
    if r["tier"] == "excluded":
        continue
    sub = "unfinished" if r["tier"] == "unfinished_long" else ("wins" if r.get("tt_won") else "losses")
    res = "p1" if r.get("tt_won") else ("unfinished" if r["status"] != "finished" else f"p{r['tt_place']}")
    name = f"tt-{r['tribe'].lower()}-{r['id']}-{r['tier']}-{res}.trace"
    os.makedirs(f"{OUT}/games/{sub}", exist_ok=True)
    # Copy the server log, replacing real player names with the faction code (cosmetic action;
    # replay results are unchanged — verified for every game in this corpus).
    txt = open(f"{S}/logs/{r['id']}.log", encoding="utf-8").read()
    txt = re.sub(r'^SetPlayerNameAction\(([A-Z]+), "[^"]*"\)', r'SetPlayerNameAction(\1, "\1")', txt, flags=re.M)
    open(f"{OUT}/games/{sub}/{name}", "w", encoding="utf-8").write(txt)
    r["file"] = f"games/{sub}/{name}"
    corpus += [r["file"]] * r["value_weight"]
with open(f"{OUT}/corpus_files.txt", "w") as f:
    f.write("\n".join(corpus) + "\n")

summ = defaultdict(int)
for r in rows:
    summ[r["tier"]] += 1
with open(f"{OUT}/manifest.tsv", "w") as m:
    m.write("\t".join(cols) + "\n")
    for r in rows:
        m.write("\t".join(str(r.get(c, "")) for c in cols) + "\n")
os.remove(f"{OUT}/manifest.tsv.tmp")
json.dump(dict(tiers=summ, games=rows), open(f"{OUT}/summary.json", "w"), indent=1, default=str)
for r in rows:
    if r["tier"] != "excluded" or r.get("actions", 0) >= 300:
        print(f"{r['id']:>5} {r['tier']:<16} {r.get('status',''):<24} {r['tribe']:<10} {r['players']}p "
              f"won={r.get('tt_won','')!s:<5} place={r.get('tt_place','')} TT={r.get('tt_score','')}/{r.get('tt_spellbooks','')}sb "
              f"margin={r.get('margin','')} | {r.get('field','')}")
print(dict(summ))
