# AATE 5.0.9640 HEARD fallback and motion-evidence repair

Named source baseline: `a1756655781bfbfeec313113a74c5cb6b8df6fbe` (5.0.9639). The successor must not be published unless that baseline first completes its exact Android acceptance and remote `main` still equals the named SHA. Date: 20 December 2026, Brisbane.

## Complete observed defect population

The exact 9638 PAPER runtime reported `heardRetry9533{handoffs=823 first=117 retry=706 fullPass=768 noFullPass=55}` and 772 full `HEARD_NUDGE_9079` fast-lane passes. `passInputs9414` independently found 621 FAST_LANE passes with the same feature revision, history size, price, liquidity, market cap, V3 score, position state and 30-second clock bucket as the previous completed pass; all 621 reached the same gate. The report does not join `passInputs9414` rows to their fast-lane origin, so 621 is the system-wide duplicate-pass population, not a claim that each row was a HEARD retry. The 706 HEARD retries are exact and are attempts on 117 original episodes, not new discoveries.

The limiting evidence is retained. Eighty-five retries were not proven identical by that fingerprint. Exact causal input landing produced 20 separate reruns (ten market-cap and ten liquidity wakes); birth produced zero. Removing every fallback is therefore not justified. The causal prediction is narrower: keep the one-second first attempt, preserve the original source clock and every late/waiting/never row, keep `InputLanded9411` immediate exact-mint wakes, and retain one six-second fallback for a missing callback. An older episode must still wait at least three seconds after its first pass. A clock-owned episode cannot receive a third pass.

For the observed 117 first claims, the clock-owned retry upper bound falls from 706 observed retries to at most 117. This is a source prediction. It is not a latency, discovery, fill or financial improvement until the exact candidate supplies a comparable runtime population.

The prior identical-input diagnostic collapsed every event-driven fast-lane pass into one `FAST_LANE` bucket. The candidate splits that bounded label into `FAST_LANE_HEARD_NUDGE_9079` and `FAST_LANE_OTHER`; it deliberately does not use raw per-fire origins as map keys. This closes the origin-join gap for future captures without creating a new high-cardinality heap owner. Historical 9638 rows remain unjoined and are not retroactively reclassified.

The 9637 and 9638 runtime artifacts also contain a contradictory UI verdict: `live_dashboard_motion` says PASS while its detail includes `ERROR: null root node returned`. Source trace found `adb()` captured stdout only, so a failed early `uiautomator` stderr line leaked into a later successful verdict. The repair captures stderr, retains every failed hierarchy attempt in `motion_hierarchy_transients.log`, and reports its count. PASS still requires a later valid hierarchy, simultaneous LIVE/Stop Bot/ring state, unchanged ring bounds and repeatable changed pixels. No animation, trading or app authority changes.

The exact 9639 full log added a separate reproducible false fault: stopping the service cancelled the startup hard-floor coroutine, but inner and outer `catch (Exception)` boundaries swallowed `JobCancellationException` and emitted `Startup hard-floor sweep failed`. Both boundaries now rethrow coroutine cancellation before ordinary per-position or worker error logging. The sweep thresholds, second-price confirmation, sell handoff and settled receipt requirements are unchanged.

The same capture supplied an exact automated-exit failure outside the compact report. Position `PAPER:6p6xgHyF7AeE6TZkSmFsko444wqoP15icUSqi2jfGiPN:6666:45` reached `TICK_PROFIT_LOCK_GAPPED_peak171_floor127_now0`, but every terminal attempt returned `LEDGER_PRECHECK_8576_QUARANTINED_INVARIANT`. The restart trace proves the false quarantine: 0.471870 tokens remained with 0.0060568703548134345 SOL remaining basis after partials, while the 6538 sweep divided that remaining token notional by the original 0.107333334 SOL lot cost and invented an impossible $3.3965 implied SOL price. Both the startup attribution sweep and `checkCanonical6635` now pair `remainingQtyRaw` with `entryCostSol - soldCostBasisSol`. A control with the same small quantity and no sold basis still fails closed and quarantines. No proceeds are invented and no ledger/quarantine safety rule is relaxed.

## Authority boundary and downside

