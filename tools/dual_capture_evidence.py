"""Score the two owner targets on exact, reconciled automatic replay pairs.

This is a replay gate, not proof of phone performance, fills or wallet equity.
Accumulate exact after-cost SOL separately from per-position return bands.
"""
from decimal import Decimal
from paired_evidence import paired


def finite_positive_basis(v):
    if type(v) not in (int, float):
        return False
    d = Decimal(str(v))
    return d.is_finite() and d > 0


def score(result):
    if result["excluded"] or not result["paired"]:
        raise ValueError("Dual capture needs a complete matched automatic replay")
    net, ordinary, runners = [Decimal(0), Decimal(0)], [[], []], [[], []]
    missed_runner = 0
    for row in result["paired"]:
        returns = [None, None]
        for i, (landed, cash, basis) in enumerate(zip(
            row["reached"]["confirmed"], row["net_after_cost_sol"], row["entry_cost_sol"], strict=True
        )):
            if not landed:
                if cash is not None or basis is not None or row["reached"]["ticket"][i]:
                    raise ValueError("Unresolved attempted entry or unmatched cash")
                continue
            if cash is None or not finite_positive_basis(basis):
                raise ValueError("Require reconciled net and exact all-in entry cost for every landed lot")
            pnl = Decimal(str(cash))
            net[i] += pnl
            returns[i] = pnl * 100 / Decimal(str(basis))
            if 0 < returns[i] <= 200:
                ordinary[i].append(returns[i])
            elif returns[i] > 200:
                runners[i].append(pnl)
        if returns[0] is not None and returns[0] > 200 and (returns[1] is None or returns[1] <= 200):
            missed_runner += 1
    averages = [sum(xs) / len(xs) if xs else None for xs in ordinary]
    blockers = []
    if averages[1] is None or not 25 <= averages[1] <= 200:
        blockers.append("ordinary winner mean outside 25–200% (includes all wins up to 200%)")
    if not runners[1] or len(runners[1]) < len(runners[0]) or missed_runner or sum(runners[1]) < sum(runners[0]):
        blockers.append("no runner captured or baseline runner capture regressed")
    if net[1] <= 0 or net[1] <= net[0]:
        blockers.append("candidate net after costs must be positive and beat baseline")
    return {
        "evidence": "matched replay only; not live fills or equity",
        "ordinary_count": list(map(len, ordinary)),
        "ordinary_average_pct": [str(v) if v is not None else None for v in averages],
        "runner_count": list(map(len, runners)),
        "runner_net_sol": [str(sum(v, Decimal(0))) for v in runners],
        "missed_baseline_runner_count": missed_runner,
        "net_sol": list(map(str, net)),
        "passed": not blockers,
        "blockers": blockers,
    }


if __name__ == "__main__":
    import argparse
    import json

    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("before")
    cli.add_argument("after")
    cli.add_argument("reference")
    cli.add_argument("candidate")
    args = cli.parse_args()
    report = score(paired(args.before, args.after, args.reference, args.candidate))
    print(json.dumps(report, ensure_ascii=False, indent=2))
    raise SystemExit(0 if report["passed"] else 1)
