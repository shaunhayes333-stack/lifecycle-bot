"""Audit one AATE pipeline runner section without turning chart highs into fills."""
import argparse
import hashlib
import json
import math
import re
from collections import Counter
from pathlib import Path

START = "===== RUNNERS, COIN BY COIN"
ROW = re.compile(r"^\s+(?P<mint>\S+) (?P<symbol>.+?) \+(?P<peak>[\d.]+)%"
                 r" lane=(?P<lane>\S+) stage=(?P<stage>\S+) gate=(?P<gate>\S+)")

def field(line, key):
    m = re.search(r"(?:^|\s)" + re.escape(key) + r"=(\S+)", line)
    return m.group(1) if m else None

def number(raw):
    try:
        x = float(raw)
        return x if math.isfinite(x) else None
    except (TypeError, ValueError):
        return None

def scan(text, multiple=50.0):
    if not math.isfinite(multiple) or multiple <= 1.0:
        raise ValueError("Multiple must be finite and greater than 1")
    lines = text.splitlines()
    starts = [i for i, x in enumerate(lines) if x.startswith(START)]
    if len(starts) != 1:
        raise ValueError("Require one runner-by-coin section")
    start = starts[0]
    end = next((i for i in range(start+1, len(lines)) if lines[i].startswith("=====")), None)
    if end is None:
        raise ValueError("Runner section has no following boundary; export may be truncated")
    result = []
    rows = 0
    mints = set()
    for line in lines[start+1:end]:
        if not line.strip():
            continue
        row = ROW.match(line)
        if not row:
            raise ValueError("Malformed runner row; do not silently skip it")
        r = row.groupdict()
        rows += 1
        mints.add(r["mint"])
        peak = number(r.pop("peak"))
        if peak is None:
            raise ValueError("Malformed chart peak")
        if peak < (multiple-1)*100:
            continue
        r.update(chart_peak_pct=peak, chart_multiple=1+peak/100,
                 admission=field(line, "admission"), fdg=field(line, "fdg"),
                 downstream=field(line, "downstream"), route=field(line, "route"),
                 window_depth_usd=number((field(line, "exitDepth") or "").removeprefix("$")),
                 estimated_net_pct=number((field(line, "expectedNet") or "").strip("%")),
                 same_read_trace=field(line, "comparison9498"),
                 hard_safety_trace=field(line, "hardSafetyPassed"),
                 reported_position=field(line, "positionId"),
                 reported_banked_pct=number((field(line, "banked") or "").strip("%")))
        decision = number(field(line, "firstDecisionMs9479"))
        basis = number(field(line, "labelBasisMs9498"))
        r["label_basis_after_first_decision"] = None if not (decision and basis) else basis > decision
        # This diagnostic export does not supply both original-size executable
        # receipts or a signed full-position join. Never infer an opportunity
        # from hardSafetyPassed, a route name, estimate, or fields across lanes.
        r["executable_at_threshold"] = "NOT_ESTABLISHED_BY_PIPELINE_REPORT"
        result.append(r)
    details = sorted(result, key=lambda r: (-r["chart_peak_pct"], r["mint"]))
    return dict(minimum_multiple=multiple, source_sha256=hashlib.sha256(text.encode()).hexdigest(),
                reported_rows=rows, distinct_mints_in_report=len(mints),
                chart_hits=len(details), distinct_hit_mints=len({r["mint"] for r in details}),
                trace_comparisons=dict(Counter(r["same_read_trace"] or "NOT_RETAINED" for r in details)),
                reported_positions=sum(bool(r["reported_position"]) for r in details),
                confirmed_executable_at_multiple=0,
                scope="reported chart rows only; no signed or executable-price proof from this report",
                cases=details)

def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("report", type=Path)
    ap.add_argument("--multiple", type=float, default=50)
    args = ap.parse_args()
    print(json.dumps(scan(args.report.read_text(), args.multiple), indent=2, allow_nan=False))

if __name__ == "__main__":
    main()
