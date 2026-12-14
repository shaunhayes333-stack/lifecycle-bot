# AATE 5.0.9528 max-history runtime repair specification

## Named baseline and failure

- Baseline commit: `58b6f81e0a19a19652556803e2896064df620476` (5.0.9527).
- Android build run: `49350703285` — tests, signing and upgrade passed, but the
  exact runtime dependency failed; the release gate was skipped.
- Runtime run: `49350703402` — attempt 1 was cancelled during emulator capture
  after an ANR. Attempt 2 on the unchanged commit passed the functional device
  gate; this contradictory rerun is retained, not substituted for attempt 1.
- Device evidence: the seeded 4,096 closed positions generated 8,192 journal
  projections. The process reached 256/256 MB, 366 threads, 321 GCs, 132.176 s
  of blocking GC and 176.578 s waiting for GC. `MainActivity.onCreate` then
  timed out while inflating the layout.
- Attempt 2 avoided the ANR but did not establish healthy memory behavior: heap
  peaked at 100%, 677 GCs consumed 345.702 s, 15 blocking GCs consumed 30.197 s
  and the process allocated 35,437 MB before restart. Its report counted 8,361
  atomic commits, 6,964 slow journal writes, 5,007 duplicate ledger stamps,
  3,696 reconciliation-pending emissions, 389 paper-ledger/journal divergences,
  288 forensic-position divergences and 218 ledger/journal divergences.

This build is not an account-growth claim. It repairs a release-blocking runtime
defect that invalidated device evidence and could starve discovery, decisions and
exit servicing under restored history.

## Causal prediction

If historical open/close projections are durably acknowledged in small FIFO
batches, and their non-accounting fanout is paced rather than emitted as current
trades, the exact 4,096-position runtime fixture will retain every journal row
without the 9527 heap/GC/ANR failure. Normal current trades must keep their
existing journal, loss-streak and canonical-outcome behavior.

## Engineering changes

1. Historical journal production waits for durability every 32 rows. A boundary
   timeout stops the pass; the existing idempotent reconciler resumes from exact
   durable event IDs on its next pass.
2. Historical open and close uploads share one 16,384-row FIFO and hand at most
   eight rows per second to the existing uploader. Rows are delayed, not replaced.
3. Historical projections no longer increment current-session execution surfaces,
   mutate the current per-mint loss streak, or republish an old canonical receipt
   as a fresh legacy outcome.
4. Paper journal authority refresh is issued exactly once after every projected
   leg is durable, not once per restored row or incomplete batch.
5. Historical atomic receipts retain their exact counters but coalesce the
   settlement wake, authority notification and verbose forensic row to one
   complete-book publication. Current paper fills are unchanged.

No entry, sizing, risk, wallet, live-mode, stop threshold or profit-floor authority
is changed.

## Required tests and acceptance

- `ci/test_history_repair_pressure_9528.py`: 8,192/8,192 rows preserved in the
  source-backed model; journal backlog 32 versus baseline 8,192; upload handoff
  8; one complete-book authority publication versus thousands of partial rebuilds.
- `Aate9528HistoryRepairPressureTest`: Android/JVM source and constant contracts.
- Existing 8339, 8368, 8812, accounting, full historical and release checks stay
  enabled.
- Exact candidate must pass Android suite, signing, upgrade, max-history runtime,
  every screen, restart/report checks and release gate. Only that run's APK hash
  can be accepted.

## Missing proof

- No exact-candidate emulator result yet.
- No device heap/GC comparison yet.
- The unchanged 9527 attempt-2 functional pass does not verify this candidate
  and does not erase attempt 1 or the attempt-2 peak/GC/allocation evidence.
- No verified live account, discovery, latency, profit-lock or equity improvement
  follows from this source change. Those remain separate open audit items.

## N315: launch-rider green-floor ownership conflict

Named baseline remains `58b6f81e0a19a19652556803e2896064df620476`
(5.0.9527), runtime attempt 2 of `49350703402`. This is simulated PAPER
evidence, not a live result:

