"""Join two point-in-time decision replays. A ledger or a log excerpt alone cannot stand in for a replay."""
import hashlib
import json
import math
from pathlib import Path

IDENTITY = ("mint","birth_ms","lane","setup","episode","source")
STAGES = ("heard","qualified","fdg","allowed","ticket","sent","confirmed")
TIMES = {"heard_decision": ("heard","fdg"), "decision_buy": ("fdg","confirmed"),
         "heard_buy": ("heard","confirmed"), "send_confirm": ("sent","confirmed")}


def read(path, sha):
    data = Path(path).read_bytes()
    rows = {}
    for line in data.decode("utf-8-sig").splitlines():
        r = json.loads(line)
        key = tuple(r[f] for f in IDENTITY)
        if (key in rows or r["commit"] != sha or any(not str(v or "").strip() for v in key)
                or type(r["birth_ms"]) != int or r["birth_ms"] <= 0):
            raise ValueError("Require one observation per exact asset, birth, lane, setup, episode and source")
        if r["kind"] != "replay" or r["arm"] not in ("bot", "manual", "paper", "mixed"):
            raise ValueError("Keep live, replay, intervention and paper evidence separate")
        if not r.get("tape") or not r.get("scenario") or not r.get("cost_model"):
            raise ValueError("Missing frozen tape identity, assumptions or costs")
        # null means no receipt before the fixed horizon. Missing fields are incomplete instrumentation.
        start, end = r["from_ms"], r["until_ms"]
        if any(type(v) != int for v in (start, end)) or not 0 < start < end:
            raise ValueError("Invalid observation window")
        last = start
        for name in STAGES:
            t = r[name]
            if t is not None:
                if type(t) != int or not last <= t <= end:
                    raise ValueError("Out of order or future observation")
                last = t
        if any(r[b] is not None and r[a] is None for a,b in zip(STAGES, STAGES[1:])):
            raise ValueError("Broken path. Recover the missing receipt before comparison")
        if r["confirmed"] is not None and not r.get("position_id"):
            raise ValueError("Missing lot")
        money = r["net_after_cost_sol"]
        if money is not None and (r["confirmed"] is None or r.get("closed") is not True or
            r.get("reconciled") is not True or type(money) not in (float,int) or not math.isfinite(money)):
            raise ValueError("Require reconciled final cash for the whole confirmed lot")
        rows[key] = r
    if not rows:
        raise ValueError("Empty replay")
    return rows, hashlib.sha256(data).hexdigest()


def duration(row, a, b):
    return row[b] - row[a] if row[b] is not None and row[a] is not None else None


def paired(before, after, reference, candidate):
    if reference == candidate:
        raise ValueError("Identical versions")
    a, ah = read(before, reference)
    b, bh = read(after, candidate)
    pairs, excluded = [], []
    for key in sorted(a.keys() | b.keys()):
        x, y = a.get(key), b.get(key)
        if not x or not y:
            excluded.append([key, "absent from candidate" if x else "absent from reference"])
            continue
        if any(x[n] != y[n] for n in ("from_ms","until_ms","tape","scenario","cost_model")):
            raise ValueError("Mismatch in input tape, observation horizon, timing or costs")
        if x["arm"] != "bot" or y["arm"] != "bot":
            excluded.append([key, "non-automatic"])
            continue
        row = dict(zip(IDENTITY,key))
        row["reached"] = {stage: [x[stage] is not None,y[stage] is not None] for stage in STAGES}
        row["timing_ms"] = {}
        for name, (start, stop) in TIMES.items():
            u, v = duration(x,start,stop), duration(y,start,stop)
            row["timing_ms"][name] = [u,v,v-u if None not in (u,v) else None]
        for label in ("position_id", "net_after_cost_sol", "entry_cost_sol"):
            row[label] = [x.get(label),y.get(label)]
        u,v = row["net_after_cost_sol"]
        row["paired_closed_cash_delta_sol"] = v-u if None not in (u,v) else None
        pairs.append(row)
    summary = {}
    for stage in STAGES:
        counts = {"recovered":0, "lost":0, "both":0, "neither":0}
        for row in pairs:
            left,right = row["reached"][stage]
            counts[("both" if left else "neither") if left==right else "recovered" if right else "lost"] += 1
        summary[stage] = counts
    return dict(sha256=[ah,bh], paired=pairs, excluded=excluded, receipts=summary,
                limits="Conditional time differences exclude any missing endpoint. Replay is not live profit or equity.")
