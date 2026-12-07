# Chart snapshot selection and allocation

This continuation targets audit R01, R04, R05 and N59. It changes the existing `MultiTimeframeCharts8521.snapshot8521` owner. A chart snapshot previously copied and sorted the full candidate set twice, boxed every timestamp for deduplication and repeated provenance lookups. The replacement collects the same stamped, valid candidates into one private list, performs one stable ordering by timestamp and quality, and compacts duplicate timestamps in place. The returned capacity window is detached from that temporary storage.

The highest quality candle at each timestamp still wins. Equal quality preserves first encounter order, including the primary input ahead of compatibility input. Candle fields, source, pool, volume presence, timeframe, synthetic rejection, closed-bar timing, freshness and capacity rules are unchanged. No candidate cadence, storage cap or source policy changes.

## Verification

The full actual chart and coverage owners pass seven new selection tests and six retained chart-owner tests. The new tests cover equal-quality identity, all quality ties, missing versus zero volume, timeframe fallback, capacity, nonmutation, future/open/invalid/synthetic bars, stale snapshots, and 400 seeded cases. The harness adapts external Android/provider/TokenState ports. Four existing provider/parser tests are outside this scoped run.

A separate witness compiles the complete frozen original owner beside the changed owner and compares 1,250 complete snapshots, 250 per timeframe. All fields and provenance match. The same workload, same history and same output are used for allocation measurements below; each row measures 1,000 calls after warmup.

| Input rows | Returned rows | Original allocated bytes | Changed allocated bytes |
| --- | ---: | ---: | ---: |
| 0 | 0 | 256,344 | 24,000 |
| 31 | 11 | 6,496,000 | 2,136,000 |
| 301 | 97 | 76,852,520 | 19,064,000 |
| 2,001 | 300 | 526,312,000 | 123,360,000 |

These are host JVM results. The populated 301-row and 2,001-row cases allocate 75.2% and 76.6% less, respectively. They do not establish the percentage change in total phone allocation, GC, decision latency or profitability. Whole-application Android gates and a new phone process with comparable workload remain required.

The [receipt](9325-chart-snapshot-selection.json) includes source hashes, scope and complete measured values. Private uploaded data is excluded from this repository.
