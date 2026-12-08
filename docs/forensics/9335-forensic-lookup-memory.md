# 9335 forensic memo lookup allocation repair — N106

## Confirmed owner and scope

The accepted 9332 report at `acceptance-9332/runtime/artifact/device_checks_8418/report_before_restart.txt` records 4,131 retained judged rows and **1,225,918 memo reuses** at line 2329. The restarted process's heap map, captured at 07:08:24 UTC / 17:08:24 Brisbane with uptime 126 seconds and `gcFirst=false`, contains 26,070 `StrategyTruthLedger.ForensicKey9067` instances, approximately 3.4 MiB of shallow class bytes. Its dropped/no-holder group represents approximately 3.5 MiB in 156 samples. These are distinct report and restarted-process observations; their populations must not be treated as one measurement window.

The heap reporter selects one preferred holder path per sample. Its no-holder category can include runtime-held objects as well as unreachable objects, so that estimate does not establish exclusive retained size, a byte-per-second allocation rate or a guaranteed phone saving. The source provides the causal allocation evidence: the complete `forensicVerdictOnce7344` owner constructs a new twenty-field key before every lookup, including a successful memo hit that immediately discards the new key.

The frozen base is accepted 9332 at `d3a55cd1964827ec7288e6f6309be8eaf0b17bc5`, tree `a6bca50e60dc0a74744e58d55f924d4d4812469f`. Concurrent main published 9333 at `ca46663b474eccc9505c7a740ca431880f685e10`; this owner is byte-identical at those two commits, SHA-256 `03578dd270aec570d4db2d1ab23b906b7da07c1ae696be561fef16914ec2ed45`. This repair is canonical **N106** in release 9335. Early planning called it draft N102; private path and test suffixes remain 9333 to preserve proof continuity. See [the explicit ID map](9335-memory-review-id-map.json).

## Existing-owner change

The original access-order `LinkedHashMap`, its 8,192-entry bound, all stored memo values and the original publication statement remain in place. One private key serves as the normal lookup probe under the existing map monitor. A miss makes a separate key before leaving the monitor; that stored key is never mutated. A hit returns the same retained memo and increments the same hit counter without constructing another normal key.

All twenty key inputs retain their original types, field-read order and observation boundary. The row fields are captured into scalar locals **before** waiting for the monitor, matching the original constructor timing. In particular, an in-place `pnlPct` repair while the reader waits cannot retroactively change that lookup's captured key.

| Key inputs | Preserved fields |
| --- | --- |
| Eight strings | mode, position ID, signature, side, reason, proof state, economic event ID, mint |
| Two clocks | close timestamp, entry timestamp |
| Nine doubles | SOL size, P&L, net P&L, percentage, fee, entry basis, sold basis, gross proceeds, sold quantity |
| Exact raw quantity | canonical consumed `BigInteger` |

The original data class still supplies equality and hashing. Canonical equality among different NaN payloads and the distinction between positive and negative zero therefore remain intact. Entry time remains part of the fallback terminal/generation identity. Caching by `Trade` object identity would violate supported row repair and is not used.

Normal rejection checks, terminal/generation/mint-window formatting and telemetry providers run outside the lookup monitor, as before. Concurrent misses can still build independently and eventually publish one equal key; this repair does not add a lock around provider work or deduplicate those builds. A nested lookup caused by a reentrant quantity `hashCode` or `equals` uses a separate temporary key, protecting the outer lookup's fields. The shared probe is reset in `finally`, releasing all row string and quantity references even after a throwing hash operation. No thread-local archive or second verdict store is added.

The repaired owner SHA-256 is `cf93658b7cb024ffc910ea5956501f13f25367caacf21d857ba64aea985df2dd`. No journal row, forensic exclusion, learned history, cache capacity, candidate population, trading threshold or funded execution behavior changes.

## Actual-owner validation

The frozen receipt is `integration9333/forensic_lookup/receipt.json`, SHA-256 `6b1a55b02d446f15b21e73f73745cd2c5c82b4b203cde2f16d21bd01f3bbbfaf`.

Both variants compile the **complete** `StrategyTruthLedger`, unchanged `StrategyCleanReads9306` and `StrategyEligibility9309`, and the exact complete `Trade` DTO extracted from `Models.kt`. Journal, quarantine, attribution and telemetry dependencies are explicit supplied boundaries. Production and test modules compile against Android 34 APIs and execute on OpenJDK 17.0.21.1+2 with Kotlin 1.9.24 and the real desktop JSON implementation. This is a host actual-owner fixture, not the Android application suite or recovered phone corpus.

All **28** repaired methods pass: eleven new repository methods, all fourteen unchanged `Aate9306StrategyCleanTest` methods and three private concurrency/provider controls. The eleven new methods cover repeated-hit identity and accounting; each of the twenty key inputs; in-place percentage mutation and reversal; NaN and signed zero; entry-clock fallback; stored-key ownership and reference cleanup; access-order eviction at 8,192; eight threads making 8,000 hits; premonitor row capture; reentrant hashing; and exceptional hash cleanup. The private controls verify provider reentry, a blocked provider alongside an unrelated cached hit, and the original independent-build behavior of overlapping misses.

