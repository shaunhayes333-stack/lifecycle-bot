# 9304: preserve pending accounting reconciliation

## Runtime evidence and limits

The Runtime Smoke Test for commit `6d05ca21f5143b974432b2d93e30b274acd4461d`
([run 47659946265](https://github.com/shaunhayes333-stack/lifecycle-bot/actions/runs/47659946265))
compiled and ran the application, but failed the current execution-spine witness.
At **2026-12-06 14:31:48.140 UTC**, the witness for window
`1796567354388` completed after **153,628 ms** with
`CASH_DELTA|BASIS_DELTA|REALIZED_DELTA|QUANTITY_DELTA`.

Its completed accounting snapshot reported `accountingStatus=RECONCILED`, zero
cash/basis/realized/quantity deltas and no incomplete receipts. It also reported
`accountingCurrent=false` and `forensicReconciled=false`. Those are not equivalent
to a current reconciled account: the witness correctly failed after its existing
bounded wait. A newer durable paper receipt had landed approximately 650 ms
before the failed observation, while the completed snapshot described the
previous accounting state.

The two producer defects below are independently reproducible. The available
runtime receipt does **not** establish that either defect was the sole cause of
this failed window. Projection latency, revision changes during reads, and GC
pressure remain relevant. Passing the deterministic tests is not evidence of
improved live execution or profitability.

## Defect 1: the fourth pass consumed work it could not execute

`ForensicReconciliation6635.reconcile6635` allowed four synchronous passes.
`ReconciliationPublication8372.finish` correctly requested a follow-up if the
state key changed while a pass was running. However, the loop consumed that
pending flag at the end of pass four and then exited at its loop limit.

The pre-fix reproduction used the exact production loop and publication class,
with four forced revision changes. It ended with four passes, no completed key,
no active owner and no pending request. Only another external request performed
the fifth pass and settled the latest revision.

`ReconciliationPassRunner9304` retains the four-pass caller budget. When an
observed pending request reaches that limit, it transfers the request to one
delayed, coalesced continuation. The same four-change reproduction now leaves
one queued task after pass four; that task settles the latest revision on pass
five without another external request.

## Defect 2: owner release hid a failed claim

A caller could fail to acquire a publication lease and then read `isBusy()`
after the previous owner had released it. The old code returned `false` in that
interleaving, dropping the caller's request even if the completed key still
described an older revision.

The deterministic reproduction holds the old owner's lease, rejects a claim
for a newer revision, then completes the owner using its previously sampled
key before the busy-state read. The old result is no pending request despite
the requested revision remaining unpublished.

`needsFollowUpAfterFailedClaim9304` now compares the requested key with the
completed key. If the requested key was completed by the departing owner, the
caller can reuse it. Otherwise, the runner retains the request: an active owner
consumes it, or the caller performs a fresh pass after the owner has released.
An unknown key cannot prove reuse and receives a real pass.

## Bounds and accounting semantics

- Each synchronous invocation and each continuation performs at most **four
  passes**. No lock is held by the runner across replay or reconciliation.
- Continuations use one worker with a **250 ms delay** and the existing
  `CoalescedJournalWork8077` mechanism: one scheduled/running task and one
  coalesced pending request, without a growing queue of replay objects.
- A continuation obtains a fresh replay. The caller's precomputed replay is
  used only for its first synchronous pass.
- An unchanged incomplete or divergent pass creates no automatic retry. A
  continuation requires an observed pending request, such as a revision change
  or competing caller; persistent disagreement is never converted to success.
- A synchronous exception still propagates. A pending revision change produced
  while its lease is released is preserved; an unchanged exception does not
  retry itself. Asynchronous failures are counted and logged. A rejected
  enqueue restores the pending request for a later legitimate caller without
  immediately retrying the scheduler.
- Explicit reset invalidates queued continuations with an epoch fence. Normal
  bot stop/start does not discard accounting work for the persistent account.
  The reset fence concerns queued work; it does not cancel an already executing
  reconciliation or substitute for quiescing a concurrent account reset.
- Publication still requires the same coherent, unchanged state key. All
  current-accounting, receipt-completeness and conservation checks remain in
  force. **The acceptance window, retry deadlines and pass/fail requirements
  are unchanged.**

## Validation

The focused Kotlin/JVM run passed **26 tests**: 14 new continuation/ownership
tests and 12 existing publication/replay-memo tests. The new cases cover the
fourth-pass revision change, bounded subsequent batches, queue coalescing,
unchanged/coherent reuse, incomplete state without spinning, competing owners,
the failed-claim release race, unknown keys, synchronous/asynchronous errors,
scheduler rejection and queued reset fencing. Tests use the actual production
runner, publication class and coalescing helper.

The new-dead-code and oversized-method guards and whitespace validation also
passed. Full Android build and exact-commit runtime acceptance remain separate
release gates; the local JVM tests do not replace them.

Changed production files:

- `engine/truth/ForensicReconciliation6635.kt`
- `engine/truth/RevisionedReplayMemo8372.kt`
- `engine/truth/ReconciliationPassRunner9304.kt`

Permanent regression coverage:
`Aate9304ReconciliationContinuationTest.kt`.
