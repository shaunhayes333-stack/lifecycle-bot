# 9312: remove repeated allocations in journal and shadow predicates

## Evidence and scope

Baseline: `57a95189e5be843e3532d2ae3469486a2c0ef654` (5.0.9311).
This continues runtime audit **R01/R04/R05/R06**. Those items remain open for runtime and phone acceptance.

The exact-9311 seeded PAPER emulator report before restart records 618 seconds of uptime, 304,098 ms of blocking GC, 304 validated-journal builds, and 8,317 rows in its latest validated snapshot. Its monitor log identifies `TradeHistoryStore.validRowsNewestFirst7346` waits, including 975 ms with ten waiters. These waits include scheduling/GC effects and do not measure uninterrupted work by that owner.

The same report meters `SHADOW_EVIDENCE_8372` at 5,507 KB/run. That scope includes four owners; its entire cost is not assigned to one predicate. ExploreShadow reports 2,747 tickets and up to 600 tickets per slice. Its active-leg step calls the ownership predicate repaired below.

These observations identified useful owners to inspect. The allocation defects and replacements were then reproduced independently, without transactions or changed evidence.

## Existing owners changed

1. **`CloseOutcomeLabelSanitizer.canonicalize`** constructed `setOf("SELL", "PARTIAL_SELL")` for every row, including silent validated-history reads. It now captures the same `uppercase()` result and compares those same two strings directly. Return/basis calculations, row reuse, trigger labels and emitted diagnostics are unchanged. The original membership expression is traceable to `4352d0cc5da2a0c9be5d1eb98edd45974724856a`.

2. **`ShadowPersist8355.CortexShadowOutcome8372.owns8372`** constructed `setOf("RUNNER", "SCALP")` for every leg check, including a blank outcome exit. It now compares those same case-sensitive values directly, retaining the original NOW-entry and matching-leg requirements. The expression is traceable to `d861c2b817c3302b32b6f381d4669e9ef26d733e`.

3. **`StrategyTruthLedger.isRecoveryInventory.marked`** uppercased every supplied field, including long position IDs that could not contain a recovery marker. Every existing marker contains ASCII `_`. A field without that necessary delimiter now returns false before allocating an uppercase copy. Fields containing `_` still follow the original Unicode uppercase and all seven marker comparisons across the same five fields. This does not introduce an ASCII case-fold matcher or alter recovery exclusions.

## Validation

The JVM harness compiles the full baseline sanitizer and shadow-persistence classes, the actual `Trade` data class and `RealizedReturn8163`, plus candidate copies with only these predicate edits. The complete recovery owner function is extracted verbatim before adding its necessary-delimiter check. Diagnostic sinks are recorders; the external learning epoch is fixed at zero and is not reached by the tested ownership/receipt operations.

Parity checks passed:

- 30,000 silent journal rows, including complete output and original-row identity; 1,000 emitted-label/log comparisons.
- 1,331 shadow ownership combinations and 5,000 close/unavailable/acknowledgement cases.
- 30,000 recovery row comparisons, 105 marker/field positives, 60 Unicode special-field cases and two split-field negatives.
- All 1,112,063 Unicode scalar values other than ASCII `_` were checked: their unchanged JVM uppercase operation did not introduce that delimiter. Long-s and ligature recovery markers remain recognized.

Final controlled JVM thread-allocation receipt:

| Operation | Workload | Original bytes | Repaired bytes |
| --- | --- | ---: | ---: |
| Silent canonicalization | 8,192 rows/pass; 200 passes | 1,867,808/pass | 98,336/pass |
| Shadow ownership | Modeled 600 × six legs/slice; 400 slices | 777,600/slice | 0/slice |
| Recovery matching | 8,192 CI-style seeded position IDs/pass; 200 passes | 524,320/pass | 32/pass |
| Recovery matching | 8,192 synthetic full-position IDs/pass; 200 passes | 852,000/pass | 32/pass |

The final shadow benchmark uses a primitive-index callback to remove unrelated index boxing. Earlier generic-callback receipts are retained; HotSpot optimization produced 200-byte predicate deltas there, versus 216 bytes/call in the final run. The table describes the exact final controlled run, not a universal allocation size, an ART benchmark or a measured share of the emulator's GC.

Local reproduction and source manifests: `validation/hotpredicates9312/` in the investigation workspace, particularly `prepare.py`, `prepare_recovery.py`, `run.sh`, `Probe.kt`, `RecoveryProbe.kt`, `final-results.txt`, and `applied-source-manifest.json`. The two constant-set replacements and the recovery guard were independently reviewed.

No cache, persistence schema, retention budget, trade threshold or scheduling policy changes here. The seeded emulator still demonstrates a performance problem. Android integration and comparable allocation/latency measurements, then matching phone evidence, are required before claiming GC or trade-timing improvement.
