# Pending observation checkpoint allocation — 9325

Base: `8441f741272ddf6cc5c1006606ba5d997088360e` (9324). Related open audit scope: R01, R04, R07 and the retained N18/N20/N33/N65 contracts. This is a source continuation; it does not close whole-phone GC, discovery latency or economic acceptance.

The new bank's latest diagnostic is 9323, process `a9b293ac-eab4-4467-b21a-8bf0c56bcd0a`, capture `1796651980877`, session start `1796651019974`. It reports labeler allocation of 982 MB, 43,723 KB per metered run, heap 509,135,424 of 536,870,912 bytes, and cumulative ART blocking GC of 206,103 ms. The job meter covers its sampled window, whereas ART counters cover the process. Neither assigns all labeler allocations to checkpoint serialization.

## Changes in existing owners

`ForwardReturnLabeler7731` previously materialized a complete `JSONObject` and a `JSONArray` for every path point, then immediately serialized that graph. One shared field-writing method now feeds both the original compatibility tree and an ordinary direct JSON text writer. All fields, scalar values, optional-field omission, four path arrays, ordering, clocks, raw finite numbers and nested feature records remain. The existing path monitor still protects both reads. The compressed row transport, admission count, bounds, snapshot selection, checkpoint monitor, persistence cadence and commit-before-acknowledgement ordering do not change.

Platform JSON implementations differ on invalid nested numbers. The direct writer falls back to the original tree if JSON serialization rejects a value. Android's original nullable `JSONObject.toString()` result is preserved through an explicitly nullable local. A final AOSP test caught and corrected an intermediate Kotlin common-type inference that had otherwise thrown on that null result. The original construction exceptions remain observable on the Maven JSON implementation.

Terminal cleanup previously split every complete row into all 36 fields solely to read mint, lane and decision time. Its existing transport now supplies an early-field identity reader that scans only through field 12 and constructs the same full identity without copying trailing JSON evidence. Malformed short rows remain retained. The current cleanup batch is already a set; there is no new membership policy or tombstone retirement path.

## Evidence

The actual observation/codec/cleanup owners pass 26 methods: eight retained 9313 checkpoint and failed-commit/retry controls, five retained 9318 frozen-target controls, four retained 9324 path controls, and nine new 9325 controls. New controls cover finite extremes and point shapes, null fields, Unicode/escaping, nonfinite compatibility, detached text, real compressed transport and restore, the original monitor, large/malformed rows and same-mint lane/re-entry identity. These are host owner tests with explicit unrelated Android/context/feature adapters, not a whole Android application build.

Unmodified AOSP JSON implementations from API 26, 30 and 34 each compile the relevant owner and pass the retained/new 13 path methods. Each compares 403 complete observation cases with the same digest, including the original null result for nonfinite paths. Frozen 9324 and final source also produce identical API 34 canonical JSON digests and raw finite-output checksums.

Equal-input host allocation using the API 34 implementation and 1,200 serializations per case:

| Points in each of the four paths | Frozen bytes | Repaired bytes | Reduction |
| --- | ---: | ---: | ---: |
| 0 | 24,441,600 | 21,523,200 | 11.94% |
| 8 | 53,136,000 | 47,337,600 | 10.91% |
| 64 | 244,308,016 | 216,035,952 | 11.57% |
| 256 | 762,633,600 | 654,181,104 | 14.22% |

The 6,000-row terminal cleanup fixture retains the same 5,488 complete rows after removing the same 512 exact identities. Its full validation/filter/compression transport allocates 73,976,832 bytes before and 42,208,832 after (42.94% less). The isolated identity reader allocates 393,011,496 versus 10,368,384 bytes across twelve passes (97.36% less), with matching checksums. The fixture deliberately contains 3,000-character trailing evidence; it is a controlled workload, not a recovered private pending-book payload.

The Maven JSON boundary has a separate limitation: its empty-path case allocates about 7.6% more, while its populated-path cases allocate less. It is retained in the JSON receipt rather than being omitted. Android JSON is measured independently above. These measurements are method-scoped JVM allocations; no percentage improvement in total phone GC, trading speed or profit follows from them.

The companion [machine-readable receipt](9325-labeler-checkpoint-allocation.json) records source hashes, exact test counts, parity results and full measurement values. Full required/historical Android tests, startup, signing, upgrade and runtime acceptance still apply to the integrated candidate. Fresh owner-phone evidence is required to assess overall GC, waiting-token coverage and decision-to-fill latency.
