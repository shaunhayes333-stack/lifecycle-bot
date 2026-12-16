#!/usr/bin/env python3
"""Turn the per-coin paths fetched by tools/shape_paths.py into runner chart lines (RunnerChart9521 format v1).

One line per coin, the same shape the phone's recorder saves, so the chart library's path read (PathShape9574) is tested on
real coins before the phone has saved any. A coin whose whole life is inside the provider's trade list (fewer than 300
trades, first trade at the pool's creation) is folded print by print on the recorder's grid with the buy / sell split
("sides":1). Any other coin is its one-minute candles ("sides":0: no split, the whole volume in buySol). Extra keys (kind,
src, reportPeakPct, decSec) are for the replay only. Standard library only. Data provided by GeckoTerminal.
"""
import datetime, glob, json, os, sys

SOL_USD = 57.8  # 14 Dec 2026, from the provider's own quote price; only used to put candle volume in SOL


def width(sec):
    return 1 if sec < 300 else 10 if sec < 3600 else 60 if sec < 21600 else 300


def iso_ms(v):
    try:
        return int(datetime.datetime.strptime(v, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=datetime.timezone.utc).timestamp() * 1000)
    except Exception:
        return 0


def sig(x):
    return float("%.5g" % x)


def from_trades(tr):
    t0 = tr[0][0]
    p0 = tr[0][2]
    bars = []
    for t, buy, px, amt, usd, who in tr:
        sol = usd / SOL_USD   # the quote token is not always SOL; the provider's usd size is
        s = t - t0
        if s >= 86400:
            break
        w = width(s)
        st = s // w * w
        x = px / p0
        if not bars or bars[-1][0] != st:
            bars.append([st, w, x, x, x, x, 0, 0, 0.0, 0.0])
        b = bars[-1]
        b[3] = max(b[3], x); b[4] = min(b[4], x); b[5] = x
        if buy:
            b[6] += 1; b[8] += sol
        else:
            b[7] += 1; b[9] += sol
    return t0 * 1000, p0, [[b[0], b[1], sig(b[2]), sig(b[3]), sig(b[4]), sig(b[5]), b[6], b[7], round(b[8], 4), round(b[9], 4)] for b in bars]


def from_minutes(mb):
    t0 = mb[0][0]
    p0 = mb[0][1]
    bars = []
    for t, o, h, l, c, v in mb:
        s = (t - t0) // 1000
        if s >= 86400:
            break
        # A provider fault, seen 14 Dec on Datacat, ARBION and WEIGHTS: one candle prints thousands of times the last
        # price on next to no volume. No coin did that; the path ends at the last true candle.
        if bars and (max(o, h, c) / p0 > 20 * bars[-1][5] or min(o, l, c) / p0 < bars[-1][5] / 20):
            break
        bars.append([s, 60, sig(o / p0), sig(max(o, h, c) / p0), sig(min(o, l, c) / p0), sig(c / p0), 0, 0, round(v / SOL_USD, 4), 0.0])
    return t0, p0, bars


def line(rec, pool_created_ms, kind):
    tr = rec.get("gt_trades") or []
    mb = rec.get("gt_bars") or []
    whole = 0 < len(tr) < 300 and pool_created_ms and abs(tr[0][0] * 1000 - pool_created_ms) <= 120_000
    if whole:
        t0, p0, bars = from_trades(tr); sides = 1; src = "trades"
    elif mb:
        t0, p0, bars = from_minutes(mb); sides = 0; src = "minutes"
    elif tr:
        t0, p0, bars = from_trades(tr); sides = 1; src = "trades_tail"
    else:
        return None
    born = pool_created_ms if pool_created_ms and abs(t0 - pool_created_ms) <= 120_000 else 0
    out = {"k": "RUNNER_CHART_9521", "v": 1, "m": rec.get("mint") or "", "sym": (rec.get("symbol") or (rec.get("name") or "").split(" / ")[0] or "")[:16].replace('"', ''),
           "why": "CONTROL" if kind == "control" else "BOT_RUNNER" if kind == "runner" else "BOUGHT" if kind == "traded" else "SCANNED",
           "final": 1, "t0": t0, "born": born, "p0": p0, "sides": sides, "src": src, "kind": kind,
           "reportPeakPct": rec.get("peak_pct"), "decSec": (int((rec["decision_ms"] - t0) / 1000) if rec.get("decision_ms") else None),
           "ntr": len(tr), "nmin": len(mb), "supply": ((rec.get("token") or (rec.get("gt") or {}).get("token") or {}).get("supply")),
           "traders": len(set(r[5] for r in tr)), "bars": bars}
    return json.dumps(out, separators=(",", ":"))


def main():
    data, out = sys.argv[1], sys.argv[2]
    n = 0
    with open(out, "w") as f:
        for fp in sorted(glob.glob(os.path.join(data, "paths", "*.json"))):
            rec = json.load(open(fp))
            pools = (rec.get("gt") or {}).get("pools") or []
            created = min([iso_ms(p.get("created_at")) for p in pools if p.get("created_at")] or [0])
            ln = line(rec, created, rec.get("kind") or "scanned")
            if ln:
                f.write(ln + "\n"); n += 1
        for fp in sorted(glob.glob(os.path.join(data, "controls", "*.json"))):
            rec = json.load(open(fp))
            ln = line(rec, iso_ms(rec.get("created_at")), "control")
            if ln:
                f.write(ln + "\n"); n += 1
    print("lines", n)


if __name__ == "__main__":
    main()
