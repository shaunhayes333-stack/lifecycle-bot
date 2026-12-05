"""Replay a witnessed holder band on dated mint paths from a phone's launch-hour export."""
import argparse
import csv
import gzip
import json
import statistics


def modeled_exit(bars, entry_index):
    entry = bars[entry_index][1]
    if entry <= 0:
        return None
    peak = entry
    for index in range(entry_index + 1, len(bars)):
        sec, op, high, low, close = bars[index][:5]
        if sec - bars[index - 1][0] > 60 or min(op, low, close) <= 0 or max(op, high, close) / min(op, low, close) > 100:
            return None
        if sec - bars[entry_index][0] >= 1800:
            return 100 * (op / entry - 1) - 3, "TIME"
        stop = (entry if peak < 1.25 * entry else peak) * 0.85
        if low <= stop:
            if index + 1 >= len(bars) or bars[index + 1][0] - sec > 60 or bars[index + 1][1] <= 0:
                return None
            return 100 * (bars[index + 1][1] / entry - 1) - 3, "STOP"
        peak = max(high, peak)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("export", help="launch-hour JSONL.gz")
    parser.add_argument("per_mint_csv")
    args = parser.parse_args()
    paths, facts = {}, {}
    with gzip.open(args.export, "rt") as src:
        for line in src:
            row = json.loads(line)
            kind = row.get("kind")
            if kind in ("PATH_8741", "FACTS_8840"):
                book = paths if kind == "PATH_8741" else facts
                book[row["mint"], row["birthMs"]] = row
    results = []
    for (mint, birth), fact in facts.items():
        path = paths.get((mint, birth), {})
        if path.get("barSec") != 10:
            continue
        bars = path.get("bars", [])
        for cut in (30, 60):
            observed = fact.get("cuts", {}).get(str(cut), {})
            top = observed.get("top1UnnamedPct")
            if top is None or observed.get("prints", 0) <= 0:
                continue
            index = next((i for i, bar in enumerate(bars) if cut + 10 <= bar[0] <= cut + 30), None)
            if index is None:
                continue
            exit_result = modeled_exit(bars, index)
            if exit_result:
                results.append((mint, birth + cut * 1000, cut, top, observed["prints"],
                                bars[index][0], bars[index][1], *exit_result))
    with open(args.per_mint_csv, "w", newline="") as out:
        writer = csv.writer(out)
        writer.writerow("mint decision_ms cut_s unnamed_top1_pct prints entry_s entry_sol modeled_net_pct exit".split())
        writer.writerows(results)
    for cut in (30, 60):
        band = sorted((r for r in results if r[2] == cut and 5 <= r[3] < 10), key=lambda r: r[1])
        half = len(band) // 2
        groups = (band, band[:half], band[half:])
        print(cut, len(band), [round(statistics.mean(r[-2] for r in group), 2) if group else None for group in groups])


if __name__ == "__main__":
    main()
