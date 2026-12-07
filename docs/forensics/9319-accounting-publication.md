# 5.0.9319 — verified accounting publication

## Release boundary

This candidate continues published but **unaccepted** 9318, commit `b7e026d67e8cad47fdc55a1ec830a0d0e57430c3`. Accepted 9317, `e54e117b150d986b331931b73cf0d905bdd828d3`, remains the installed-release reference until a successor independently passes its gates. Version is **5.0.9319 / code 9819**. Preserve the entire audit ledger: **124 current IDs, 47 historical rows and 30 locked rules**.

The 9318 required selection passed all 4,748 methods. Its full selection executed 11,610 methods, with 11,609 passing and one obsolete source-shape assertion failing in `Aate8419ReturnMagnitudeTest.the_clamps_are_gone_from_the_miner_and_the_shadow_books_and_the_bus_classifies`. The test still demanded `return DoubleArray(0)` after N33 removed the unused returned arrays. Build `47770461821` therefore failed and did not publish an accepted APK. Keep artifacts `16040082829` and `16040575273` and the original failure; no baseline or method is removed.

Separate Runtime `47770461735`, artifact `16039193707`, also failed. At 17:33:55.605 Brisbane on 7 December, its completed snapshot had zero cash/basis/realized/quantity deltas but `forensicCurrent=false`, `forensicReconciled=false` and `accountingCurrent=false`. Its balances match records about 34 seconds earlier despite later durable receipts. Forty identified PAPER tickets and seven passing device checks do not satisfy that failed currentness witness. One 1.128-second wait on `TradeHistoryStore.validRowsNewestFirst7346` was observed; its exact causal role is not established. The observer, tolerances, receipt requirements, window and retry bounds remain unchanged.

## N36 — retain the return-magnitude contract after dead-array removal

The same historical method now exercises the actual miner: corrupt returns below −100% create no cell and do not consume the identity; a later valid +500% observation with that identity is booked once at its full magnitude; another corrupt observation cannot alter existing counts, sums or squared sums. Existing no-clamp, shadow, bus and classification checks remain. All seven original class identities remain.

The host witness uses the actual extracted learner kernel with explicit external adapters. Four selected historical methods fail once with the original obsolete assertion and pass with the repaired assertion. Removing the actual corrupt-label guard in a scratch-only counterexample causes two failures. This is not an execution of the full Android class or application. The complete original and repaired test sources, compile output, JUnit output and hashes are retained under `return-magnitude-9319` in the evidence packet.

## N37 — publish the exact replay that reconciliation verified

A deterministic frozen-source witness uses the actual 9318 journal publisher, forensic reconciler, revision refresh, pass runner and coalescer. The caller reads replay R100 with cash 7; reconciliation refreshes to R101 with cash 5 and verifies it; both mutation publication and `forcePublish` then publish the caller's old cash 7. Controlled boundaries are the history provider, ledger, positions, receipt data and logging. The witness is positive proof of this source defect, **not** proof that it caused the separate runtime currentness failure.

The existing completed forensic record now carries the exact immutable replay it compared, alongside the same key and delta fields. A current, fully reconciled capture exposes that object. Both publication entry points use one production path and take every economic value from that verified replay. A revision number alone is insufficient: a different bankroll or quarantine scope can produce a different replay at the same journal revision.

The existing cached publication and economic revision share one atomic state, so a concurrent economic mutation invalidates the publication compare-and-set. Monotonic publication order and journal/economic provenance stop older completions replacing newer snapshots. Ledger, journal, treasury and receipt reads execute outside any new monitor. The treasury is read directly from the ledger's existing atomic snapshot, so an unavailable read cannot be converted into a fabricated zero by a convenience wrapper.

Incomplete, malformed, unknown or noncurrent proof retains the prior reconciled display. A known revision movement requests the existing coalesced continuation; unchanged real discrepancies and incomplete receipts do not create an accounting-error polling loop. Cold state stays unavailable. No second accounting owner, persistence format, trading threshold, execution policy or live wallet authority is introduced.

Historical source assertions in the GoldenTape closed-lot test and Aate8794 async-notification test follow the shared verified-publication and atomic-revision implementation while retaining their identities and receipt/off-lock requirements. They must not be satisfied with dead compatibility text.

## Integrated local verification

The actual publisher, reconciler, revision-refresh owner, pass runner and coalescer now reproduce both original stale-value cases with the corrected result: mutation publication and force publication each publish verified R101 cash 5 after starting with R100 cash 7. The 21 new publication methods pass against a separately compiled production module, including economic mutation during treasury/proof reads, same-revision scope changes, incomplete receipts, unavailable/invalid treasury, concurrent publication order and bounded continuation. Controlled stores are explicit; this is not Android or phone acceptance.

The original two retained historical publication checks fail against the changed owner; their updated checks pass. Removing asynchronous revision advancement, removing the complete-economics guard or bypassing the shared force-publication path each makes its respective negative control fail. All 892 GoldenTape method identities and the existing Aate8794 identity remain. The N36 four-method host selection and its removed-corruption-guard counterexample remain separate evidence.

The prepublication inventory retains all 432 predecessor requested methods and adds 21 methods, for 453 requested identities across 45 classes. All nine local source checks pass, including all 30 locked rules. The frozen 4,832-method historical baseline, its comparator and the runtime workflow remain byte-identical. Actual successor Android counts and runtime results must be recorded from the delivering commit's artifacts.

## Required acceptance and unresolved work

Local owner witnesses and independent review precede publication. The exact published source must then pass required and full Android tests, the unchanged frozen historical comparison, signing/package/version checks, signed upgrade, Runtime accounting/device checks, and accepted-byte publication. All 432 predecessor requested identities remain mandatory; new 9319 methods are added through the existing required selector. Final counts and hashes belong to the source-bound acceptance receipt, not an assumed result in this document.

Phone GC and latency, the original OPSEC handoff and FOLD execution delays, FE3/HMJB armed verdicts, full learner acknowledgement, actual-money results and every remaining audit item stay open. HZaq's original whole-position buy/two-partial/final-sale reconciliation remains the preservation case. QI no-quote, Optus mapping and MoneyMon deferred proof remain separate causes. These repairs do not establish profitable trading or resolve the failed runtime's exact scheduler transition.
