#!/usr/bin/env python3
"""
AATE workshop: prove a change per coin BEFORE it touches live money.

Every proposed change to the bot is one of three things: open a door that refuses coins, change an exit, or look at a
coin again. This script takes the bot's own exports and answers, coin by coin, the question each proposal leaves open:

  DOORS   "this door refused N runners" is half the story. For every door: of the coins behind it, how many reached
          the target, how many were trash, how many did the label never see move? A door is worth opening only when
          the winners behind it outnumber the losers two to one on both halves of the days.
  EXITS   the same buys under each exit ladder: what each coin banked, not a lane average.
  RUNNERS the pipeline report's coin-by-coin runner rows: which door bound each 4x+ runner, and what was banked.

Inputs (any combination; each section prints only when its input is given):
  --dataset   aate_edge_dataset_8537_*.jsonl.gz   decision rows with the features the bot read and a 15 min label
  --research  aate_edge_research_*.jsonl.gz       priced forward windows (peakPct, gross) with the bot's verdict per look
  --report    aate_pipeline_*.txt                 the pipeline report (RUNNERS, COIN BY COIN section)
  --out DIR   write one CSV per section: every coin on its own row

One coin is counted once per day per section (its first look), never once per decision.

Classes (dataset, net after cost under the labelled exit):
  RUNNER >= +100 %   HIT >= +25 %   TRASH <= -25 %   UNSEEN net within 1.5 points of minus its cost (the label never saw
  the coin move: it is ungraded, not bad)   SMALL everything else.

Door verdicts:
  OPEN_PAPER_FIRST  winners (HIT + RUNNER) >= 2 x TRASH on the first half of the days AND the second half, >= 10 winners
  KEEP              TRASH > winners on both halves
  UNPROVEN          anything else (say so; do not open it on a runner count alone)

Known limits, printed with every run:
  * Dataset labels are 5 or 15 minute windows under the bot's own stop: a coin that dips and then runs is a loss here.
  * Dataset doors are RE-CREATED from the features on the row (liquidity, holders, forecast, cost). The row does not carry
    the refusing door, so EXECUTION_ECONOMICS, NO_SUPPORTED_EDGE and LIVE_STAGE_UNREAD can only be graded from --research,
    whose rows carry verdict9075.
  * Research windows hold only the peak and the end price: target-before-stop order is unknown inside a window.
  * Entry is assumed at the look price. The bot's measured decision-to-fill delay is not applied.
"""
import argparse
import csv
import gzip
import json
import os
import re
import statistics
from collections import Counter, defaultdict
from datetime import datetime, timezone

HIT, RUNNER, TRASH, UNSEEN_BAND = 25.0, 100.0, -25.0, 1.5
MIN_WINNERS, WIN_TO_LOSS = 10, 2.0
DEFAULT_COST = 3.0


def day_of(t_ms):
    return datetime.fromtimestamp(t_ms / 1000, timezone.utc).strftime("%m-%d")


def num(r, k):
    v = r.get(k)
    return float(v) if isinstance(v, (int, float)) and v == v else None


def classify(net, cost):
    """Class of one labelled decision. UNSEEN: the label is just the cost, so the coin was never seen to move."""
    if net >= RUNNER:
        return "RUNNER"
    if net >= HIT:
        return "HIT"
    if net <= TRASH:
        return "TRASH"
    if cost is not None and abs(net + cost) <= UNSEEN_BAND:
        return "UNSEEN"
    return "SMALL"


def pump_mint(mint):
    return mint.endswith("pump")


# Doors re-created from the features on a dataset row. Each returns True when the door would stand in the coin's way.
def _lt(r, k, x):
    v = num(r, k)
    return v is not None and v < x


def _ge(r, k, x):
    v = num(r, k)
    return v is not None and v >= x


def _on_curve(r):
    c = num(r, "curve")
    return pump_mint(r["mint"]) and c is not None and 0.0 < c < 1.0


