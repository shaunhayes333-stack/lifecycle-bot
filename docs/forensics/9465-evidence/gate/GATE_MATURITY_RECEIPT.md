# Gate target maturity — 9465 implementation receipt

## Verified defect and repaired owner

The old `ForwardReturnLabeler7731.bookEntryTarget8521` booked the legacy slot60 at the actual5/15-minute entry target. `GateOutcome8418.bookTarget9462` immediately replayed a30-minute target recipe and discarded every open/missing result. It had no retry. An early stop could therefore enter the binding gate record while a later winner or later loss never returned.

The two existing owners now retain the full original gate/lane/mint/decision tuple, exact recipe and available frozen runtime/trading/source/venue provenance in a bounded maturity outbox. Registration precedes the producer booked flag under its existing checkpoint monitor. The same atomic preference checkpoint carries both. The existing background label tick drains at most32 due rows; no new worker or execution-thread tape read was added.

All outcomes wait through the unchanged recipe’s maximum source window: decision+32m05s. Known completion and exact gate aggregate commit with a durable full-identity receipt through `LearningPersistence.commitOnce8090`. The row retires only on COMMITTED/ALREADY_COMMITTED. A lost acknowledgment is resolved before another gate checkpoint can overwrite committed stats. Target all-lane dedup uses the original decision clock; a delayed advisory lane cannot manufacture another coin. Old endpoint diagnostics and valid target aggregates remain.

Missing/unfilled/ambiguous/stale/unsupported recipes remain unknown. Missing data retries at the existing60-second cadence within the70-minute observation retention; expiration records an explicit unknown receipt, never a loss. Store refusal/unavailability retains the pending receipt until durability is available. The queue is capped at6000 metadata rows; overflow is disclosed separately and does not depend on a future win/loss.

## Full retained-path comparison

Before and after both execute the actual Gate owner and the same EdgeTruth replay kernel on all12,607 retained PATH8741 records. Counterfactual decision clock is each path’s first retained10sbar close, with close-only marks. The comparison demonstrates maturity delivery; it is not complete print replay or S10 entry/exit+10s fill evidence. It does not establish the weekly trading target.

| Outcome | Before5m booking | Before15m booking | Matured target delivery |
|---|---:|---:|---:|
| Loss | 2,175 | 2,330 | 2,376 |
| 0 to below25% | 177 | 212 | 220 |
| 25–200% | 241 | 294 | 311 |
| Above200% | 31 | 46 | 56 |
| Unknown | 9,983 | 9,725 | 9,644 |

All previously known values are bit-for-bit unchanged:2,624 at5m and2,882 at15m. Mature delivery has2,963 known and9,644 unknown. It adds339 later completions versus5m (201losses,43small nonnegative,70at25–200%,25above200%) and81 versus15m (46losses,8small nonnegative,17at25–200%,10above200%). There are0 early authority publications,0 changed completed returns and0 restart duplicate counts in the retained-path owner replay.

| Brisbane decision day | Paths | Known | Loss | 25–200% | Above200% | Unknown |
|---|---:|---:|---:|---:|---:|---:|
| 2026-12-06 | 5,469 | 1,192 | 945 | 126 | 29 | 4,277 |
| 2026-12-07 | 5,467 | 1,347 | 1,079 | 148 | 20 | 4,120 |
| 2026-12-08 | 1,671 | 424 | 352 | 37 | 7 | 1,247 |

Market split is retained in `comparison_summary.json` and every full mint remains in `comparison.csv`/the before-and-after JSONL files. The176 OTHER paths contain17 known/159 unknown; paired families are separate from unpaired pump SOL. This dataset does not support extrapolation to the whole network. Maximum uncapped recipe net is+2,881.1313%;3 known outcomes exceed1,000%, none reach9,900%.

### Individual retained controls

- `BjjajMJMeYFSLV5zDDPXpdsreqmSvarRcyA2abdmpump`: open at5m, later completes at+1,084.1124%; maximum observed mark gap50s. This proves omitted later completion under this recipe, not a+10s executable fill.
- `8HXLsipeomtrXZp78WKDhZMRJVkZ9VPQ4wu6WC3Gpump`: open at5m, later completes at−51.9556%; maximum gap70s. The losing control is delivered by exactly the same owner.
- Controlled actual-owner paths: an early−23% stop, later+17% trail and later−23% stop share the same maturity boundary; an open/no-tape path remains unknown. Future provider stamps and conflicting equal-time prices cannot become authority.

## Tests and memory

Initial18 tests passed in0.409s; the20-test stage added delayed-advisory denominator and lossless compact identity controls. Final24 tests passed in0.443s. Final additions explicitly cover the initial JSON checkpoint reader, competing flush/atomic commit, unavailable restore/import-style write refusal, and post-read availability timestamps. Persistent aggregate/receipt crash boundaries, lost ACK, stale producer checkpoint, duplicate lanes, full identity, isolated UTF-16 surrogates, capacity, expiry, future source cutoff and singleflight are covered. The actual ForwardReturn producer is source integrated; required Android compilation/runtime validation remains the parent gate.

At6000 representative full-mint metadata rows, the actual owner retains2,336,968 incremental host bytes (about2.23MiB,389.5bytes/row). It retains no price path, feature vector or Obs reference. The installed report’s30.8MB ForwardReturn pending estimate is a stale9460 heap at00:46:11, not a same-time9464 denominator; do not claim a measured Android reduction against it.

Initial JSON checkpoint: 2,168,698characters, 16,492,640allocated bytes, 41.77ms host encoding. Final lossless streaming gzip/modified-UTF form: 323,733characters, 1,917,560allocated bytes, 48.36ms. Allocation falls about88.4%; the observed encode call is slower by6.59ms. These are host fixture measurements, not Android latency evidence. Existing checkpoint cadence is180seconds (pressure may defer); there is no extra checkpoint on the execution thread.

## Current source anchors

- `GateOutcome8418.kt`181–302: bounded exact identity, enrollment, compact checkpoint and full validation/restore.343–441: maturity, source cutoff, receipt, original-coin window and atomic commit.590–629: validated loading and serialized synchronous save.
- `ForwardReturnLabeler7731.kt`1006–1014 and1098: same producer restore/checkpoint;2391–2405: register before booked flag and tally;2430–2438: immutable available provenance;4082: existing background tick drain with post-provider receipt clock.
- `Aate9465GateTargetMaturityTest.kt`: final24 actual-owner controls. `run_tests.py`, `run_replay.py`, `run_heap.py`, `summarize.py` reproduce the host receipts.

## Limits that remain open

Already-booked pre9465 observations have no durable target-delivery receipt. Their historical early completions cannot be safely distinguished from discarded open cases, so no blind backfill/reset/recount is performed. New registrations and unbooked restored observations gain the repaired lifecycle. Existing valid historical aggregates remain, and the old cohort bias is not silently declared repaired retroactively.

The recipe stays stop15%, trail15% from+25%,30min,3%cost with its existing completion/print-gap treatment. This repair does not align every other learner’s objective, alter the+400/+150 training caps, change any live stop or entry threshold, or prove that realised25–200% and uncapped tail targets have been achieved. Full device SQLite fault injection, APK/runtime acceptance and current raw-print S10 evidence remain separate gates.