Frozen 9332 passes 26 of those 28 methods. Its two expected failures require the newly introduced reusable probe and its reference cleanup; its behavior controls continue to pass. The new repository file is `Aate9333ForensicLookupAllocationTest.kt`, SHA-256 `bbf9941ba2a8916624612256e5fedc73d8b4319c370aa7face1c503ef143de5e`.

A separate complete-owner comparison covers **512** memo/row mutation cases plus **eight** complete clean passes through changing quarantine membership. All memo fields, clean results, audits and recorded side effects match. The original trace files have identical SHA-256 `f608f5bb40bf46343385b915a29d0be8f6528cdbb37b16610705b04ed554e178`.

## Measured allocation and retained owner

Thread allocated-byte counters surround identical complete owner work. Reflective memo invocation is present in both measured variants; JIT escape behavior affects the remaining overhead, so the result is not described as literal zero-byte lookup execution.

| Actual operation | Work count | Frozen allocated bytes | Repaired allocated bytes | Reduction |
| --- | ---: | ---: | ---: | ---: |
| Warm forensic memo hits | 200,000 | 32,000,224 | 456,104 | 98.57% |
| Forensic memo misses | 12,000 | 15,425,896 | 15,425,896 | 0% |
| Complete `clean` calls, fresh journal revision each time, 4,096 supplied rows and 2,000 result limit | 32 | 26,459,760 | 18,050,552 | 31.78% |

Both hit workloads retain 4,096 keys and increment the hit counter exactly 200,000 times. Both miss workloads have zero hits and finish at the unchanged 8,192-entry cap. Each measured complete-clean call returns 2,000 rows with identical audits and no exclusions or deduplications in this allocation fixture. Quarantine transitions are exercised separately in the parity trace.

The actual 4,096-entry memo book's reachable graph is **3,178,864 bytes / 61,454 objects in both variants**, including 557,056 bytes for 4,096 key objects. The improvement removes repeated disposable queries; it does not shrink the retained verdict history. Each key is 136 shallow host bytes. The new idle probe's reachable graph is 232 bytes / five objects, which includes the shared empty string, `BigInteger.ZERO` and their arrays; 232 bytes is not an exclusive added-retention claim.

Graph measurement uses `Instrumentation.getObjectSize` with identity traversal, excluding shared enums, Class, ClassLoader and static roots, without forced GC. The graph is a populated host fixture, not an ART dominator result. Raw host timings remain in the receipt; the complete-clean repair run took about 151.6 ms compared with 134.4 ms for the frozen run. Allocation reduction alone is therefore not presented as a measured latency improvement.

An independent reviewer rebuilt both complete owners, reran all 28 methods and the 512-case/eight-clean-pass trace, and reproduced the exact retained-book graph with no ownership or parity issue. Its separate run measured 32,000,224 → 224 allocated bytes for 200,000 hits, 15,425,776 bytes for 12,000 misses in both variants, and 26,262,960 → 17,755,856 bytes for 32 complete cleans. The independently observed complete-clean times were about 114.5 → 155.0 ms. These separate host observations corroborate the allocation change while preserving the timing limitation. Evidence: `integration9333/memory_evidence/independent_forensic_review/independent_review.json`, SHA-256 `a975c94e76218ccb47b6937a20c53a327375d8429328d0df8c731fc2fcaa6551`.

## Negative ownership controls

Private mutations compile the complete owner while preserving the original test jar. `integration9333/forensic_lookup/negative-controls.json`, SHA-256 `320d703bb9f104513c7978321941346caf0a84f829a823aea685bce41880af35`, records the exact source mutation, commands, product hashes and failure IDs.

| Deliberate private defect | Observed detection |
| --- | --- |
| Always reuse the shared probe during reentrant hashing | The targeted `reentrantQuantityHashCannotOverwriteTheOuterLookup` method fails; the other thirteen focused/control methods pass. |
| Insert the shared mutable probe into the retained book instead of copying it on a miss | All fourteen focused/control methods fail, including repeated-hit identity, twenty-field identity, mutation invalidation and concurrent ownership. |

These private controls change no repository source or assertions. They demonstrate that the tests detect the ownership defects this reuse optimization must avoid.

## Remaining acceptance

Exact successor Android full/required tests, release/runtime/restart and accepted-byte checks remain integration requirements. Phone retained heap, allocation and GC deltas, every-action five-second timing, candidate coverage and economic performance keep their existing open audit requirements. This repair proves lower allocation through the existing forensic owner with preserved decisions and retained history; it does not close those operational or trading gates.

## Final main integration

The final source baseline is concurrent main 5.0.9334 `69100f5078cae88ccb6b6c49d334c74dbb888ffc`, tree `ad7d1fcab6b6b9944d393dd39996fa7742868be2`. Its shared Jupiter build budget and earlier 9333 changes are preserved. This memory owner remains byte-identical across accepted9332 and both concurrent main updates. Delivery is5.0.9335/code9835; frozen private IDs and suffix9333 remain unchanged.
