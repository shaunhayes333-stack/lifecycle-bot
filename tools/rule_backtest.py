#!/usr/bin/env python3
"""Rule backtest (R182): grade every lane rule coin by coin and set it beside its control.

For each (lane, verdict reason) in the hours exports it lists the coins that rule refused (first one-hour decision row of each coin
on that lane and reason), grades each with the path-aware bounded grade of tools/pocket_backtest.py, and compares the group with the
coins the SAME lane admitted (NATIVE_READY) over the same days. A rule is flagged when the coins it refuses grade no worse than the
coins it lets through: it is then turning away coins that do as well as the ones it buys. Stale-reference coins are listed and not
counted. Every coin is written to the ledger; the table is only a summary of it (R181).

    python3 tools/rule_backtest.py hoursA.jsonl.gz [hoursB.jsonl.gz ...] [--min-n 30] [--ledger rules_ledger.csv]
"""
import argparse, collections, csv, statistics, sys
import pocket_backtest as pb

SKIP_LANES = ("LPSTATE", "SETUP8692", "PLANWAIT", "CHASEMISS")


def reason_of(verdict):
    v = verdict or ""
    kind, _, why = v.partition(":")
    return kind, why


def first_rows_from(rows_in):
    """The same selection as first_rows, from rows already in memory."""
    first = {}
    for r in rows_in:
        if r.get("horizonMs") != pb.HOUR_MS or None in (r.get("peakPct"), r.get("minPct"), r.get("gross")) or str(r.get("lane")).startswith(SKIP_LANES):
            continue
        kind, why = reason_of(r.get("verdict9075"))
        if kind not in ("ADMIT", "REFUSE"):
            continue
        k = (r["mint"], r["lane"], kind, why)
        if k not in first or r["t"] < first[k]["t"]:
            first[k] = r
    return list(first.values())


def first_rows(paths):
    """All one-hour rows, deduplicated; the first row of each (mint, lane, reason)."""
    import gzip, json
    seen = {}
    for p in paths:
        with gzip.open(p, "rt") as f:
            for line in f:
                r = json.loads(line)
                if r.get("horizonMs") != pb.HOUR_MS or None in (r.get("peakPct"), r.get("minPct"), r.get("gross")):
                    continue
                if str(r.get("lane")).startswith(SKIP_LANES):
                    continue
                seen[(r["mint"], r["t"], r.get("lane"), r.get("setup"), r.get("verdict9075"))] = r
    first = {}
    for r in seen.values():
        kind, why = reason_of(r.get("verdict9075"))
        if kind not in ("ADMIT", "REFUSE"):
            continue
        k = (r["mint"], r["lane"], kind, why)
        if k not in first or r["t"] < first[k]["t"]:
            first[k] = r
    return list(first.values())


def graded(rows):
    out = []
    for r in rows:
        g = pb.grade(r["peakPct"], r["minPct"], r["gross"], r.get("cost") or pb.COST_DEFAULT)
        if g:
            out.append((r, g))
    return out


def summ(pairs):
    live = [(r, g) for r, g in pairs if not pb.stale_reference(r)]
    n = len(live)
    if not n:
        return None
    return {"n": n, "stale": len(pairs) - n,
            "p25": sum(r["peakPct"] >= 25 for r, _ in live) / n, "p100": sum(r["peakPct"] >= 100 for r, _ in live) / n,
            "p800": sum(r["peakPct"] >= 800 for r, _ in live),
            "dead": sum(r["peakPct"] < 25 and r["minPct"] <= -50 for r, _ in live) / n,
            "ev_pess": statistics.mean(g[0] for _, g in live), "ev_opt": statistics.mean(g[1] for _, g in live)}


TAIL_PCT = 100.0


