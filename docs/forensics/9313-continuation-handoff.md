# 9313 continuation handoff

Date: 7 December 2026, Australia/Brisbane. Release version: **5.0.9313**; Android version code **9813**. Parent: published 9312, **`0bbea37fa690a6f4c7560f655c9c49fb4ff1e6c0`**. The exact delivering commit and CI runs belong in the external acceptance receipt, so this source note does not pretend to know its own future commit hash.

## What this successor repairs

N18 fixes an incompatible checkpoint writer/reader contract in the existing owners. Six thousand default production observations create 9,011,999 decoded characters, beyond the old six-million graph decoder. Pending rows now share symmetric transport limits: 6,000 rows, 65,536 characters per row, 32 Mi decoded characters and 8 Mi packed characters. The stream validates the complete immutable input before owner callbacks and avoids a whole inflated-book copy. Generic Cortex graph guards stay at 1,500,000 packed and 6,000,000 decoded characters. This is a bounded transport, not a guarantee that arbitrary free-text observations fit.

An unavailable pending checkpoint remains unavailable, with original durable bytes preserved and an in-process bounded retry. The prior mint/lane observation retains its slot until recovery. The labeler's new observation intake reports that temporary unavailability; upstream decision receipts, trade admission/exits and unrelated learners keep their existing paths. Oversized writes are refused before commit and do not trigger unbounded immediate retries.

N20 fixes two reproduced terminal durability defects. A failed preference commit can update cache without updating disk; cleanup must not infer durable absence from that cache and retire an external terminal receipt. A separate ordinary-save path removed the terminal in memory without deleting its external outbox row. Both save paths preserve ownership until the checkpoint and external deletion succeed. Failed deletion remains retryable. Superseded whole-book helpers are removed as their callers migrate.

N19 repairs the seven 9312 Android integration assertion/fixture failures while preserving their behavior requirements. The Copy-history regression uses the actual 50-wallet named producer rather than a zero-wallet local adapter. Required and historical tests remain in place, and both new 9313 test classes join the required selector. See `9313-pending-checkpoint-contract.md`, `9313-integration-regressions.md` and `9313-checkpoint-owner-regressions.md` for reproductions, scopes and exact receipts.

All preceding 9311/9312 repairs remain: position/generation/mode-owned protective exit handoff; original launch-window ownership and immutable runner event identity; retryable bounded queue claims; immutable Copy entry attribution and canonical whole-position mode outcomes; typed migration/source-clock provenance; ticket-owned BUY decision references; bounded history/buyer allocation and the truthful retained canonical-close count. The HZaq buy, two partials and final sale remain preservation controls. No blanket QI, Optus or MoneyMon gate waiver is introduced.

## Why 9312 was not delivered

Build **47696595049** at the parent commit compiled and signed, but its required selection ran **4,618 tests with three failures** and its complete historical suite ran **11,480 tests with seven failures**, zero errors and zero skips. All eleven 9311 classes executed. Upgrade and release acceptance were skipped. A compiled, signed artifact is not an accepted artifact.

Runtime **47696595063** at that exact parent passed its 148.475-second functional witness, all seven device checks, 12/12 workers, 3/3 crypto terminals and 10/10 exit witnesses. It produced **23 new PAPER buy tickets**, distinct from seeded history. This is API 30 debug/PAPER evidence. The wallet-free dashboard LIVE-mode animation check had auto_trade disabled and did not place LIVE orders.

Memory pressure is still open: before restart, that runtime measured 601,884 ms blocking GC, **79% cumulative** and **98% over its latest 37 seconds**. Its much shorter post-restart process is not a like-duration improvement comparison. Restart restored 42 open positions with no duplicate mint and 2,990 shadow records; the legacy XML 0-to-0 check is not proof of real historical-data continuity. N18's constructed failure is consistent with a prior pending-restore discrepancy, but no original raw checkpoint was recovered to establish that event's cause.

## Required new acceptance

The exact published 9313 source must pass the existing 25 static checks, required regression selection, complete historical suite and its baseline comparison. All eleven 9311 and both 9313 classes must be present in the results. Local focused suites overlap; do not add their counts to an Android total or treat modeled platform boundaries as a device test.

The new release must also pass signed APK identity/security, API 35 in-place upgrade from the actual previous successful main artifact, release acceptance and exact-commit API 30 runtime with a witness of at least 120 seconds and all seven device checks. Verify the previous artifact's run, head, version and signer instead of assuming which build is installed. Preserve any PASS-WITH-CAVEAT upgrade limit verbatim in the acceptance report.

Deliver only the accepted artifact. Check package `com.lifecyclebot.aate`, version 5.0.9313/code 9813, minSDK 26, targetSDK 34, non-debuggable release, a single verified v2 signer and certificate SHA-256 `e9e0c91dc5fd72e53474f22c1fa57574d0d9dc1df906776b8218d9d0cc6a9ff3`. Hash the APK bytes, match the verified/published hash in the final gate and join it to the exact source. ZIP metadata hashes alone do not identify the APK. Record source, tests, upgrade scope, runtime scope, signing and artifact hash together before delivery.

## Continuing evidence and monitoring

The complete audit is `9310-full-audit-ledger.md`: **107 current findings/checks and all 47 historical numbered items**, retaining every old stable ID. Locked rules total 29; the previous 28 rule objects remain intact and R29 records the checkpoint contract. A source repair or green build does not close a runtime or economic target.

The owner capture remains 9309 at 04:39 Brisbane. OPSEC's 201.5 seconds was before liveSell and includes protective checks and deferrals; it is not established pure queue time. FOLD's hard-stop lot predates the recovered 9307 capture, so its executing build remains unknown and the two-send signature/stage join is still unavailable. PQSB's later journal records 73,289 ms heard-to-decision and 2,591 ms decision-to-confirmation. Preserve the two ungraded original launch windows and the invalid-reference GV4 investigation. None of the new code establishes the missing historical writer or guarantees future profitable fills.

The hourly monitor's earlier successful attempt contributed the verified parallel Copy test correction. Its later retry reused run ID `56f6bdca-a2b4-832c-914f-d9d75d7e76a4`, ran 20:24:09–20:26:01 UTC on 6 December, returned empty content with `requires_user_action=true`, and the platform paused it at 20:27 UTC. The API exposed no reason or actionable prompt. Do not claim that monitoring remains active, repeatedly resume it or create a bypass replacement. Foreground source, CI and delivery work continues under the existing authorization.

The existing diagnostics cursor was successfully saved as native version 10 during source work, preserving eight processed inputs, all original history, actual failed 9312 acceptance/runtime and the unpublished 9313 checkpoint. Later publication/acceptance updates may supersede that version. Read the exact current version and merge before optimistic replacement; never drop newer records. Do not access the previously rejected private telemetry database, extract embedded credentials, place trades or publish private diagnostics to the repository.
