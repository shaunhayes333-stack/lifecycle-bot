# Runtime store identity compatibility — 5.0.9322

Published 9321 (`34f9a630dce637aafaecc138e29413ca017b714b`) starts without the previous ART verifier failure, but Runtime **47805180002** fails both the persistent-store report check and the separate execution/current-accounting witness. This correction addresses the report contract only; it does not turn the whole runtime result into a pass.

## Exact observed failure and origin

Official artifact **16057201860** contains 27,464,423 bytes and has SHA-256 `30b4c45b6706f94e73233387bbba320973d479f1e64bdf5b4e5c460538000e86`. Its complete before/after reports contain the same 32-character persistent database identity, `0dd60f95b5cb6dcad22a423f2f8ba687`. Neither report is a watchdog partial. The after-restart report also contains `restored8355=2999`.

Commit `c8e3464495fd9c19dc68a650d060bf5979da9175` changed `CoinGrades9286.storeStatus` while moving SQLite off report callers. It placed queue diagnostics inside the previously stable token:

`coinGradeStore[identity=<32 hex characters> pending=… producerWaiting=…]`

The existing report/restart consumer in `ci/runtime_device_checks_8418.py`, and its shell acquisition loop, require the complete `coinGradeStore[identity=<32 hex characters>]` token. The extra fields prevented recognition and triggered the legacy fallback error, “Cortex report has no 'store (§8324 restore without reset)' line”. The underlying identity was present and unchanged. The six report attempts each waited for their original timeout because the acquisition loop could not recognize it.

## Correction

Keep the original identity token intact and append the complete queue diagnostics after it. This retains all pending/wait/interruption information, the worker-published identity, the explicit `NOT_LOADED` state and the no-SQLite report path. No database identity, persistence logic, queue bounds, runtime observer or timeout changes.

## Verification boundary

Replaying the exact exported reports through the unchanged Python consumer reproduces both original failures. Moving only the producer's closing bracket before the queue fields makes both report checks pass. Changed identity, unavailable identity and missing shadow-restoration counters still fail. This is a compatibility replay, not a new device-run acceptance.

The two `Aate9322CoinGradeStoreStatusTest` controls exercise the real production status owner against the existing reader token, require all six independent queue fields, retain unavailable identity and verify status reads do not initialize the SQLite lazies. The existing full CoinGrades persistence/queue and durable pending-path controls remain included: **25 local methods pass**, with zero failures or skips. The complete frozen 9321 owner fails the new loaded-identity test and passes the unavailable-store negative control; the corrected owner passes both. Local adapters cover Android context and SQLite ports; the exact Android build and unchanged runtime acceptance are still required.

The original runtime artifact separately reports `CASH_DELTA|BASIS_DELTA|REALIZED_DELTA|QUANTITY_DELTA` because its forensic/accounting observations are not current despite displayed cached zero deltas. That failure is retained for independent repair; it is not explained by this identity-token mismatch. The observed 21,620 ms bootstrap sample in `LatestBuySnapshot9306.promote` and severe heap/GC pressure likewise remain separate findings.