- Full mint `5cyeeuDUUTQviaSZi52xDaJRYJqijqz3XEJQo78Spump`, symbol ALON,
  position `PAPER:5cyeeuDUUTQviaSZi52xDaJRYJqijqz3XEJQo78Spump:90814:90`,
  entry lane SHITCOIN, setup `VOLUME_IGNITION_SCALP`.
- At 19:03:02 device time, `RunnerGrab7967` emitted
  `RUNNER_GREEN_FLOOR_8363_47PK_7PCT`. The exact sell request reached
  `DO_SELL_ENTRY`, acquired the sell lock and released it 62 ms later, but no
  `PAPER_SELL_START` followed.
- The active source explains the missing terminal: ALON was a launch rider;
  `RunnerDoctrine8584.holds8584` held every ordinary exit above its 25% lane
  stop while the peak was below 2x. The independent green-floor reason was not
  in `NEVER_HELD_8584`, so the runner doctrine overruled the already-breached
  capital-protection floor. `DEEP_CATASTROPHE_NET` later passed and the position
  booked -45.56%. Its observed off-position +353% label is retained separately
  and is not substituted for an attainable position return.

Causal change: the two existing green-floor authorities
(`RUNNER_GREEN_FLOOR` and `LIFECYCLE_GREEN_FLOOR`) now remain in the same
protective, never-held class as `STOP_FLOOR`. No threshold, arm level, lane
stop, size, exposure, live-mode or wallet behavior changes. Ordinary
`RAPID_TRAILING_STOP` remains held for a launch rider above its stop; the 2x
handoff and runner ladder are unchanged.

Regression cohort: the exact ALON peak/current pair (+47%/+7%), its lifecycle
equivalent and the ordinary rapid-trail control. Before: all three were held.
After: both breached floors pass and the rapid-trail control remains held.
This source/pure-model correction predicts an exit request reaches the normal
paper/live sell path when that existing floor breaches. It does not predict a
fill price or profitable outcome. Exact-candidate device evidence must still
prove floor -> dispatch -> receipt for each lot, plus costs, continued run,
drawdown and final reconciled cash.

## N316: retain the identity behind every replay cash conflict

Named baseline remains `58b6f81e0a19a19652556803e2896064df620476`
(5.0.9527). `EpisodeReturns9496` reported only `fillBasisConflict=N` and a
summed `conflictNetSol`. That destroyed the full mint, position, lane,
election/fill/close clocks, observed fill and return-implied denominator needed
to trace the four 9493 conflicts, including 2X2Nitaj, back to an active producer.

Causal prediction: retaining a bounded identity record will make each reproduced
conflict independently traceable while leaving the contradictory receipt outside
the train and validation payoff windows. The record is diagnostic only: it cannot
rewrite a buy, fee, sale, percentage, wallet balance or learner outcome.

Controlled cohort: one conflicting row beside one valid loss now reports the
conflicting position, full mint, lane, three clocks, observed fill, net,
percentage, implied denominator and `DENOMINATOR_CONFLICT`; the valid loss remains
the only loss in the payoff window. Twelve conflicts retain the first eight
identities, count all twelve and promote none. Missing proof remains the
independent signed entry cash, every fee and sale leg, terminal cash and exact
position receipt for each historical conflict. A mismatched entry fill is not
repaired by selecting either number.

The first host pass exposed a verifier defect: `Aate9496EpisodeReturnsTest` was
compiled but absent from the JUnit invocation, so its assertions did not run.
The runner now invokes it explicitly. The exact retained 2X2Nitaj numbers are
also exercised through `GrowthCash9528`: observed fill `0.050603087`, net
`-0.007555217`, canonical return `-14.439867629493072%`, implied denominator
`0.052321927`. The internally consistent receipt is rejected as
`CANONICAL_RETURN_MISMATCH`; it cannot enter reconciled growth accounting.
