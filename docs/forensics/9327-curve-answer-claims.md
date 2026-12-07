# Curve answers retain an exact claim through the actual pass

This is a continuation of concurrent-main audit **N69**, based on `4335c007b40072cfd5b4bf88724563fe0d9c0d0e`. Its original answer-driven promotion is retained. No original audit row is replaced.

## Confirmed defects

The original answer path removed its pending ask before registry promotion and callback delivery. `promoteFromProbation` removes that registry probation row, so a failed or missing callback cannot simply promote it again. The wake timestamp was also written before delivery, including declined attempts. Separately, an older 30-second fallback could remove a replacement request by mint alone; repeated asks scheduled another three timers each time; and queued checks did not enforce their original runtime generation.

Five identical actual-source orchestration counterexamples fail on the frozen concurrent implementation and pass on the repair: missing callback, throwing callback, old fallback deleting replacement, repeated timer growth, and stopped-generation promotion.

## Ownership changes

`CurveAnswerClaims9327` gives each ask, queued/running check and dispatched pass an exact identity. Registry promotion is remembered separately from completed pipeline delivery. Missing, refused, throwing or cancelled delivery remains retryable. A stale callback or fallback cannot remove or acknowledge another request. Worker submission that throws after enqueue cancels only its unstarted task; an already running check keeps its ownership.

BotService carries the captured generation through protected intake and the existing fast lane. The original tape-symbol/registry-symbol fallback remains. Completion uses the existing `FastLaneClaims9321.onFinished` result after an actual completed cycle. Launching a coroutine, creating a token row, attempting a slot or coalescing an unfinished cycle does not acknowledge the wake. Existing generation/mode validity, intake, safety, lane, FDG, size and exit rules continue to apply.

The 4,000 pending cap is now admitted atomically. The original 3/10/30-second fallback schedule is retained once per exact ask. Overflow leaves the registry candidate and provider request intact and reports `full`; it does not spawn unbounded extra wake tasks. The latest 4,000 completed-wake receipts retain the 60-second deduplication window. Evicting an older receipt can permit another protected evaluation, without deleting a candidate. No armed-event proof window is restarted.

## Verification

The actual probation orchestration and complete claim/runtime owners pass **19 methods**: 13 new committed cases and all six concurrent-main identities. Cases cover missing/throwing/declined callbacks, registry already promoted, replacement expiry, duplicate scheduling, capacity, generation stop/restart, submit failures, invalid liquidity, cooldown timestamps, concurrent ownership and service wiring.

A separate actual BotService method-slice run passes **59 methods**: 53 retained heard/fast-lane controls and six curve cases for cancellation, protected-intake refusal, coalesced cycle, generation change, mode change and completed pass. Only the two existing source-string assertions were updated to require both completion listeners; their method identities and other assertions remain.

The five common frozen controls fail on the original source and pass on the changed source. All tests use explicit external provider/platform/registry/scheduler boundaries. The [receipt](9327-curve-answer-claims.json) records exact source hashes, counts and evidence digests. These are source/host findings; no claim is made that the phone's observed 103-second median, all missed opportunities or profitability is already repaired. Exact integrated Android and new-process runtime acceptance remain required.