FEATURE_DOORS = [
    ("LIQ_UNDER_500_ON_PUMP_CURVE", "LANE_LIQ_BELOW_FLOOR_8140 where the coin is still on its curve (a bad read, proposal 6)",
     lambda r: _lt(r, "liq", 500.0) and _on_curve(r)),
    ("LIQ_UNDER_500_OFF_CURVE", "LANE_LIQ_BELOW_FLOOR_8140 on a pool (a genuinely thin coin)",
     lambda r: _lt(r, "liq", 500.0) and not _on_curve(r)),
    ("ONE_WALLET_5PCT_NOT_CREATOR", "TOP_HOLDER_CONCENTRATION where the big wallet is not the creator (proposal 5 would pass these)",
     lambda r: _ge(r, "top1Pct", 5.0) and not _ge(r, "devHeldPct", 5.0)),
    ("ONE_WALLET_5PCT_IS_CREATOR", "TOP_HOLDER_CONCENTRATION where the creator holds 5 % or more (proposal 5 keeps refusing)",
     lambda r: _ge(r, "top1Pct", 5.0) and _ge(r, "devHeldPct", 5.0)),
    ("TOP10_OVER_50PCT", "top-10 wallets hold half the supply", lambda r: _ge(r, "top", 50.0)),
    ("FORECAST_NEGATIVE", "the edge model's forecast is below zero (EDGE_MODEL_NEGATIVE_8537)", lambda r: _lt(r, "pred", 0.0)),
    ("COST_OVER_5PCT", "round-trip cost above 5 % (a cost-only refusal, standard S11)", lambda r: _ge(r, "cost", 5.0)),
    ("DEEP_POOL_9569", "REFERENCE, already live: off pump.fun, liq >= $10k and >= 1.5x cap, cap < $20k",
     lambda r: (not pump_mint(r["mint"])) and _ge(r, "liq", 10_000.0) and _lt(r, "mcap", 20_000.0)
     and num(r, "mcap") and num(r, "liq") >= 1.5 * num(r, "mcap")),
]


def read_jsonl(path):
    op = gzip.open if path.endswith(".gz") else open
    with op(path, "rt", errors="replace") as f:
        for line in f:
            try:
                yield json.loads(line)
            except ValueError:
                continue


def verdict_of(counts, halves):
    """counts: Counter of classes. halves: two Counters (first / second half of the days)."""
    wins = counts["HIT"] + counts["RUNNER"]

    def side(c):
        w = c["HIT"] + c["RUNNER"]
        return w, c["TRASH"]
    (w1, t1), (w2, t2) = side(halves[0]), side(halves[1])
    if wins >= MIN_WINNERS and w1 >= WIN_TO_LOSS * t1 and w2 >= WIN_TO_LOSS * t2 and w1 > 0 and w2 > 0:
        return "OPEN_PAPER_FIRST"
    if t1 > w1 and t2 > w2:
        return "KEEP"
    return "UNPROVEN"


