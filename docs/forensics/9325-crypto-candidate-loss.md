# 9325 — exact ownership of crypto candidate invalidation

Historical C06 and current T01 remain part of the full audit. The earlier repair preserved READY during generic WATCH/QUALIFY updates. This continuation fixes a separately reproduced invalidation race in the same owner.

`CryptoStrategyCandidateBooks7803.lose` read an immutable entry and validated its revision before a second map operation. A fresh READY could arrive between those operations. The older loss then overwrote that fresh decision, including a newer revision; it could also recreate an entry that had been removed.

The loss now supplies the exact captured entry to the existing mutation, which compares identity inside `ConcurrentHashMap.compute`. If the entry changed or disappeared, the old loss has no effect. A matching loss still retires its own candidate. This preserves candidate scores, source revisions, timers, caps, FIFO scheduling and every execution authority.

## Verification

Six new tests exercise the actual owner, with a controlled pause at its real map mutation boundary. They cover a matching loss, wrong revision, different revision arriving during the pause, renewed evidence for the same revision, removal, and a revision-unspecified older loss. Twenty existing crypto learning, attribution, mode and observed-flow tests execute alongside them. The exact 9324 source fails four race cases; the repaired source passes all 26 methods in separate production/test Kotlin modules.

The JSON receipt gives source and log hashes. Persistence, telemetry, registry and runner-study are explicit external test boundaries. This establishes the source race and its repair. It does not measure missed signals on the phone or establish profitability, provider availability, or full Android release acceptance.
