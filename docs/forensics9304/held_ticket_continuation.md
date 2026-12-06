# Held ticket continuation in 5.0.9304

## Reproduced source defects

Two deterministic control-flow reproductions against the predecessor source established missing continuation. These are source regressions; the supplied 9301 per-mint records do not establish that either defect caused a particular missed fill.

1. A route, mutex or busy-lease hold received its first 2.5-second guard. A temporary price or token-state refusal restored its armed count, but only safety-proof holds scheduled another guard. A valid price arriving later could leave the same sealed attempt waiting with only its 90-second expiry task remaining. An additional route event resumed the attempt in the control case.
2. Native CORE reached `Executor.v3Buy` with an exact sealed intent. Unlike the other native wrappers, `v3Buy` neither registered a resume callback before `liveBuy` nor sent a false live-open result through `unexecutedTicket7948`. A controlled `MUTEX_BUSY_DEFERRED` therefore returned without a hold or terminal accounting. The wrapper still correctly consumed the sealed size and suppressed learning on that failed open.

The CORE reproduction executes the production `v3Buy`, `namedUnexecuted8252` and `unexecutedTicket7948` method bodies verbatim with controlled economic and network boundaries, together with production `TicketRetry8327` and `TicketCause8330`. It is not a chain replay, a test fill, or evidence of profitability.

## Continuation and ownership

`scheduleGuard` now maintains one chain per exact `Hold8327` for the causes already eligible for a guard. Its successor depends on hold identity and expiry. It does not depend on the armed entry that dispatch deliberately removes before the queued runtime check can restore it. A superseded or terminal hold stops its queued successor. Reserve-observation waits remain excluded: their account evidence must arrive through the existing reserve event.

`v3Buy` returns its existing opened result. Only its validated LIVE branch registers the exact lane, mint and attempt before calling `liveBuy`. The callback re-enters the same wrapper with its sealed size and attempt. A false LIVE result now enters the established held-or-terminal accounting path; PAPER cleanup and success-only learning retain their existing behavior. All four production callers ignore the method result. The three older bridge callers omit the attempt ID and remain rejected by exact-intent validation.

An exact signed-unresolved transaction owns its pending intent and reservation. A deterministic signature-after-hold case exposed that the retry terminal path lacked the ownership check already present in the executor's false-open accounting. `terminal8327` now retires only retry bookkeeping for that exact unresolved attempt. It neither records an unexecuted terminal nor releases the reservation or marks the pending entry failed. A different attempt's signature does not receive this exemption. Confirmed-but-unbooked attempts still cannot be submitted again.

Each callback captures its registering runtime generation and exact ticket mode. Before invoking the wrapper, the dispatcher requires that generation to remain RUNNING and the mode to match the current mode authority. `isLiveGeneration` means an active runtime generation, not LIVE trading mode. The existing supported-ticket-mode check is unchanged. All four current production registrants register from their LIVE branches. Stop, restart and mode changes therefore retire stale queued callbacks; a signed-unresolved owner still retains its economic ownership when this lifecycle fence retires retries.

The synchronous resumed wrapper also carries that same context through preflight. Immediately before acquiring the live buy lease, `liveBuyGeneration9304` rechecks it and returns the captured generation; a delayed call cannot relabel itself with a later Start's generation. `buySend8085` repeats the lifecycle check after its final Jupiter route and sellability checks, while the transaction is still unsigned. The common `SolanaWallet.signTracked8085` boundary checks resumed BUY work again after duplicate resolution and immediately before signing. Both normal and Ultra sends use that method, covering Jupiter, PumpPortal/local Pump and PumpSwap, local DBC and Raydium without applying a new fence to SELL or ordinary calls outside a resume scope.

Cancellation uses the existing revalidation path. DBC propagates this cancellation instead of swallowing it as a route miss. Pump and Raydium preserve an earlier submitted signature if a later unsigned step is cancelled. Before unsigned cancellation cleanup, the outer catch also adopts any exact-attempt unresolved signature already in the ledger, so existing liability remains with reconciliation. The scoped context is restored in `finally`, including nested scopes and thrown wrappers. This check does not claim an atomic stop of a transaction already signed or dispatched; after signature creation, its ledger and reconciliation remain responsible for the result.

## Limits retained

- Four holds and 90 seconds from the first hold remain the retry limits.
- Guard-level price or missing-state refusals do not consume a wrapper attempt.
- The existing 5% resume drift limit, current safety proof, exact ticket, active candidate intent and position/signature checks remain binding.
- Terminal `BUY_LEASE_BACKOFF_ENDS_TICKET_8545` does not become retryable.
- Route, wallet mutex, lease, execution economics, quote and signing checks remain in `liveBuy`.
- Successful learning still requires the wrapper's existing opened result. A pending signature is not counted as a new completed fill by this repair.

## Regression coverage

`Aate9304TicketRetryContinuityTest` drives the actual production scheduler and dispatcher with a deterministic scheduled executor. It covers asynchronous arm consumption, repeated price and missing-state refusals, recovery without another external event, bounded hold consumption, superseded chains, expiry, reserve exclusions, terminal backoff, signed and confirmed duplicate prevention, exact signed ownership, another attempt's signature, Stop/restart/mode changes, a signature produced during a resumed call, and context restoration after nested or thrown wrappers. Caller-wiring assertions bind those behaviors to the actual CORE wrapper and lease/send boundaries.

The local composed-wrapper checks additionally exercise exact sealed sizing and attempt reuse, successful learning once, failed-open learning suppression, invalid mint/mode/FDG/hard-reason/verdict inputs, absent attempt, missing wallet, PAPER behavior, and signed liability arriving before or during a retry. Local boundary simulations complement the complete Android/Gradle regression and release checks; they do not establish phone installation, a restored fill rate or profitable live trading.
