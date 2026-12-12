# Independent ModeLearning 9465 peer review

Status: **PASS for the reviewed final source and host receipts. No concrete blocker remains in this scope.** This is an independent read-only review; full Android/CI execution and installed behavior remain separate gates.

## Semantic and durable-state review

Reviewed the complete entry-fact owner, three migrated decision readers, canonical adapter/registration, whole-terminal eligibility, frozen entry lookup, epoch/import handling, the existing atomic transaction and snapshot cleanup/restore. Exact terminal and entry position/mint/lane/runtime identity must agree. Unknown proof, nonfinite or sign-conflicting economics and pre-reset terminals do not train. LIVE and PAPER remain separate. The source, phase and liquidity facts come from the frozen entry; absent components remain unknown. UTC entry hour is compared with the supplied decision clock. Canonical whole-position returns include partials and fees. Original legacy history stays archived and does not silently seed the new recipe.

Book, exact receipt and full evidence commit atomically. Failed reads/commit remain pending; restart/lost-ACK delivery reloads durable evidence without duplicate learning. Snapshot memory trimming can reload the original durable entry. Missing entry follows the existing grace and explicit exclusion policy. The startup race is repaired by the existing off-thread persistence restore-completion callback, and import-awaiting-restart is not a ready store. Decision readers do no I/O.

## Resolved worker ownership blocker

The earlier initial-delivery path could run the new Mode serialization/commit on a sell caller. The final source creates scoped permission only around the existing canonical Dispatchers.IO retry pass. It restores/removes ThreadLocal state in finally and contains no suspension within that permission scope. Mode's early delivery guard precedes durable ACK lookup; the direct adapter guard precedes entry snapshot lookup. Outside that scope, pressure-held and consumed-budget work remains pending without a false failure, ACK or exclusion. Other consumers retain their existing delivery path.

The worker selects at most 32 envelopes using an ephemeral local batch and permits at most one Mode book attempt per existing 31-second retry pass. It uses the existing LiveFirst owner, not a new worker or queue. Selection orders existing owner eligibility, untried/oldest retry deadline, then newest terminal time/full identity; it does not prefer positive returns. Both direct publication and retries use the original immutable canonical envelope. Finally resets the existing running flag and rechecks Mode pending work through the same scheduler, closing arrivals before reset, between reset/recheck, and after recheck.

## Reviewed verification and limits

- Final actual-owner JUnit log: **26/26 passing**, 0.382 seconds in the recorded host run.
- Actual dispatch-function fixture: before the permission repair, two inline Mode book loads and one commit; after it, **zero inline Mode book reads or commits**. The original +250% canonical fixture value commits once; the other consumer remains inline and does not repeat. This before comparison is the pending 9465 implementation with worker guards removed, not published 9464.
- Three worker-exit arrival interleavings complete the two original outcomes through two worker launches, with no inline Mode book I/O. Readiness/import/read failure, worker exception, restart and lost ACK preserve exactly-once learning. Eight pending records progress one book per pass with no quota-induced failure/exclusion/ACK.
- Resource fixture: **5,454 synthetic envelopes**, comprising 5,438 pre-epoch, 13 initially eligible, two missing-entry controls and one later eligible arrival. All **14 known positive/negative/scratch outcomes** are retained; the later arrival is accepted on pass two; final pending is zero after 184 measured passes. All passes obey at most 32 deliveries and one book attempt. Pressure hold performs zero Mode book reads/commits. These are controlled sensitivity counts, not installed eligibility or a guarantee under unlimited arrivals.
- Maximum measured whole-worker allocation is **32,940,408 bytes**, and maximum host duration **107.473208 ms**, in this fixture with a 128-cohort maximum-cell book. This is not an Android allocation/time bound. The 184 passes allocate 702,892,416 bytes cumulatively; this is not retained heap or a single burst.
- Earlier retained-graph receipts remain: 497,912 bytes at 30 short-key cohorts; 2,124,024 bytes at 128 cohorts/15,872 short-key cells; 772,328 bytes at 128 cohorts/3,840 maximum-length non-Latin cells under the 65,536 UTF-16-unit key budget. The maximum-label case does not contain 15,872 long-key cells.

