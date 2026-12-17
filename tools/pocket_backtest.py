#!/usr/bin/env python3
"""Pocket backtest (R180): grade a pocket rule coin by coin on one or more hours exports, path-aware and uncapped.

Each coin is graded once, on its first one-hour decision row. The order of the window's peak and low is not recorded, so the
grade is bounded: pessimistic assumes the stop came first whenever the low reached it. Per-day groups are printed, and the
gate passes only if the pocket shows a win rate of at least --min-win with a positive pessimistic EV, overall and on every
day with at least --min-day coins. Missing days stay missing; nothing is filled in.

    python3 tools/pocket_backtest.py hoursA.jsonl.gz [hoursB.jsonl.gz ...] [--pocket off_pump|pump|all]
"""
import argparse, collections, gzip, json, statistics, sys

STOP, HALF = 15.0, 50.0
COST_DEFAULT = 2.9
HOUR_MS = 3_600_000


def grade(peak, low, end_gross, cost, stop=STOP, half=HALF):
    """(pessimistic, optimistic, stop_hit). Mirrors PathGrade9613.grade9613."""
    if None in (peak, low, end_gross, cost):
        return None
    hit = low <= -stop
    ran = peak >= half
    pess = (-stop - cost) if hit else ((0.5 * half + 0.5 * end_gross) if ran else end_gross) - cost
    if ran:
        opt = 0.5 * half + 0.5 * max(end_gross, 0.0) - cost
    elif hit:
        opt = -stop - cost
    else:
        opt = end_gross - cost
    return pess, opt, hit


def stale_reference(row):
    """The window's low sits above the decision price, or the decision cap was never read: the reference price is stale or unread,
    so the coin's run is measured from the wrong baseline. It is listed, never counted as a win or a runner (R181)."""
    cap = row.get("mcap")
    return row["minPct"] > 0 or cap is None or cap <= 0


def is_pump(mint):
    return mint.endswith("pump")


def in_off_pump_pocket(row):
    """Mirrors CandidateAdmission8136.inPocket9612: not a pump.fun mint, cap $10k-$30k, pool $15k-$50k."""
    cap, liq = row.get("mcap"), row.get("liq")
    if cap is None or liq is None or is_pump(row["mint"]):
        return False
    return 10_000.0 <= cap < 30_000.0 and 15_000.0 <= liq < 50_000.0


POCKETS = {"off_pump": in_off_pump_pocket, "pump": lambda r: is_pump(r["mint"]), "all": lambda r: True}


def day_of(t_ms):
    return int((t_ms / 1000 + 36000) // 86400)  # Brisbane day


def load_first_decisions(paths):
    seen = {}
    for p in paths:
        with gzip.open(p, "rt") as f:
            for line in f:
                r = json.loads(line)
                if r.get("horizonMs") != HOUR_MS or r.get("peakPct") is None or r.get("minPct") is None or r.get("gross") is None:
                    continue
                seen[(r["mint"], r["t"], r.get("lane"), r.get("setup"))] = r
    first = {}
    for r in seen.values():
        if r["mint"] not in first or r["t"] < first[r["mint"]]["t"]:
            first[r["mint"]] = r
    return list(first.values())


def evaluate(rows, pocket):
    sel = [r for r in rows if POCKETS[pocket](r)]
    graded = []
    for r in sel:
        g = grade(r["peakPct"], r["minPct"], r["gross"], r.get("cost") or COST_DEFAULT)
        if g:
            graded.append((r, g))
    return graded


def summarise(graded):
    graded = [(r, g) for r, g in graded if not stale_reference(r)]
    n = len(graded)
    if not n:
        return {"n": 0}
    pess = [g[0] for _, g in graded]
    opt = [g[1] for _, g in graded]
    return {"n": n, "stale": 0, "win_pess": sum(x > 0 for x in pess) / n, "ev_pess": statistics.mean(pess),
            "win_opt": sum(x > 0 for x in opt) / n, "ev_opt": statistics.mean(opt),
            "ran100": sum(r["peakPct"] >= 100 for r, _ in graded), "ran800": sum(r["peakPct"] >= 800 for r, _ in graded),
            "stop_hit": sum(g[2] for _, g in graded)}


def write_ledger(graded, path):
    """One row per token: its own readings and its own grade. Group rates are summaries of this file, never a verdict on a coin class."""
    import csv
    with open(path, "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["mint", "day", "lane", "setup", "cap", "liq", "peakPct", "lowPct", "endGrossPct", "costPct",
                    "pessimistic", "optimistic", "stopHit", "staleReference"])
        for r, g in sorted(graded, key=lambda x: x[0]["t"]):
            w.writerow([r["mint"], day_of(r["t"]), r.get("lane"), r.get("setup"), r.get("mcap"), r.get("liq"), r["peakPct"],
                        r["minPct"], r["gross"], r.get("cost") or COST_DEFAULT, round(g[0], 3), round(g[1], 3), g[2],
                        stale_reference(r)])


def gate(graded, min_win=0.5, min_day=5):
    total = summarise(graded)
    if total["n"] == 0:
        return False, ["no coins in the pocket"], total
    why = []
    if total["win_pess"] < min_win:
        why.append(f"pessimistic win {total['win_pess']:.0%} < {min_win:.0%}")
    if total["ev_pess"] <= 0:
        why.append(f"pessimistic EV {total['ev_pess']:.1f}% not positive")
    by_day = collections.defaultdict(list)
    for r, g in graded:
        by_day[day_of(r["t"])].append((r, g))
    for d, v in sorted(by_day.items()):
        if len(v) >= min_day:
            s = summarise(v)
            if s["win_pess"] < min_win or s["ev_pess"] <= 0:
                why.append(f"day {d}: n={s['n']} win {s['win_pess']:.0%} EV {s['ev_pess']:.1f}%")
    return not why, why, total


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("exports", nargs="+")
    ap.add_argument("--pocket", choices=sorted(POCKETS), default="off_pump")
    ap.add_argument("--min-win", type=float, default=0.5)
    ap.add_argument("--min-day", type=int, default=5)
    ap.add_argument("--ledger", help="write one row per token (its readings and its own grade) to this CSV")
    a = ap.parse_args(argv)
    rows = load_first_decisions(a.exports)
    base = summarise(evaluate(rows, "all"))
    graded = evaluate(rows, a.pocket)
    ok, why, tot = gate(graded, a.min_win, a.min_day)
    stale = [r for r, _ in graded if stale_reference(r)]
    print(f"stale-reference coins in this pocket, listed and not counted: {len(stale)}")
    if a.ledger:
        write_ledger(graded, a.ledger)
        print(f"per-token ledger: {len(graded)} rows -> {a.ledger}")
    print(f"coins graded {base['n']}  base: win {base['win_pess']:.0%} EV {base['ev_pess']:.1f}% (pessimistic)")
    if tot["n"]:
        print(f"pocket {a.pocket}: n={tot['n']} win {tot['win_pess']:.0%}..{tot['win_opt']:.0%} EV {tot['ev_pess']:.1f}%..{tot['ev_opt']:.1f}% "
              f"+100={tot['ran100']} +800={tot['ran800']} stopHit={tot['stop_hit']}")
        by_day = collections.defaultdict(list)
        for r, g in graded:
            by_day[day_of(r["t"])].append((r, g))
        for d, v in sorted(by_day.items()):
            s = summarise(v)
            print(f"  day {d}: n={s['n']} win {s['win_pess']:.0%} EV {s['ev_pess']:.1f}%")
    print("GATE " + ("PASS" if ok else "FAIL: " + "; ".join(why)))
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
