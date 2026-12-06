# 9311 — preserve an armed event's original dispatch window

Source base: `ac936754eec89060e7960e0cbff263e8549ccaf2` (5.0.9310).
Owner evidence: the 7 December 2026 04:39 Brisbane report is **5.0.9309**.
It records two launch-rule events without an admission verdict inside their own 25-second windows.
It also records long complete pipeline passes and 58% cumulative blocking GC. These facts do not identify a
particular missing event's complete causal path; this repair does not label every missed verdict a slot failure.

## Reproduced scheduling defect

`BotService.fastLaneEvaluate7277` gave every request a fresh five-second scheduling deadline, then capped the first
slot wait at three seconds. `FastLaneRetry9054` already has a bounded suspended wait, three slots reserved for armed
events and exact validity callbacks, but the caller stopped that wait while the source event could still be valid.
The three-second caller limit originates in commit `1c8759a3a`, build9054. The later reserved-slot implementation did
not remove that earlier caller deadline.

The controlled regression holds all available slots until four seconds after dispatch. Under the old first-wait
budget, the event is dropped at three seconds. With the same 25-second source window and the repaired caller budget,
the existing waiter obtains a slot when it returns at four seconds. It returns the same permit afterward. This is a
before/after owner-boundary test, not a claim that a real token would then pass safety, buy, or make a profit.

## Integrated repair

The caller captures each named event's **remaining original window once**. Launch-rule events retain their source
event lag and monotonic elapsed clock. Base breakouts and launch-age events retain their existing event identity and
expiry; runner picks use their original pick timestamp instead of a newly calculated wall-clock bucket. Every wait
still checks the live runtime, token presence and current event identity. Replacing or expiring the signal ends it.

The runner producer also carries its immutable `Pick9230` object, including its original price and clock, through the
dispatch callback. Review found that passing only `(mint, price)` and looking up the current pick's key at receipt
could attach a delayed P1 callback's price to a replacement P2's key and fresh window. That identity loss belongs to
the existing N12 investigation. The repaired `dispatchKey9311` requires the exact originating object to remain
current and unexpired. Each pick also carries a unique process-local producer identity in its dispatch key, alongside
its original timestamp. The active-key and remaining-window readers compare that identity throughout the bounded
wait, so even a same-timestamp replacement after dispatch cannot inherit the queued callback or its slot claim.
BotService rechecks that identity after queueing and config loading, immediately before protected intake, and again
before fast-lane scheduling. A valid same-pick callback retains its existing price fallback and remaining window.

The first slot wait uses that existing source deadline. A late callback or retry cannot renew it. Ordinary events
retain their five-second request and three-second first-wait budgets. Queue capacities, the armed reserve, chain
answer limits, per-mint cycle leases, all admission rules and the final execution gates remain with their existing
owners. A completed full pass can still take too long; this repair does not assert that the five-second decision
target is met.

`FastLaneWindow9311` contains only scheduling arithmetic. The existing `FastLaneRetry9054` accepts an injected clock
and suspended pause for deterministic tests; its production defaults remain `System.nanoTime()` and coroutine delay.
There is no extra worker pool, decision authority, price fallback or late-fire permission.

## Verification

The focused suite has **ten passing armed-window tests**: the reproduced three-second drop/four-second recovery; no deadline renewal
after a delayed callback; no permit consumed after expiry; runtime/event invalidation; unchanged ordinary-event
budgets; exact base/age event identity; delayed P1 versus replacement P2 (including equal-clock replacements);
same-timestamp replacement while P1 is already suspended in the actual bounded waiter;
same-pick price/identity retention and original expiry; and the BotService wiring to the original event clock and
producer-owned runner pick. The three existing `Aate9234RunnerPickDecidedNowTest` cases also pass, for **13 tests**
in the focused run. Their callback wiring expectations were updated to the immutable pick payload.
The new after-dispatch regression was also run against the retained timestamp-only identity methods: P1 took the
newly available permit after same-timestamp P2 replacement, so the regression failed as expected. With the
producer-issued identity, P1 takes no permit and releases its suspended-wait claim; P2 can use its own still-valid
window without renewing the original deadline.
The harness compiles complete production scheduling arithmetic, bounded waiter and decision-cycle queue, plus the
verbatim base/age remaining-window methods and runner pick/identity/window methods with explicit data boundaries.
The runner record-arming and test-state boundaries are controlled; the immutable pick and comparison/window methods
are production source. It does not replace Android compile,
the existing 9054/9209/9302 scheduling regressions or the complete historical suite.

Next operational proof is a full opportunity-ID trace through dispatch, slot, per-mint lease, first lane verdict,
ticket, send and confirmation under the owner's real workload. An expired, rejected or unpriced event must retain
its actual reason. No missing first verdict becomes an assumed profitable order.
