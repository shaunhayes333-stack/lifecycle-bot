#!/usr/bin/env python3
"""
AATE re-look simulation, per coin.

Reads an aate_edge_research_*.jsonl.gz export and answers one question:
if the bot bought each coin at the moment its cap doubled after a bot look,
what would each of those buys have done?

Rule simulated (this is the rule the build implements):
  TRIGGER  a coin's price reaches TRIGGER_X times its price at a bot look
           (default 2.0 = the cap doubled since that look).
           One buy per coin: the earliest look after which it doubled.
  ENTRY    at the trigger price (look price * TRIGGER_X).
  EXIT     half the position sells at +50 % net,
           the other half sells at +200 % net,
           15 % stop on whatever is still held.
  COST     the row's own round-trip cost (3 % when the row has none).

How each buy is graded from the row (peak and end price of the forward window):
  peak_from_buy = (1 + peakPct/100) / TRIGGER_X - 1
  end_from_buy  = (1 + gross/100)   / TRIGGER_X - 1
  WON      peak_from_buy >= 50 % + cost
  OVER200  peak_from_buy >= 200 % + cost
  STOPPED  not WON and end_from_buy <= -15 %
  FLAT     everything else (sold at the window's end price)

  first half  = +50          if WON
                -15 - cost   if STOPPED
                end - cost   otherwise
  second half = +200                         if OVER200
                clip(end, -15, +200) - cost  if WON only
                same as first half           otherwise
  net per buy = 0.5 * first half + 0.5 * second half

Known limits (state them with every result):
  * The long windows hold only the peak and the end price. A dip of 15 % between
    the buy and +50 % is not visible, so some WON buys would have stopped first.
  * The buy is assumed to land at the trigger price.
  * Only rows with a priced outcome are used (quality9043 == PRICED).

Usage:
  python3 relook_sim.py aate_edge_research_XXXX.jsonl.gz [--trigger 2.0] [--csv out.csv]
"""
import argparse
import csv
import gzip
import json
import statistics
from datetime import datetime, timedelta, timezone

HALF1_TARGET = 50.0     # % net, first half
HALF2_TARGET = 200.0    # % net, second half
STOP = 15.0             # % stop
DEFAULT_COST = 3.0      # % round trip when the row carries none
WINDOWS_MIN = (60, 240, 1440)
BRISBANE = timezone(timedelta(hours=10))


