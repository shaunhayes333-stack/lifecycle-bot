# A14 — Full spot exit re-quote provider circuit (local)
Baseline `5914b2d`, original A14 in [the audit index](aate-audit-closure-index.md).
Rebased the earlier local re-quote candidate and retained its existing
Jupiter provider-class and two-failure circuit policy. The full-exit Jupiter
re-quote exception handler previously always continued to the next slippage
tier, unlike the first quote's provider-aware route selection. The partial
profit-lock loop already has its own provider-transition handling and
was not changed.

The patched catch records only an existing provider-class failure in
the exit circuit. If the existing circuit says to rotate, it first adopts
any unresolved signed sell via the established ledger path, then exits the
Jupiter tier loop. Existing alternatives still run if there is no signature;
an adopted signature goes to the same verification path, not another build.
No-route, local lockout, valid/healthy quotes, broadcast, cap, signature
finality and portfolio policy are otherwise unchanged.

Offline: five focused Kotlin tests passed (actual provider breaker,
exact extracted before/after catch with up-front fixture failures, and
full-source guards for pending/adoption ordering). With one prior 503,
a two-tier re-quote fault replay went from 2 attempts to 1. Without prior
failure, five repeated faults stopped after 2. An unresolved signature
returned unchanged with no alternate-build entry (the fixture injects
the established ledger lookup result). Healthy, isolated 503 then success,
no-route then success, and local-lockout then success controls each built
exactly once, no alternate attempt. A source check pins the actual
Executor's pending precheck and guards on both alternate routes.
Publication integrity and 142 locked rules passed.

No provider traffic, live orders, push, Android build, or measured
latency/fill result. Nothing establishes that the original Illusion
missing trace interval came from this branch, or that all retry paths
or post-build finality delays are fixed.
