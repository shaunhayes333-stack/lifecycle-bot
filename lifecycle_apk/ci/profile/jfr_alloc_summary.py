#!/usr/bin/env python3
"""Branch-only: where a JFR recording's sampled allocation went (jdk.ObjectAllocationSample weights)."""
import json, sys, collections
data = json.load(open(sys.argv[1]))
events = data.get("recording", {}).get("events", [])
top = collections.Counter(); cls = collections.Counter(); owner = collections.Counter(); site = collections.Counter()
LANES = ("QualityTraderAI", "BlueChipTraderAI", "ShitCoinTraderAI", "MoonshotTraderAI", "ProjectSniperAI", "DipHunterAI",
         "ManipulatedTraderAI", "TreasuryBrain", "CashGenerationAI", "CyclicTradeEngine", "ShitCoinExpress", "SpecialistInputParity8527",
         "SpecialistMarketInputs8522", "LaneAgeLiquidityTruth8140", "LanePlaybook7907", "NativeLaneAge8521", "PipelineHealthCollector")
total = 0
for e in events:
    v = e.get("values", {})
    w = v.get("weight", 0) or 0
    total += w
    cls[(v.get("objectClass") or {}).get("name", "?")] += w
    frames = ((v.get("stackTrace") or {}).get("frames")) or []
    names = []
    for f in frames:
        m = f.get("method") or {}
        t = (m.get("type") or {}).get("name", "?")
        names.append((t, m.get("name", "?"), f.get("lineNumber", 0)))
    app = [n for n in names if n[0].startswith("com.lifecyclebot")]
    if app:
        a = app[0]; top[f"{a[0].split('.')[-1]}.{a[1]}"] += w; site[f"{a[0].split('.')[-1]}.{a[1]}:{a[2]}"] += w
    seen = set()
    for n in app:
        short = n[0].split('.')[-1].split('$')[0]
        for L in LANES:
            if short == L and L not in seen: owner[L] += w; seen.add(L)
def show(title, c, n=40):
    print(f"== {title} (total sampled {total/1e6:.0f} MB)")
    for k, w in c.most_common(n): print(f"  {w/1e6:9.1f} MB {100.0*w/max(total,1):5.1f}%  {k}")
show("first app frame", top); show("first app line", site, 60); show("object class", cls, 25); show("owner anywhere on the stack", owner, 25)
