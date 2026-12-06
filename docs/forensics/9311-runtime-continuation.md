# 9311 runtime continuation: exact stage windows and launch buyer summaries

## Scope and retained acceptance

Baseline: `ac936754eec89060e7960e0cbff263e8549ccaf2`, 5.0.9310.
Related rolling audit items: **R01, R04, R05, R06, R12, M01 and M08**.
This is a source/allocation repair. These runtime and owner-acceptance items remain open until the corresponding
accepted build is exercised on the owner's phone. It does not establish restored trading volume, a five-second
decision/fill, or positive after-cost trading returns.

The retained 5.0.9307 automatic diagnostic capture `aate_auto_diagnostics_1796578012020.jsonl.gz` names native-core,
toolkit-sheet and curve-frame work among allocation producers. Its metered scope reports about 2,484 KB/native-core
pass, 1,514 KB/toolkit refresh and 4 KB/curve frame. These are inclusive stages/jobs, not allocations attributed solely
to the two readers below; their intervals and populations must not be added to other captures.
No new phone trace identifying either reader's exact share was available. Source inspection nevertheless establishes
avoidable allocation on those paths, and controlled equal-input tests measure the repair directly.

## Defects and source origin

### Stage history copied and boxed beyond the window it consumes

`TokenMetricStageRouter.snapshotRead8950` filtered every valid retained candle into a new list and boxed every price,
then used only the last 24 valid candles for current/peak/low/drawdown/run-up calculations. The lifetime-valid count
and recent-real-print count are separate inputs and still require examining the full history. Replacing the entire
history with a tail without retaining those counts would be a semantic error.

The full price-map allocation is traceable to `583963d77`; the synchronized full-history price filter and corroborated
wick calculation are traceable to `d5bdab247`. These are verified source-origin references, not an assertion that the
whole phone regression began at either commit.

`StageHistory9311.read` now scans the same source under the same history monitor, counts **all** positive finite and
recent real rows, and retains only the last 24 valid candle references in their original insertion order. The existing
current-tick precedence, 24-close window, corroborated-wick calculation, staging arithmetic and downstream thresholds
remain unchanged. Counts used by fresh-launch/chart eligibility explicitly read the complete counts. Out-of-order
timestamps, sparse valid prices, old/future observations and synthetic bars keep their previous meanings. The reader
does not cache, alter, prune or persist any candles.

### Launch buyer reads sorted the entire wallet book for three values

`LaunchTape7921.features` sorted all retained buyer amounts while holding the launch record's monitor in order to read
the largest amount and sum the top three. `onTrade` calls promotion evaluation, which reads these features; native/setup
readers also use them. The map admits up to 400 distinct wallets. The sort is traceable to its original `2a4e380fe`
implementation.

`LaunchBuyerTotals9311.read` selects those same three values with constant auxiliary storage. It preserves the old
`Double` sorting order, duplicates, signed zero and nonfinite behavior, and adds the values in the original descending
order. The denominator remains `crowdBuySol`, including its original behavior when the wallet map has reached capacity.
Wallet accounting, creator exclusion, promotion conditions, safety limits, learning and price history are unchanged.

## Verification

`Aate9311RuntimeAllocationTest`: **10 tests, 0 failures** against the actual production helpers and the exact production
`Candle` class extracted from `Models.kt` for the local JVM harness. This includes 1,000 randomized stage-history
populations, the full count beyond the 24-row tail, latest-evidence reads, invalid/synthetic/out-of-order cases,
exact row-reference/order preservation, and 2,000 randomized wallet-order comparisons to the original sort. Explicit
cases retain duplicate maxima, floating-point addition order, signed zero and nonfinite outcomes. Production-wiring
assertions check that the real owners use the bounded readers and complete counts. These are synthetic behavioral
tests, not historical trading receipts.

A second local JVM harness extracted the actual pre-change and post-change stage price/calculation blocks. All
**2,000** randomized complete projections agreed exactly: valid/recent counts, current price, peak, low, position within
peak, drawdown and run-up. The production setup predicates were not replaced by the harness.

The same harness used the JVM thread-allocation counter after warm-up, with 20,000 equal-input reads per case:

| Reader/workload | Before, bytes/read | After, bytes/read | Reduction |
| --- | ---: | ---: | ---: |
| Stage projection, 24 retained candles | 1,942.19 | 1,776.00 | 8.6% |
| Stage projection, 300 retained candles | 13,792.00 | 1,776.00 | 87.1% |
| Stage projection, 2,000 retained candles | 90,416.00 | 1,776.00 | 98.0% |
| Launch top-three, 400 wallet amounts | 2,697.80 | 33.42 | 98.8% |

These numbers concern the specified synthetic JVM sub-operations. They are **not** an Android ART benchmark, whole-app
allocation reduction, GC reduction or latency acceptance. The stage scan remains O(history size), with O(24) retained
references; the launch selection is O(wallet count) rather than a full sort. No provider calls or new decision locks
were added. Android compilation/full regression and signing/upgrade acceptance belong to the release receipt.

## Remaining runtime work

The 9310 checkpoint lock separation, fixed-menu/sector lookups and eligibility-cache corrections remain present.
Repeated full common feature construction across different lane evaluations is still a source-review target, but this
change deliberately adds no freshness cache: a future reuse design must keep provider revisions, exact candidate/time,
mode and lane-specific mutable state separate. Labeler/shadow evidence allocation, heavy frame parsing, work queue
pressure, phone main-thread frames and the full discovery-to-fill path require their own measured repair/acceptance.
No prior audit item is closed by this narrower result.