def grade_group(rows):
    """rows: [(mint, day, cls, net)] one per coin per day. Returns (counts, halves, per-day Counters, median net)."""
    days = sorted({d for _, d, _, _ in rows})
    first = set(days[:max(1, len(days) // 2)]) if len(days) > 1 else set(days)
    counts, halves, per_day = Counter(), [Counter(), Counter()], defaultdict(Counter)
    for _, d, c, _ in rows:
        counts[c] += 1
        halves[0 if d in first else 1][c] += 1
        per_day[d][c] += 1
    return counts, halves, per_day, (statistics.median([n for *_, n in rows]) if rows else 0.0)


def doors_from_dataset(path, out):
    """First look per coin per day, meme lanes. Each door graded on the coins behind it that the bot did not admit."""
    first = {}
    n = 0
    for r in read_jsonl(path):
        lane, net, t, mint = r.get("lane", ""), num(r, "net"), r.get("t"), r.get("mint")
        if not mint or net is None or not t or lane.startswith(("CRYPTO", "EVM")):
            continue
        n += 1
        key = (mint, day_of(t))
        if key not in first or t < first[key]["t"]:
            first[key] = r
    coins = list(first.values())
    print(f"\n===== DOORS, from the dataset: {n} meme decisions -> {len(coins)} first looks (one per coin per day)")
    table, detail = [], []
    groups = [("EVERY_COIN", "baseline: everything the bot looked at", lambda r: True, None),
              ("BOT_ADMITTED", "baseline: what the bot admitted", lambda r: True, True),
              ("BOT_REFUSED", "baseline: what the bot did not admit", lambda r: True, False)]
    groups += [(k, why, fn, False) for k, why, fn in FEATURE_DOORS]
    for name, why, fn, admitted in groups:
        rows = []
        for r in coins:
            if admitted is not None and bool(r.get("admitted")) != admitted:
                continue
            try:
                if not fn(r):
                    continue
            except (TypeError, KeyError):
                continue
            cls = classify(r["net"], num(r, "cost"))
            rows.append((r["mint"], day_of(r["t"]), cls, r["net"]))
            detail.append({"door": name, "mint": r["mint"], "day": day_of(r["t"]), "lane": r.get("lane", ""), "class": cls,
                           "net_pct": round(r["net"], 1), "liq": num(r, "liq"), "mcap": num(r, "mcap"), "cost": num(r, "cost")})
        counts, halves, per_day, med = grade_group(rows)
        v = verdict_of(counts, halves) if admitted is False and name != "BOT_REFUSED" else "-"
        table.append((name, len(rows), counts, med, v, why, per_day))
    print(f"{'door':30s} {'coins':>6s} {'RUNNER':>6s} {'HIT':>5s} {'TRASH':>6s} {'UNSEEN':>6s} {'SMALL':>6s} {'median':>7s}  verdict")
    for name, k, c, med, v, why, per_day in table:
        print(f"{name:30s} {k:6d} {c['RUNNER']:6d} {c['HIT']:5d} {c['TRASH']:6d} {c['UNSEEN']:6d} {c['SMALL']:6d} {med:+7.1f}  {v}")
        if v != "-":
            print("    " + why)
            print("    by day (winners/trash): " + "  ".join(
                f"{d} {pc['HIT'] + pc['RUNNER']}/{pc['TRASH']}" for d, pc in sorted(per_day.items())))
    write_csv(out, "doors_dataset.csv", detail)
    return table


LADDERS = [
    ("TP18_ALL", "CORE seed: everything out at +18 %", [(1.0, 18.0)], 15.0),
    ("TP25_ALL", "ShitCoin / ProjectSniper: everything out at +25 %", [(1.0, 25.0)], 15.0),
    ("TP30_ALL", "ShitCoinExpress: everything out at +30 %", [(1.0, 30.0)], 15.0),
    ("HALF50_HALF200", "re-look rule: half at +50 %, half at +200 %", [(0.5, 50.0), (0.5, 200.0)], 15.0),
    ("HALF50_REST_RIDES", "proposal 1: half at +50 %, the rest rides to the window end", [(0.5, 50.0), (0.5, 1e9)], 15.0),
]


def ladder_net(peak, end, cost, legs, stop):
    """
    Net (%) of one buy at the look price under a ladder, from a window's peak and end (both % from the look).
    A leg sells at its target when the peak reached target + cost; a leg that did not sells at the end price, floored at
    the stop. If no leg sold and the end is at or below the stop, the whole buy stopped. Order inside the window is unknown.
    """
    sold_any = any(peak >= tgt + cost for _, tgt in legs)
    total = 0.0
    for frac, tgt in legs:
        if peak >= tgt + cost:
            total += frac * tgt
        elif not sold_any and end <= -stop:
            total += frac * (-stop - cost)
        else:
            total += frac * (max(-stop, end) - cost)
    return total


def research_rows(path):
    for r in read_jsonl(path):
        if r.get("quality9043") != "PRICED":
            continue
        peak, gross, t, mint = num(r, "peakPct"), num(r, "gross"), r.get("t"), r.get("mint")
        if peak is None or gross is None or not t or not mint:
            continue
        cost = num(r, "cost")
        yield {"mint": mint, "t": t, "win": int((r.get("horizonMs") or 0) // 60000), "peak": peak, "end": gross,
               "cost": cost if cost is not None else DEFAULT_COST, "verdict": str(r.get("verdict9075") or ""),
               "lane": r.get("lane", "")}


def door_of(verdict):
    """REFUSE:LIVE_STAGE_UNREAD_8711@SHITCOIN -> ('REFUSE', 'LIVE_STAGE_UNREAD_8711'); ADMIT:X@LANE -> ('ADMIT', 'X')."""
    m = re.match(r"\s*([A-Z_]+)[:=]([^@\s]+)", verdict)
    if not m:
        return ("UNKNOWN", verdict[:40] or "NONE")
    return m.group(1), m.group(2)


def research_sections(path, window, out):
    looks = {}
    for r in research_rows(path):
        if r["win"] != window:
            continue
        key = (r["mint"], day_of(r["t"]))
        if key not in looks or r["t"] < looks[key]["t"]:
            looks[key] = r
    rows = list(looks.values())
    print(f"\n===== EXITS, from the research export: {len(rows)} first looks per coin per day, {window} min window, buy at the look")
    if not rows:
        print("no priced rows in this window")
        return
    detail = []
    print(f"{'ladder':20s} {'coins':>6s} {'>=+25':>6s} {'>=+100':>7s} {'<=-15':>6s} {'median':>7s} {'sum':>9s}")
    for name, why, legs, stop in LADDERS:
        nets = [ladder_net(r["peak"], r["end"], r["cost"], legs, stop) for r in rows]
        print(f"{name:20s} {len(nets):6d} {sum(n >= 25 for n in nets):6d} {sum(n >= 100 for n in nets):7d} "
              f"{sum(n <= -15 for n in nets):6d} {statistics.median(nets):+7.1f} {sum(nets):+9.0f}   {why}")
    big = [r for r in rows if r["peak"] >= 300.0]
    print(f"on the {len(big)} coins that reached 4x inside the window, median banked per ladder: " + "  ".join(
        f"{name} {statistics.median([ladder_net(r['peak'], r['end'], r['cost'], legs, stop) for r in big]):+.0f}%"
        for name, _, legs, stop in LADDERS) if big else "no coin reached 4x inside the window")

    print(f"\n===== DOORS, exact, from the research export's verdict per look ({window} min, ladder HALF50_HALF200)")
    legs, stop = LADDERS[3][2], LADDERS[3][3]
    by_door = defaultdict(list)
    for r in rows:
        kind, door = door_of(r["verdict"])
        net = ladder_net(r["peak"], r["end"], r["cost"], legs, stop)
        cls = "RUNNER" if net >= RUNNER else "HIT" if net >= HIT else "TRASH" if net <= -15.0 else "SMALL"
        by_door[(kind, door)].append((r["mint"], day_of(r["t"]), cls, net))
        detail.append({"verdict": kind, "door": door, "mint": r["mint"], "day": day_of(r["t"]), "lane": r["lane"],
                       "peak_pct": round(r["peak"], 1), "end_pct": round(r["end"], 1), "class": cls, "net_pct": round(net, 1)})
    print(f"{'verdict:door':52s} {'coins':>6s} {'RUNNER':>6s} {'HIT':>5s} {'STOPPED':>7s} {'median':>7s}  verdict")
    for (kind, door), g in sorted(by_door.items(), key=lambda kv: -len(kv[1])):
        counts, halves, _, med = grade_group(g)
        v = verdict_of(counts, halves) if kind not in ("ADMIT", "ALLOW") else "-"
        print(f"{(kind + ':' + door)[:52]:52s} {len(g):6d} {counts['RUNNER']:6d} {counts['HIT']:5d} {counts['TRASH']:7d} {med:+7.1f}  {v}")
    write_csv(out, f"doors_research_{window}m.csv", detail)


def runner_rows(path, out):
    text = open(path, errors="replace").read().split("\n")
    try:
        start = next(i for i, line in enumerate(text) if "RUNNERS, COIN BY COIN" in line)
    except StopIteration:
        print("\n===== RUNNERS: the report has no coin-by-coin runner section")
        return
    rows = []
    for line in text[start + 1:]:
        if line.startswith("====="):
            break
        m = re.match(r"\s+(\S{32,44})\s+(\S+)\s+\+(\d+)%\s+lane=(\S+)\s+stage=(\S+)\s+gate=(\S+)", line)
        if not m:
            continue
        mint, sym, peak, lane, stage, gate = m.groups()
        banked = re.search(r"banked=([+-][\d.]+)%", line)
        adm = re.search(r"admission=(\S+)", line)
        safety = re.search(r"safety=(\S+)", line)
        rows.append({"mint": mint, "symbol": sym, "peak_pct": int(peak), "lane": lane, "stage": stage,
                     "binding_gate": re.sub(r"^CANDIDATE_ADMISSION_8136_", "", gate),
                     "qualified": bool(re.search(r"qualified=\[[A-Z]", line)), "admission": adm.group(1) if adm else "",
                     "safety": safety.group(1) if safety else "", "banked_pct": float(banked.group(1)) if banked else None})
    print(f"\n===== RUNNERS, from the report: {len(rows)} coins that ran 4x+ in 24 h")
    print(f"natively qualified by a lane: {sum(r['qualified'] for r in rows)} | admitted: "
          f"{sum(r['admission'].startswith('ADMIT') for r in rows)} | held: {sum(r['banked_pct'] is not None for r in rows)}")
    for r in rows:
        if r["banked_pct"] is not None:
            print(f"  held {r['symbol']} peak +{r['peak_pct']}% banked {r['banked_pct']:+.2f}% ({r['stage']})")
    print("binding door per runner (this counts runners only: see DOORS for what else sits behind each door):")
    for gate, k in Counter(r["binding_gate"] for r in rows).most_common():
        q = sum(1 for r in rows if r["binding_gate"] == gate and r["qualified"])
        print(f"  {k:3d}  {gate}   (a lane had qualified {q})")
    write_csv(out, "runners_report.csv", rows)


def write_csv(out, name, rows):
    if not out or not rows:
        return
    os.makedirs(out, exist_ok=True)
    p = os.path.join(out, name)
    with open(p, "w", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        w.writeheader()
        w.writerows(rows)
    print(f"    wrote {len(rows)} rows to {p}")


def main():
    ap = argparse.ArgumentParser(description="Prove a change per coin before it touches live money.")
    ap.add_argument("--dataset")
    ap.add_argument("--research")
    ap.add_argument("--report")
    ap.add_argument("--window", type=int, default=60, help="research forward window in minutes (60, 240 or 1440)")
    ap.add_argument("--out")
    a = ap.parse_args()
    if not (a.dataset or a.research or a.report):
        ap.error("give at least one of --dataset, --research, --report")
    print("AATE workshop. Limits: dataset labels are 5-15 min under the bot's stop; dataset doors are re-created from features; "
          "research windows hold only peak and end; entry at the look price, no fill delay.")
    if a.report:
        runner_rows(a.report, a.out)
    if a.dataset:
        doors_from_dataset(a.dataset, a.out)
    if a.research:
        research_sections(a.research, a.window, a.out)


if __name__ == "__main__":
    main()
