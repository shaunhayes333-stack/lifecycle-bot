#!/usr/bin/env python3
"""Offline coverage check for A22 using the AATE 8537 candidate export.

Candidate targets, fillability labels and chart-tape completions do not
identify wallet executions. This command never computes strategy returns.
A matched comparison requires independently joined execution/attempt logs.
"""
import argparse
from collections import Counter, defaultdict
from datetime import datetime, timezone
import gzip
import json


def _eligible_key(row):
    mint = row.get("mint")
    time = row.get("t")
    if isinstance(mint, str) and mint.strip() and type(time) is int and time > 0:
        return mint, time
    return None


def _utc(ms):
    return datetime.fromtimestamp(ms / 1000, timezone.utc).isoformat(timespec="milliseconds")


def inspect_8537(lines):
    coverage = Counter()
    horizon = Counter()
    paths = Counter()
    fields = Counter()
    grouped = defaultdict(list)

    for raw in lines:
        if not raw.strip():
            continue
        row = json.loads(raw)
        if not isinstance(row, dict):
            raise ValueError("expected one JSON object per line")
        coverage["rows"] += 1
        if row.get("lane") != "CASHGEN":
            continue
        coverage["cashgen_rows"] += 1
        key = _eligible_key(row)
        if key is None:
            coverage["incomplete_candidate_identity"] += 1
        else:
            grouped[key].append(row.get("net"))
        horizon[str(row.get("horizonMs", "MISSING"))] += 1
        paths[row.get("tpCompletion9308") or "NO_TAPE_ADDENDUM"] += 1
        for label in ("fill", "witness", "admitted"):
            if row.get(label) is True:
                coverage[f"label_{label}_true"] += 1
            elif row.get(label) is False:
                coverage[f"label_{label}_false"] += 1
            else:
                coverage[f"label_{label}_unknown"] += 1
        for field, value in row.items():
            if value is not None and value != "":
                fields[field] += 1

    times = [time for _, time in grouped]
    return {
        "coverage": dict(sorted(coverage.items())),
        "candidate_mint_time_keys": len(grouped),
        "candidate_mints": len({mint for mint, _ in grouped}),
        "first_candidate_utc": _utc(min(times)) if times else None,
        "last_candidate_utc": _utc(max(times)) if times else None,
        "duplicate_mint_time_keys": sum(len(rows) > 1 for rows in grouped.values()),
        "mint_time_keys_with_different_net_labels": sum(len(set(rows)) > 1 for rows in grouped.values()),
        "target_horizon_ms": dict(sorted(horizon.items())),
        "tape_completion_labels": dict(sorted(paths.items())),
        "observed_fields": dict(sorted(fields.items())),
        "comparison": {
            "status": "NEEDS_INDEPENDENT_EXECUTION_AND_ATTEMPT_JOIN",
            "matched_execution_pairs_established": 0,
            "net_sol_per_hour": None,
            "requires": [
                "full mint, exact pool, book/mode, decision time, candidate/build ID and both frozen policy IDs",
                "as-of quotes for the same pool/size/time/depth; entry and exit route, clocks and fills",
                "complete submitted/refused/pending/expired outcomes and costs, including failed transactions",
                "exact position ID and lot settlement; unresolved inventory marked separately",
            ],
        },
    }


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("edge_8537_jsonl", help="plain JSONL or .gz")
    args = cli.parse_args()
    opener = gzip.open if args.edge_8537_jsonl.endswith(".gz") else open
    with opener(args.edge_8537_jsonl, "rt", encoding="utf-8") as stream:
        print(json.dumps(inspect_8537(stream), indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
