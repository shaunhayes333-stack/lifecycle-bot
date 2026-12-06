# 9302: retain first-decision work and coalesce overlapping token passes

## Observed scope and limits

The supplied `aate_pipeline_20261206_222625_208.txt` report identifies build 9301. It reports PRINT first-decision latency p50 432.6 seconds, native-core stage maximum 104,263 ms, full-cycle maximum 113,929 ms and 16 HEARD_NUDGE slot refusals. These are aggregate operational observations. The supplied per-mint launch and research streams stop before this latest session; they cannot establish a current-session first-print-to-decision history or prove the cause of any particular missed profitable trade.

Code inspection establishes two loss paths and one redundant-work path independent of those aggregates:

1. `HeardClock9075` marks its one-time nudge before dispatch. `FastLaneRetry9054` previously did not consider `HEARD_NUDGE_9079` retryable. A transient occupied slot could consume the only nudge without a pipeline pass.
2. A launch that was not yet watched retried protected intake only at witnessed print 3/20; the callback returned at 40/80 even though missing facts may have arrived. Watched tokens already received those later passes.
3. Supervisor leases protect only supervisor workers. Event workers from different sources could simultaneously run the full mutable pipeline for the same mint, repeating hydration, native evaluation and gate work. No claim about the measured rate of such overlap is made without a new runtime capture.

## Changes

The nudge now uses the existing normal bounded retry: the same 3-second initial acquisition deadline inside the existing 5-second event deadline, suspended 75-ms retries, the same queue limits and six shared event slots. It cannot consume the three slots reserved for armed fires. Cancellation and generation checks remain in place.

Unwatched launches can retry protected intake at each existing witnessed milestone, including 40 and 80. This does not manufacture a print or waive intake, liquidity, eligibility or execution checks.

`DecisionCycleQueue9302` coalesces overlapping entry work by full, case-sensitive mint, runtime generation and paper/live mode. Its monitor protects at most 128 small state entries; it is never held while pipeline work executes. Each active token retains at most one fresh event, using its latest reason. A routine supervisor poll can yield to an active pass without creating an event replay or overwriting a waiting print.

Completion leaves the fresh event pending until another worker actually claims it. A normal fast-lane wake asks for a current full read and reloads current configuration through the existing `cycleCfg8779` path. It does not reuse or extend an armed fire, quote, ticket or execution authorization. If the bounded event acquisition expires, the pending mint stays in the queue; the regular selector can pick up to eight eligible pending mints within its existing cycle capacity, ahead of its usual source-balanced tiers. Existing bans, quarantine, probation/demotion, supervisor cooldown, orchestrator polling and admission gates still apply.

Canonical open positions route to the existing dedicated exit sweep before the entry-work lease is acquired. That also clears any now-unneeded pending entry refresh. Coalesced calls do not falsely increment processed counts or stamp an early-return terminal gate on the active worker's candidate. Both fast-lane passes now carry the fast-lane clock marker.

If a supervisor has already consumed a forced refresh or socket polling permission when its pass is coalesced, it restores one ordinary-tick poll. This avoids losing the refresh without generating an immediate replay loop. A replay from a chain answer retains the existing two-chain-slot limit for acquisition and release; generic replays cannot inherit an armed fire's reserve.

No timer steals an active lease: a canceled or timed-out financial operation may still be running. New runtime generations and modes use distinct keys. At the bounded queue's capacity, work falls back to its preexisting execution path instead of being refused. Idle invalidated requests are pruned during regular selection. The queue neither cancels a slow native pass nor introduces additional workers or a polling thread.

## Verification and next capture

Eight pure JVM tests cover concurrent ownership, latest-event retention, replay after an expired wake, mode/generation/full-mint separation, stale completion, bounded fallback, cleanup without stealing active work, routine-poll behavior and canonical-open cleanup. Two coroutine tests exercise nudge permit recovery and runtime invalidation on the production retry helper. The oversized-method budget is unchanged or reduced; the canonical-open block was extracted from the oversized pipeline method.

The pipeline health report now includes `decisionCycles9302`, explicitly scoped to this process, showing active/pending counts, oldest active duration, coalesced/replayed counts, high-water size and fallback count. The next installed-build capture must establish whether real native/cycle latency and first-decision coverage improve, including full-mint decision timestamps and live position identities. These changes alone do not establish profitable live executions or successful on-phone deployment.