- `HeardClock9075` changes scheduling only. It cannot decide, qualify, admit, size, order, sign, send, stop, sell or learn an outcome.
- First-attempt priority, two-claim sweep capacity, one-to-thirty-second eligibility, ten-minute never decision, exact first-heard timestamp and all five/ten-second denominator rules remain.
- `InputLanded9411` remains the immediate causal rerun owner; no callback or per-mint bound is removed.
- The downside is a missed second non-causal input change after the fallback. Reject the candidate if unique discovery, qualified/FDG identities or original-clock decisions are lost, or if exact causal callbacks fail to wake a changed mint.
- The UI checker changes evidence collection only. A transient is not discarded; raw details move to a separate artifact instead of contaminating PASS output.
- Startup-sweep cancellation handling changes lifecycle/error truth only. Real exceptions still follow the existing debug/error paths; a cancelled service cannot continue protective network work or masquerade as a sweep failure.
- Partial-basis repair changes the input pair to the existing physical-unit invariant, not its bounds or consequence. Original quantity/original cost and remaining quantity/remaining cost are the only permitted pairs; a genuine mismatch still quarantines and the terminal ledger still refuses quarantined cash mutation.

## Controlled tests and measurements

Scheduler controls require one first pass and one fallback, no third pass through 30 seconds, first-attempt fairness, two-slot capacity, original-clock retention, late completion isolation, listener failure, lifecycle replacement and actual decision ownership. The capture parser accepts historical pre-9640 retry lines, but a 9640 line must name `fallbackCap9640=1`, `fallbackFromHeardMs` below 10 seconds, the minimum delay after first dispatch, and `retry <= first`. The six-second value is the earliest eligibility on the original clock; a delayed first attempt may move the fallback later and remains late in the denominator. Python evidence/parser and UI-checker tests run independently of Android.

The exact Android candidate must compare against named 9639 and retain denominators for:

| Outcome | Required comparison | Rejection / missing proof |
| --- | --- | --- |
| Discovery | Unique full mint and source; first attempts; causal input wakes; qualified offers and final stopping reason | Any unexplained lost identity, censored row or source-clock restart rejects |
| Decision delay | Strict original-heard within 5/10 seconds, late, never, waiting and pending; CREATE/PRINT/WATCHLIST p50/p90 | 9638 was only 208/468 under ten seconds; source reduction is not recovery |
| Processing | first/retry/full/no-full/in-flight, identical-input/same-gate passes, stage/job bytes, MB/min, GC blocked time, PSS, lane election and native-sheet latency | Lower retries with worse decisions or hidden waits rejects |
| Buys | Each full mint, setup, lane, original heard, decision, FDG, ticket, call, send, confirmation and exact lot | No LIVE confirmed cohort means buy and under-ten-second fill outcomes remain unknown |
| Profit capture | Each automatic lot's fresh executable net quote, peak, moving floor, trigger, dispatch and terminal receipt; manual separate | PAPER, a token peak or a small win is not achievement |
| Net equity | Reconciled realized cash, every fee/partial/terminal leg, external flows, marked open risk, drawdown, 25–200% and >200% buckets | 2X2Nitaj plus three cost conflicts and absent LIVE outcomes remain open |
| Release evidence | Required/full XML, signer/security, previous accepted upgrade, runtime dependency, motion evidence, release gate and byte-identical accepted artifact | Any skipped/failed check rejects the installable candidate |

No risk, financial safeguard, limit, wallet, LIVE-mode, route, slippage, stop, floor, exposure or order authority is changed. The $25-to-$1,000,000 after-cost objective remains an evaluation target, not a forecast or permission to trade.

## Test-only successor after exact e80f4e88 failure

The first 9640 main commit `e80f4e8854f4a4af3257ddfe7f7e155b5352f378` failed before Android compilation in the 58-test heard-progress harness. This is retained as a failed attempt, not superseded evidence. `Aate9478DecisionWaitTest` pulsed at 5.999 seconds, thereby owning the global one-second sweep cadence, then incorrectly expected the fallback at 6.000 seconds; production correctly makes that claim eligible at the next sweep, 6.999 seconds, still strictly below ten seconds. `Aate9533HeardRetryBudgetTest` captured the first two of four equal-timestamp mints, then incorrectly assumed the remaining set was the lexical last two. A concurrent map has no lexical tie contract; the causal requirement is that the next cohort is exactly the complement and all four receive one fallback.

The successor changes only those two assertions. It does not skip a suite, change production, extend the fallback beyond ten seconds, permit a third pass or weaken full-mint coverage. Its exact parent is failed `e80f4e88`; accepted 9639 remains the behavioral/device comparison for the unchanged production tree. All Android, device, financial and growth proof remains open.

Test-only commit `9ff693b48a5c12ddbeb4589e91fdd6c1b49e3249` was also rejected before the harness because its regression receipt still named the prior production delta and test bytes. The release guard correctly requires a receipt for the exact parent, changed production set and mandatory harness. The next successor records an empty production delta relative to `9ff693b4` and hashes the current mandatory harness. It changes no assertion or production byte and does not treat either failed commit as accepted evidence.
