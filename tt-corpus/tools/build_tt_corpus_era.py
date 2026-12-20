#!/usr/bin/env python3
"""Rebuild the TT corpus so that EVERY TT game is used, replayed on its own era engine.

Second-stage builder. It runs after the first build (build_tt_corpus.py, which fetched the
logs and found each game's engine) and after tools/era-extract.sh has replayed every game
on the engine version it was played on.

Inputs (work dir W):
  W/norm/<id>.log        server logs, normalized (ReloadAction dropped, cut-off lines closed)
  W/engine-final.tsv     id -> era engine (sha9) the game replays on
  W/extract.txt          one line per game from `PolicyRun extract` on that engine
                         (performed/total, decisions, policy examples, OVER:winners)
  W/nsig/<id>.sig        per-action state fingerprints from that engine (doom,power,es,sb,...)
  <corpus>/manifest.tsv  the previous manifest: tribe/seats/version, and the result columns
                         of games that already finished on their era engine

Output: <corpus>/games/**.trace (anonymized, normalized), manifest.tsv, corpus_files.txt,
summary.json.  Usage: build_tt_corpus_era.py W <corpus>
"""
import json, os, re, sys, shutil
from collections import defaultdict

W, OUT = sys.argv[1], sys.argv[2]

old = [l.rstrip("\n").split("\t") for l in open(f"{OUT}/manifest.tsv", encoding="utf-8")]
H = old[0]
prev = {r[0]: dict(zip(H, r)) for r in old[1:]}
eng = dict(l.split() for l in open(f"{W}/engine-final.tsv"))

ext = {}
pat = re.compile(r"^(\d+) (\w+)\s+\S+\s+(\d+)/(\d+)\s+dec=\s*(\d+)\s+legal=\s*(\d+)\s+value=\s*(\d+)\s+policy=\s*(\d+)\s+label=(\w+)\s+(\S+)")
for l in open(f"{W}/extract.txt"):
    m = pat.match(l)
    if m:
        gid, e, done, total, dec, legal, val, pol, lab, res = m.groups()
        ext[gid] = dict(engine=e, replayed=int(done), total=int(total), decisions=int(dec), legal=int(legal),
                        policy_examples=int(pol), over=res.startswith("OVER"),
                        winners=res.split(":", 1)[1].split(",") if res.startswith("OVER:") else [])

def final_state(gid):
    last = None
    for l in open(f"{W}/nsig/{gid}.sig"):
        i, s = l.rstrip("\n").split("\t", 1)
        if not s.startswith("ERROR"):
            last = s
    out = {}
    for part in last.split("|"):
        f, v = part.split(":", 1)
        d, p, es, sb = (int(x) for x in v.split(",")[:4])
        out[f] = dict(doom=d, es=es, sb=sb)
    return out

def tier(r):
    human = r["tt_controller"] == "Human"
    if r["status"] == "finished":
        if r["tt_won"]:
            t, v, p = "win", 10, 1.0
        elif r["tt_all6"] and (r["tt_place"] == 2 or r["margin"] >= -5):
            t, v, p = "strong_loss", 4, 0.5
        elif r["tt_all6"] or (r["tt_spellbooks"] == 5 and r["tt_place"] == 2):
            t, v, p = "suboptimal_loss", 2, 0.2
        else:
            t, v, p = "poor_loss", 1, 0.0
        return (t, v, p if human else 0.0)
    # No game over: no outcome to learn a value from, but a human's TT moves are still
    # human TT play. Kept for policy (imitation) at a low weight; openings count too.
    if not human or r["policy_examples"] == 0:
        return ("excluded", 0, 0.0)
    if r["replayed"] >= 1000:
        return ("unfinished_long", 0, 0.3)
    return ("opening", 0, 0.2)

