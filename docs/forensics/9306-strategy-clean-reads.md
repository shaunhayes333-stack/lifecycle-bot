# 9306: Share exact strategy-history reads and reuse row identity

## Evidence and scope

The accepted 9304 runtime gate did not establish acceptable performance. Its
seeded PAPER process, before restart, reported 70% blocking GC time since
process start and 77% over the latest 21 seconds. The recorded allocation rates
were 4,451 and 4,552 MB/min respectively. The allocation sampling window charged
741 MB to `TOOLKIT_SHEET_REFRESH` (2,144 KB per run) and 1,134 MB to
`TAIL_LANES_AND_GATES` (4,484 KB per pass). These job/stage figures have their
own measurement scope; they must not be added as independent process totals.

The same process's running-stack sample put `StrategyTruthLedger.terminalKey`
at 2.9% and `StrategyTruthLedger.clean` at 1.3% of sampled running stacks. Those
are CPU-stack shares, not percentages of allocation. Its ledger diagnostic
reported 4,123 memoized forensic rows and 2,661,701 forensic-verdict reuses.
The separately captured heap came from the restarted process at about 91
seconds uptime; it cannot explain the earlier process's retained heap.

An active caller chain is:

`ToolkitSignalSheet.refreshAsync` → `SpecialistBrainBridge7542.evaluate` →
native scorers such as `QualityTraderAI.evaluate` → `LosingPatternMemory.stats`
→ `TradeHistoryStore.getRecentValidClosedTrades(2000, false)` →
`StrategyTruthLedger.clean`.

The ledger also serves other learning and reporting callers. RegimeDetector
and the PAPER leaderboard already have their own coordination and were not
changed here. The evidence identifies repeated canonical-history work; it does
not assign the entire Toolkit allocation total to this one method.

## Reproduced defects

The old clean-cache monitor covered lookup and publication separately. Sorting,
partial aggregation, forensic checks and deduplication happened between them.
Sixteen readers could all miss the same revision/corpus/limit and rebuild the
same answer sixteen times. A controlled JVM run using the complete unchanged
production ledger produced 16 distinct, equal 2,000-close results and allocated
38,097,496 bytes across those worker threads. Calling the unchanged
`LosingPatternMemory.stats` consumer concurrently produced 16 journal reads and
16 clean builds with identical bucket statistics.

Even a forensic-row cache hit reconstructed three composite strings: terminal
identity, position generation and mint/mode close-window identity. Those
strings depend on the stored row's identity fields. They do not need to be
rebuilt for each journal revision or each requesting history limit.

The old clean-cache fingerprint also used only the endpoints, size, revision
and limit. Two equally sized corpora with the same endpoints but different
interior rows could alias. Sharing in-progress work must not preserve that
ambiguity as an authority for a different corpus.

## Change

`StrategyCleanCorpus9306` uses the previous revision/limit/endpoint information
as a hash bucket and verifies the complete ordered row-reference sequence.
A miss captures a private list of those references. The computation reads
that same captured list, so later mutation of a caller's list cannot change
which corpus was calculated. Trade objects, history limits, row order and
economic values are not rewritten. The journal's existing revision remains
the authority for a repair to a stored row.

`StrategyCleanReads9306` shares a build for that exact key. A reader that becomes
the builder rechecks the completed cache before doing any work. The active
table is bounded to 32 entries and the completed cache retains its existing
16-entry bound. No coordination/cache monitor is held while sorting or calling
economic, quarantine or attribution providers. Failed work leaves no completed
result and removes its active ownership in `finally`.

Joining uses the existing learning-reader allowance of 500 ms, also used by
`PaperBoardReads9067`. On timeout or active-table capacity, the reader computes
the original calculation itself. Nested reads bypass joining, preventing a
same-thread self-wait or two nested readers waiting on each other's provider
locks. A waiter interruption preserves the interrupt and does not cancel or
remove the builder. The fallback is an explicit tradeoff: this bounds added
waiting and avoids indefinite lock cycles, but an unusually slow build can
still cause duplicate work. It returns no fabricated, empty or stale answer.

The existing 8,192-entry forensic memo now retains its original forensic
rejection together with the three immutable identity strings. Its key includes
`entryTsMs`, which the legacy identity rules use when `positionId` is absent.
Changed economics still invalidate the existing forensic key. The memo's
scope is not expanded to dynamic quarantine results: quantity, historical
quarantine and economic-purity checks remain in each actual clean pass.
Completed clean-cache hits retain their pre-existing quarantine freshness
semantics; this is not a new immediate-quarantine invalidation mechanism.

All original dedupe rules remain, including full mint and mode, signature or
fallback identity, same-position exclusion and the five-minute same-mint close
window. Nonterminal partial proceeds remain available to the unchanged
position fold. A profitable partial followed by a losing runner is still
graded on the resulting position economics. Large valid winners, genuine
losses and missing-proof exclusions retain the same criteria.

## Validation and limits

Fourteen focused tests compile and execute the actual ledger/helper. They cover
simultaneous first readers, failures, same-thread and cross-key nesting,
provider-lock independence, capacity and timeout fallbacks, interruption,
forced hash collisions, revisions and limits, changed interior rows and caller
list mutation. Actual ledger cases retain a valid large winner, a genuine loss,
deduplicated profitable partials, recovered-inventory exclusion, invalid entry
basis and missing LIVE proof. Tests also exercise changed economics, absent
position IDs with differing entry clocks, quarantine after row-memo reuse and
the unchanged 8,192-entry bound.

The composed repaired run uses the complete production ledger and the unchanged
`LosingPatternMemory` consumer. Sixteen concurrent ledger readers share one
2,000-close result. The consumer still performs its original 16 journal reads
under that controlled scheduling, but shares one clean build and produces the
same bucket statistics. This change does not claim to coalesce every upstream
aggregation or journal read.

An equal-work JVM allocation comparison uses 4,096 input rows, the caller's
existing 2,000-close request, four warm-up passes and 32 subsequent journal
revisions. The original class allocates about 53.4 MB and the repaired class
about 32.1 MB for that workload, approximately 40% less. A 32-read cache-hit
comparison remains about 0.53 MB on both versions, including a new input
reference list for every read. These are local JVM thread-allocation
measurements, not Android process rates or a prediction of overall GC savings.

Retained memory is bounded, but not free: up to 16 frozen reference lists and
up to 8,192 sets of identity strings remain with the existing caches. Exact
corpus equality can scan row references on a cache hit. That cost avoids both
the previous non-exact endpoint reuse and repeated economic projections.

Exact-release Android build/runtime validation and a fresh phone capture are
still required. This repair alone does not establish improved discovery
latency, actual LIVE fills, profitability or acceptable total GC time. No
historical trade was removed and no entry, cost, sizing or safety threshold
was changed.