def load(path):
    """Yield one dict per priced row: mint, t, window, cap, peak, end, cost, market, verdict, lane."""
    with gzip.open(path, "rt") as f:
        for line in f:
            try:
                r = json.loads(line)
            except ValueError:
                continue
            if r.get("quality9043") != "PRICED":
                continue
            peak, gross, cap = r.get("peakPct"), r.get("gross"), r.get("mcap")
            if peak is None or gross is None or not cap or cap <= 0:
                continue
            cost = r.get("cost")
            yield {
                "mint": r["mint"], "t": r["t"], "win": int(r["horizonMs"] // 60000),
                "cap": float(cap), "peak": float(peak), "end": float(gross),
                "cost": float(cost) if cost is not None else DEFAULT_COST,
                "market": r.get("mkt9107", ""), "verdict": r.get("verdict9075", ""),
                "lane": r.get("lane", ""),
            }


def grade(row, trigger):
    """Grade one re-look buy. Returns (result, net_pct, peak_from_buy, end_from_buy)."""
    cost = row["cost"]
    peak = ((1 + row["peak"] / 100.0) / trigger - 1) * 100.0
    end = ((1 + row["end"] / 100.0) / trigger - 1) * 100.0
    won = peak >= HALF1_TARGET + cost
    over = peak >= HALF2_TARGET + cost
    stopped = (not won) and end <= -STOP
    if won:
        half1 = HALF1_TARGET
    elif stopped:
        half1 = -STOP - cost
    else:
        half1 = end - cost
    if over:
        half2 = HALF2_TARGET
    elif won:
        half2 = max(-STOP, min(HALF2_TARGET, end)) - cost
    else:
        half2 = half1
    result = "OVER200" if over else "WON" if won else "STOPPED" if stopped else "FLAT"
    return result, 0.5 * half1 + 0.5 * half2, peak, end


def simulate(rows, window, trigger):
    """One buy per coin: the earliest look in this window after which the coin reached the trigger."""
    looks = {}
    for r in rows:
        if r["win"] != window:
            continue
        key = (r["mint"], r["t"])
        if key not in looks:            # several lanes share one look; keep the first row
            looks[key] = r
    ordered = sorted(looks.values(), key=lambda r: r["t"])
    coins_looked = len({r["mint"] for r in ordered})
    need = (trigger - 1) * 100.0
    buys, seen = [], set()
    for r in ordered:
        if r["mint"] in seen or r["peak"] < need:
            continue
        seen.add(r["mint"])
        result, net, peak, end = grade(r, trigger)
        buys.append({
            "day": datetime.fromtimestamp(r["t"] / 1000, BRISBANE).strftime("%m-%d"),
            "look_time_brisbane": datetime.fromtimestamp(r["t"] / 1000, BRISBANE).strftime("%Y-%m-%d %H:%M:%S"),
            "mint": r["mint"], "market": r["market"], "forward_window_min": window,
            "cap_at_look": round(r["cap"], 1), "relook_buy_cap": round(r["cap"] * trigger, 1),
            "peak_pct_from_buy": round(peak, 1), "end_pct_from_buy": round(end, 1),
            "result": result, "sim_net_pct": round(net, 1),
            "bot_verdict_at_look": r["verdict"], "lane": r["lane"],
        })
    return coins_looked, buys


def summarise(window, coins_looked, buys):
    n = len(buys)
    if n == 0:
        print(f"{window} min: no coin reached the trigger")
        return
    c = {k: sum(1 for b in buys if b["result"] == k) for k in ("WON", "OVER200", "STOPPED", "FLAT")}
    won = c["WON"] + c["OVER200"]
    nets = [b["sim_net_pct"] for b in buys]
    print(f"\n== {window} min forward window")
    print(f"coins looked at {coins_looked} | re-look buys {n} ({n / coins_looked * 100:.1f}%)")
    print(f"won +50%: {won} ({won / n * 100:.0f}%) | of those over +200%: {c['OVER200']} | "
          f"stopped: {c['STOPPED']} | flat at end: {c['FLAT']}")
    print(f"net per buy after cost: mean {statistics.mean(nets):.1f}% | median {statistics.median(nets):.1f}%")
    for day in sorted({b["day"] for b in buys}):
        d = [b for b in buys if b["day"] == day]
        dw = sum(1 for b in d if b["result"] in ("WON", "OVER200"))
        ds = sum(1 for b in d if b["result"] == "STOPPED")
        print(f"  {day}: buys {len(d)} | won {dw} | stopped {ds}")
    for lo, hi, name in ((0, 1e4, "under $10k"), (1e4, 2.5e4, "$10k-25k"), (2.5e4, 6e4, "$25k-60k"),
                         (6e4, 1.5e5, "$60k-150k"), (1.5e5, 1e15, "over $150k")):
        d = [b for b in buys if lo < b["relook_buy_cap"] <= hi]
        if d:
            dw = sum(1 for b in d if b["result"] in ("WON", "OVER200"))
            ds = sum(1 for b in d if b["result"] == "STOPPED")
            print(f"  buy cap {name}: buys {len(d)} | won {dw} | stopped {ds} | "
                  f"median net {statistics.median([b['sim_net_pct'] for b in d]):.1f}%")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("research_file")
    ap.add_argument("--trigger", type=float, default=2.0, help="price multiple since the look that triggers the buy")
    ap.add_argument("--csv", help="write every simulated buy, one row per coin per window")
    a = ap.parse_args()
    rows = list(load(a.research_file))
    print(f"priced rows {len(rows)} | trigger {a.trigger}x | half at +{HALF1_TARGET:.0f}%, "
          f"half at +{HALF2_TARGET:.0f}%, stop {STOP:.0f}%")
    everything = []
    for w in WINDOWS_MIN:
        looked, buys = simulate(rows, w, a.trigger)
        summarise(w, looked, buys)
        everything += buys
    if a.csv and everything:
        with open(a.csv, "w", newline="") as f:
            wr = csv.DictWriter(f, fieldnames=list(everything[0].keys()))
            wr.writeheader()
            wr.writerows(everything)
        print(f"\nwrote {len(everything)} rows to {a.csv}")


if __name__ == "__main__":
    main()