rows = []
for gid in sorted(prev, key=int):
    p = prev[gid]
    x = ext.get(gid)
    r = dict(id=int(gid), tribe=p["tribe"], players=int(p["players"]), map=p["map"], tt_controller=p["tt_controller"],
             version=p["version"], engine=eng.get(gid, ""), seats=p["seats"], actions=x["total"] if x else int(p["actions"]))
    if not x:
        r.update(status="unreplayable", replayed=0, policy_examples=0, decisions=0, legal_match=0)
    else:
        r.update(replayed=x["replayed"], policy_examples=x["policy_examples"], decisions=x["decisions"], legal_match=x["legal"])
        fs = final_state(gid)
        if x["over"]:
            r["status"] = "finished"
            r["winners"] = ",".join(x["winners"])
            if p["status"] == "finished" and p["winners"] == r["winners"]:
                # unchanged result from the first build (score includes revealed ES values)
                for k in ("tt_won", "tt_place", "tt_score", "tt_spellbooks", "tt_all6", "margin", "field"):
                    r[k] = p[k]
                r["tt_won"] = p["tt_won"] == "True"; r["tt_all6"] = p["tt_all6"] == "True"
                r["tt_place"] = int(p["tt_place"]); r["margin"] = int(p["margin"]); r["tt_spellbooks"] = int(p["tt_spellbooks"])
            else:
                # newly finished: rank by doom (unrevealed ES are counted, value unknown)
                order = sorted(fs, key=lambda f: (f not in x["winners"], -fs[f]["doom"]))
                tt = fs["TT"]
                top = max(fs[f]["doom"] for f in fs if f != "TT")
                r.update(tt_won="TT" in x["winners"], tt_place=order.index("TT") + 1, tt_score=tt["doom"],
                         tt_spellbooks=tt["sb"], tt_all6=tt["sb"] >= 6, margin=tt["doom"] - top,
                         field=" ".join(f"{f}={fs[f]['doom']}/{fs[f]['sb']}sb" for f in order))
        else:
            r["status"] = "complete_log_no_gameover" if x["replayed"] >= x["total"] - 1 else "partial_replay"
            order = sorted(fs, key=lambda f: -fs[f]["doom"])
            r.update(winners="", tt_won=False, tt_score=fs["TT"]["doom"], tt_spellbooks=fs["TT"]["sb"],
                     tt_all6=fs["TT"]["sb"] >= 6, field=" ".join(f"{f}={fs[f]['doom']}/{fs[f]['sb']}sb" for f in order))
    r["tier"], r["value_weight"], r["policy_weight"] = tier(r) if x else ("excluded", 0, 0.0)
    rows.append(r)

# ---- write -------------------------------------------------------------------
for sub in ("wins", "losses", "unfinished", "openings"):
    shutil.rmtree(f"{OUT}/games/{sub}", ignore_errors=True)
corpus = []
for r in rows:
    if r["tier"] == "excluded":
        r["file"] = ""
        continue
    sub = {"opening": "openings", "unfinished_long": "unfinished"}.get(r["tier"], "wins" if r.get("tt_won") else "losses")
    res = "p1" if r.get("tt_won") else ("unfinished" if r["status"] != "finished" else f"p{r['tt_place']}")
    name = f"tt-{r['tribe'].lower()}-{r['id']}-{r['tier']}-{res}.trace"
    os.makedirs(f"{OUT}/games/{sub}", exist_ok=True)
    txt = open(f"{W}/norm/{r['id']}.log", encoding="utf-8").read()
    # real player names -> faction code (cosmetic action; the replay is unchanged)
    txt = re.sub(r'^SetPlayerNameAction\(([A-Z]+), "[^"]*"\)', r'SetPlayerNameAction(\1, "\1")', txt, flags=re.M)
    open(f"{OUT}/games/{sub}/{name}", "w", encoding="utf-8").write(txt)
    r["file"] = f"games/{sub}/{name}"
    corpus += [r["file"]] * r["value_weight"]

cols = ["id", "file", "tier", "value_weight", "policy_weight", "status", "tribe", "players", "map", "tt_controller",
        "tt_won", "tt_place", "tt_score", "tt_spellbooks", "tt_all6", "margin", "winners", "field",
        "version", "engine", "actions", "replayed", "decisions", "legal_match", "policy_examples", "seats"]
with open(f"{OUT}/manifest.tsv", "w", encoding="utf-8") as m:
    m.write("\t".join(cols) + "\n")
    for r in rows:
        m.write("\t".join(str(r.get(c, "")) for c in cols) + "\n")
with open(f"{OUT}/corpus_files.txt", "w") as f:
    f.write("\n".join(corpus) + "\n")
summ = defaultdict(int)
for r in rows:
    summ[r["tier"]] += 1
json.dump(dict(tiers=summ, games=rows), open(f"{OUT}/summary.json", "w"), indent=1, default=str)

tot = defaultdict(lambda: [0, 0, 0.0])
for r in rows:
    t = tot[r["tier"]]; t[0] += 1; t[1] += r.get("policy_examples", 0) if r["policy_weight"] > 0 else 0
    t[2] += r.get("policy_examples", 0) * r["policy_weight"]
for k, (n, pe, wpe) in sorted(tot.items()):
    print(f"{k:16s} games={n:3d} TT policy examples={pe:5d} (weighted {wpe:7.1f})")