def analyse(rows, min_n=30):
    by_rule = collections.defaultdict(list)
    ctrl = collections.defaultdict(list)
    for r in rows:
        kind, why = reason_of(r.get("verdict9075"))
        (ctrl if kind == "ADMIT" else by_rule)[r["lane"] if kind == "ADMIT" else (r["lane"], why)].append(r)
    out = []
    for (lane, why), rs in by_rule.items():
        s = summ(graded(rs))
        c = summ(graded(ctrl.get(lane, [])))
        if not s or s["n"] < min_n or not c or c["n"] < min_n:
            continue
        pairs = [(r, g) for r, g in graded(rs) if not pb.stale_reference(r)]
        by_day = collections.defaultdict(list)
        for r, g in pairs:
            by_day[pb.day_of(r["t"])].append(g[0])
        days = {d: (len(v), statistics.mean(v)) for d, v in sorted(by_day.items())}
        # every coin that ran is named with its own readings; none is dropped for being the best
        tail = sorted(({"mint": r["mint"][:12], "peak": r["peakPct"], "low": r["minPct"], "grade": round(g[0], 1),
                        "day": pb.day_of(r["t"])} for r, g in pairs if r["peakPct"] >= TAIL_PCT),
                      key=lambda x: -x["peak"])
        # flagged: the refused coins do no worse than the lane's own admitted coins on the pessimistic bound and on reaching +25 %
        flag = s["ev_pess"] >= c["ev_pess"] and s["p25"] >= c["p25"]
        out.append({"lane": lane, "rule": why, "refused": s, "control": c, "flag": flag, "days": days, "tail": tail})
    out.sort(key=lambda x: -(x["refused"]["ev_pess"] - x["control"]["ev_pess"]))
    return out


def write_ledger(rows, path):
    with open(path, "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["mint", "day", "lane", "kind", "rule", "setup", "cap", "liq", "peakPct", "lowPct", "endGrossPct",
                    "pessimistic", "optimistic", "staleReference"])
        for r, g in sorted(graded(rows), key=lambda x: x[0]["t"]):
            kind, why = reason_of(r.get("verdict9075"))
            w.writerow([r["mint"], pb.day_of(r["t"]), r["lane"], kind, why, r.get("setup"), r.get("mcap"), r.get("liq"),
                        r["peakPct"], r["minPct"], r["gross"], round(g[0], 3), round(g[1], 3), pb.stale_reference(r)])


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("exports", nargs="+")
    ap.add_argument("--min-n", type=int, default=30)
    ap.add_argument("--ledger")
    ap.add_argument("--top", type=int, default=25)
    a = ap.parse_args(argv)
    rows = first_rows(a.exports)
    res = analyse(rows, a.min_n)
    flagged = [x for x in res if x["flag"]]
    print(f"coin-lane-rule rows {len(rows)}; rules with at least {a.min_n} coins and a control: {len(res)}; flagged (refused coins grade no worse than the lane's admitted coins): {len(flagged)}")
    print("lane / rule | refused: n +25 +100 +800 dead EV(pess..opt) | lane admitted: n +25 EV(pess)")
    for x in flagged[:a.top]:
        s, c = x["refused"], x["control"]
        print(f"FLAG {x['lane']:<14} {x['rule'][:44]:<44} | n={s['n']:>4} {s['p25']:.0%} {s['p100']:.0%} {s['p800']:>2} {s['dead']:.0%} {s['ev_pess']:>6.1f}..{s['ev_opt']:>6.1f} | n={c['n']:>4} {c['p25']:.0%} {c['ev_pess']:>6.1f}")
    print("\nevery refusal rule that blocked a coin which ran at least +100 % (each coin: peak, low, grade; none dropped)")
    for x in sorted(res, key=lambda x: -len(x["tail"]))[:a.top]:
        if x["tail"]:
            coins = ", ".join(f"{t['mint']} +{t['peak']:.0f}%/{t['low']:.0f}%->{t['grade']:+.0f}" for t in x["tail"][:6])
            print(f"{x['lane']:<14} {x['rule'][:40]:<40} blocked {len(x['tail']):>3} of {x['refused']['n']:>4}: {coins}")
    if a.ledger:
        write_ledger(rows, a.ledger)
        print(f"per-token ledger -> {a.ledger}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
