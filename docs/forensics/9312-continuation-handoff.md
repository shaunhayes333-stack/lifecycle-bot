# AATE 5.0.9312 acceptance follow-through

Source checkpoint: 7 December 2026, Australia/Brisbane. This successor starts from published `57a95189e5be843e3532d2ae3469486a2c0ef654`, preserves the parallel test/documentation correction `0a0aec1d336ac83b47dc5c64a57b4cc15f299de7` as its release parent, and retains the complete protective handoff, armed scheduling, queue, Copy, migration, reference and allocation repairs documented in `9311-continuation-handoff.md`. The full audit register remains `9310-full-audit-ledger.md`, now **104 current entries and 47 retained historical numbered entries**.

## Why another revision is required

The 9311 Android release APK compiled and passed its signing, identity and security checks. Exact-commit Runtime Smoke `47691890700` completed successfully. However, Build `47691890582` failed both the required and complete historical selections at `compileReleaseUnitTestKotlin`, before any tests ran:

> Smart cast to CopyEntryEvidence9311 is impossible because restored.copyEntry9311 is a public API property declared in a different module.

The generated artifact is explicitly `AATE_v5.0.9311_UNVERIFIED_TESTS_FAILED`; it is not an accepted deliverable. Downstream upgrade and release publication gates were skipped. The successor must pass the entire pipeline; a successful app compilation or debug runtime does not excuse the test compilation failure.

`Aate9311CopyOutcomeTest` preserves the parallel parent's exact `requireNotNull` local binding of the restored evidence, then checks the same wallet and observed time. No production API visibility, assertion or test selection is weakened. A separate production jar followed by a separate test jar reproduces the original compiler error and runs all **32 corrected Copy cases successfully**. This closes the local harness's module-boundary gap; it does not substitute for Android CI. See `9312-copy-test-boundary.md`.

## Newly confirmed report and allocation corrections

The runtime showed “Lifetime completed trades” changing from **4,133 to 4,070** after restart while the historical journal still represented 4,133 closes. The exact 63-position difference follows from the seeded **4,096 closed positions / 8,192 events** plus 125 later events: FIFO displacement removes 62 complete old pairs and the next old BUY. Replay cannot recreate the final unpaired historical SELL's closed position. This is not evidence of money or open-position loss.

The canonical count producer actually exposes current retained `closed.size`. Its field and report consumer are now named `retainedCanonicalCompletedTrades` and “Retained canonical completed trades.” The count expression, journal, event window, balances and replay remain unchanged; no lifetime authority is fabricated. The existing canonical snapshot regression passes, and a normalized comparison proves that only the field name and explanation changed. See `9312-retained-canonical-count.md`.

The observed hot history and shadow owners also constructed fixed two-item sets on every invocation. Replacing those sets with equivalent comparisons preserves complete returned rows, emitted diagnostics, shadow ownership and close/acknowledgement behavior. The final controlled JVM probe measured **1,867,808 → 98,336 bytes** over an 8,192-row journal pass and **777,600 → 0 bytes** over a modeled 600-ticket × six-leg shadow slice. Earlier probe runs differed with callback boxing and JIT optimization; no universal per-call allocation cost is asserted. These are actual-owner JVM measurements, not measured ART savings or a whole-process GC reduction. `StrategyTruthLedger.isRecoveryInventory` also avoids uppercase copies for fields without the underscore required by every original recovery marker. Its original Unicode conversion remains for possible matches; actual-row parity, field boundaries and every Unicode scalar were checked. Seeded 8,192-row JVM passes fell from 524,320 to 32 bytes, and synthetic full-position passes from 852,000 to 32 bytes. See `9312-hot-predicate-allocation.md` for exact source hashes and scope.

## What the 9311 runtime actually establishes

The exact-commit artifact `runtime-logcat-7762`, ID `16006033753`, has ZIP SHA-256 `36857d24d78e0cc28b261591b3ffbdc4d94e585fad0c4b5c37ec7de00dc8b40d`. Both embedded reports identify `5.0.9311@57a95189e`.

- The latest execution witness passed for **142.763 seconds**: 12/12 worker heartbeats, six crypto dispatches and six terminal results, zero crypto pending, ten exit starts and ten completions, and 325 exit evaluations.
- The full primary capture contains **35 unique newly committed PAPER buy tickets**, with no unidentified committed receipts. This is separate from the synthetic history and is not restricted to the final witness window.
- All seven device checks passed. Background/home held the foreground service for 180 seconds; doze used 60 seconds of **light idle** because deep idle was unavailable. Twenty-three activities rendered. Restart restored 47 open positions with zero duplicate mints, the same coin-grade store identity and 2,761 shadow tickets, and resumed a loop without recorded redispatch among the checked attempts.
- The dashboard motion check briefly used a LIVE display with **auto_trade disabled and no wallet**, then restored the configuration. It is not a funded LIVE trade test. The null accessibility-root observation was retried before the successful motion frames.
- The legacy restart XML event count of 0→0 is not retention proof: canonical event rows live in the separate NDJSON store. Use the actual bootstrap and per-owner restore evidence.

The runtime is an API 30 x86_64 **debug/PAPER** workload with seeded history. A separate release-emulator upgrade check remains mandatory for the successor's signed APK.

## Performance remains open

At 618 seconds uptime, that runtime reported **524 GC events / 484,320 ms accumulated GC time**, including **120 blocking collections / 304,098 ms**, and **46,297 MB allocated**. The heard-clock acceptance display reported p50 32.6 seconds, p90 556.0 seconds, 35% within five seconds and 416 waiting beyond five seconds. Its population includes still-waiting episodes; these are not exclusively completed-decision percentiles. The maximum recorded canonical cycle duration was 98.252 seconds and can include waiting or scheduling.

The allocation window still identifies tail lanes, toolkit refresh, curve-frame work, labeler and shadow evidence as investigation owners. The source corrections above remove reproduced waste; they do not establish that the remaining global bottleneck is fixed. The post-restart heap was captured without GC first and includes 74.5 MB classified as garbage, so retained heap alone is not a leak diagnosis. No uncaught fatal exception, app ANR, verifier failure or OOM was found in this artifact, but nonfatal source failures and notification-cap warnings remain.

No LIVE fill or live execution latency sample was recorded. Phone GC, OPSEC's 201.5-second pre-liveSell delay, named-launch verdict delivery and profitable outcomes after costs remain distinct acceptance targets.

## Historical provenance and continuation

The latest owner report remains **9309**, not 9311 or 9312. FOLD's raw hard-stop lot predates the recovered 9307 capture session and is historical in the later report; the executing build is unknown. Its two submission attempts still lack a full per-signature stage join. Preserve HZaq's whole-position buy/two-partial/final-sale quantities and costs. The original GV4 near-zero writer remains unknown. QI no-quote, Optus missing pool mapping and MoneyMon deferred safety proof remain separate.

The existing hourly AATE repair task has completed a fresh run without an action-required pause. Its exact saved cursor version was recovered; a versioned merge preserves prior diagnostics and the paused-state history. Continue from current main and this full register, respect active work and branch leases, and fix newly reproduced owner defects without dropping gates. Neither the monitor nor this release changes ChatGPT session permissions or proves phone installation. Final exact-commit build, test, signer, upgrade, runtime and APK-byte receipts must accompany the accepted successor.