The fixtures use the actual owners and dispatch functions, with scheduling, durable ACK/SQLite and canonical registry hydration controlled at service boundaries. They do not demonstrate installed performance or realised profit.

## Reviewed source anchors

- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/SolanaMarketScanner.kt:793` — `fun terminalExclusion9465(`; SHA256 `c5e33b13bf6b923de2734019a2e38fab60843c84acd58f23414e9c380bf34c4b`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/SolanaMarketScanner.kt:812` — `fun entryExclusion9465(`; SHA256 `c5e33b13bf6b923de2734019a2e38fab60843c84acd58f23414e9c380bf34c4b`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/SolanaMarketScanner.kt:826` — `internal fun recordTerminal9465(`; SHA256 `c5e33b13bf6b923de2734019a2e38fab60843c84acd58f23414e9c380bf34c4b`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/SolanaMarketScanner.kt:911` — `fun getScoreBonus9465(`; SHA256 `c5e33b13bf6b923de2734019a2e38fab60843c84acd58f23414e9c380bf34c4b`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/SolanaMarketScanner.kt:923` — `fun getScannerPrefs9465(`; SHA256 `c5e33b13bf6b923de2734019a2e38fab60843c84acd58f23414e9c380bf34c4b`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/FinalizedBusConsumerBridge6465.kt:348` — `internal fun deliverToMode9465(`; SHA256 `1add61a08a25e90d1d5a76797a2a5931637c882e2255d9f49a64b60d122aa0d8`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/LearningPersistence.kt:123` — `try { ModeLearning.hydrate9465() }`; SHA256 `64dc0eddfc315cba89994f9206e69f3f9b0cfecbc5d3187ea60bc586d07b0ad1`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/LearningPersistence.kt:584` — `fun currentStoreReady9465():`; SHA256 `64dc0eddfc315cba89994f9206e69f3f9b0cfecbc5d3187ea60bc586d07b0ad1`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/EntryStrategySnapshot6450.kt:300` — `private fun restore6567(`; SHA256 `100f8a09cb5fa685bab22b8dc0eead7123c0891d58a4ecb5788e47af80c72aed`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalFinalizedTradeBus6464.kt:336` — `internal fun modeLearningWorkerEligible9465()`; SHA256 `6597c378cc24f63d638ec432f1a588d41ad18be725091edece0f54594d7a1c06`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalFinalizedTradeBus6464.kt:347` — `internal fun <T> withRetryWorker9465(`; SHA256 `6597c378cc24f63d638ec432f1a588d41ad18be725091edece0f54594d7a1c06`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalFinalizedTradeBus6464.kt:360` — `if (name == "ModeLearning9465" && !modeLearningWorkerEligible9465()) return`; SHA256 `6597c378cc24f63d638ec432f1a588d41ad18be725091edece0f54594d7a1c06`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalFinalizedTradeBus6464.kt:420` — `private fun modeRetryBatch9465()`; SHA256 `6597c378cc24f63d638ec432f1a588d41ad18be725091edece0f54594d7a1c06`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalFinalizedTradeBus6464.kt:467` — `withRetryWorker9465 { redeliverPending6486() }`; SHA256 `6597c378cc24f63d638ec432f1a588d41ad18be725091edece0f54594d7a1c06`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalFinalizedTradeBus6464.kt:476` — `if (modeRetryPending9465()) requestRetry6486()`; SHA256 `6597c378cc24f63d638ec432f1a588d41ad18be725091edece0f54594d7a1c06`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/FinalizedBusConsumerBridge6465.kt:369` — `if (!CanonicalFinalizedTradeBus6464.reserveModeBookAttempt9465()) return false`; SHA256 `1add61a08a25e90d1d5a76797a2a5931637c882e2255d9f49a64b60d122aa0d8`
