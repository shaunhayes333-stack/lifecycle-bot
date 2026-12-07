# 9323 latest-BUY promotion allocation repair

Parent source: `34f9a630dce637aafaecc138e29413ca017b714b` (9321).

## Confirmed work and observed stall

The existing promotion copied every retained latest-BUY entry for each recorded BUY. The exact 9321 runtime reports a bootstrap phase stalled for 21,620 ms and samples `LatestBuySnapshot9306.promote` through `TradeHistoryStore.recordTrade` and the canonical PAPER startup recovery. The clock covers the stalled bootstrap phase; it does not attribute all 21,620 ms exclusively to map copying.

The replacement retains the existing atomic frame, generation and revision ownership. It records at most 64 immutable promotion changes over a detached base. Lookup walks that bounded change chain. Iteration materializes one ordered immutable map, and compaction prevents an unbounded chain. Immediate visibility, replacement order, nullable map values, reset protection and historical input selection remain unchanged.

Independent review found that the initial overlay proposal retained an ordinary computed map by reference. The final source copies that first base once, retaining the old promotion detachment guarantee. Subsequent sharing is between owned snapshots.

## Actual-owner verification

Frozen 9321 and repaired owners both pass 24 methods: all 15 unchanged historical latest-BUY tests and nine new public-behavior controls. The controls cover 4,096 distinct immediate buys, replacements and nullable/missing keys, old frames before/after compaction, externally owned source maps, concurrent CAS promotions, build-versus-promotion races, stale/reset generations and concurrent first iteration. Full `LatestBuySnapshot9306`, `PaperLearningSanity` and the exact `Trade` declaration are compiled; Android/configuration/equity/logging boundaries remain declared host ports.

| Same-input promotion workload | Frozen bytes | Repaired bytes | Reduction |
|---|---:|---:|---:|
| distinct4096 | 403,423,984 | 9,469,488 | 97.65% |
| mixed8192_128mints | 51,188,736 | 2,815,896 | 94.50% |
| distinct4096_iterate64 | 403,426,016 | 10,553,896 | 97.38% |

Measurements include final map materialization. The third workload also iterates the entire current map every 64 promotions. Final and intermediate ordered output checksums match frozen9321. These are host-JVM allocations with synthetic but identical inputs; they do not establish ART allocation, bootstrap wall-time recovery or phone-wide GC improvement. Raw elapsed timings and exact evidence paths are retained in [9323-latest-buy-promotion.json](9323-latest-buy-promotion.json).

Exact-source Android tests, ART runtime/startup, release gates and same-work phone performance remain required. No journal facts, trading decisions, safety gates or learner policies were changed.
