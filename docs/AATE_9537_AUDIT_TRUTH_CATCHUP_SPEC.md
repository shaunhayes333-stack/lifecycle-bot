# AATE 5.0.9537 — exact audit truth and bounded learning catch-up

## Named baseline and rejected release evidence

Immediate baseline: `c661635d4938f8e63aaab9989ff136d81821eaa2`
(5.0.9536). Build run `49412170533` is rejected. Its required-suite artifact
`16823311385` (`sha256:07cd3943a9a9011a2d4c253bd80ac402bd78cf4c11af72dcd7fb75f31c206429`)
contained 6,066 tests and one failure. Its full-suite artifact `16824985979`
(`sha256:26e92dd997a83b95b1b4d4d98373d258d271e8c58d09c69304ea999992cab442`)
contained 13,403 tests and three failures, with no errors or skipped tests.
The failures were stale source contracts, not financial results:

1. `GoldenTapeRegressionTest.V5_0_7343_a_finished_trade_is_scored_once`
   expected nine journal-revision invalidations after 9536 deliberately added a
   tenth, post-transaction invalidation for one durable historical batch.
2. `Aate6659CryptoRoundTripReconciliationTest` expected the pre-9536
   single-line `ensureOpenProjection6659(position:` signature and did not
   recognize the optional bounded historical batch.
3. `Aate7516HistoryRepairDurableReuseTest` required row-level
   `TradeHistoryStore.recordTrade`, the exact 8,192-transaction bottleneck 9536
   replaced with `recordHistoricalRepairBatch9536`.

`Aate9536HistoricalRepairBatchTest` passed all three methods in the full suite,
but the required selector omitted that class and the two stale contract
classes. Upgrade, runtime dependency, accepted release gate and accepted APK
were therefore skipped. Artifact `16825260686` is explicitly
`AATE_v5.0.9536_UNVERIFIED_TESTS_FAILED`; it is not installable.

Runtime run `49412170686`, artifact `16820795920` independently proves the
9536 accounting mechanism: 8,192 maximum-history
events were restored and accounting became current inside the unchanged
120-second witness. It does not rescue the failed build or prove growth.
The same capture contains adverse evidence that must remain visible:

- strict original-clock latency: 545 applicable observations, 320 passed,
  224 failed, 199 late, 25 waiting and one pending;
- PAPER: 43 closes, five wins, 38 losses, `-0.5528 SOL`, profit factor `0.10`;
- chronological replay: train `-0.145122 SOL`, validation `-0.302708 SOL`;
- zero verified LIVE fills or closes;
- heap peak 82%, PSS 561 MB, 668 GCs / 309 seconds and 16 blocking GCs /
  38.8 seconds;
- 1,702 durable finalized outcomes still reported as
  `BUS_PUBLISH_FAILED` after restart because one 128-row repair pass was
  followed by a 30-second sleep;
- runner `H1tScszzZ3Jj7XdFeHYmQUEcFsk2r8CnJtG8qdcSpump` (Edward), PAPER position
  `PAPER:H1tScszzZ3Jj7XdFeHYmQUEcFsk2r8CnJtG8qdcSpump:90358:89`, EXPRESS /
  `VOLUME_IGNITION_SCALP`, was heard about 12.74 seconds before decision and
  entered about 188.4 seconds after first sight at `+315.92%`; the later
  observed peak was `+494%`, but reconciled terminal return was `-36.59%`.
  The diagnostic nevertheless called a held-at-peak bit `CAPTURED` without a
  terminal cash receipt.

## One combined engineering change

The stale tests are updated to the actual 9536 contract. The revision-count
assertion remains structural: `Aate9536HistoricalRepairBatchTest` independently
pins that the new invalidation occurs only after the SQLite commit. No expected
trade payoff, financial threshold or safety result changes. All four affected
contract classes and the new 9537 class are added to the required Android
selector so this omission cannot recur.

`RunnerFunnel8535` introduces `HELD_UNVERIFIED`. A forward-label held bit may
retain its observed peak and hindsight scenario, but cannot be called captured
without an exact position, terminal economic event, proceeds and reconciled
after-cost cash. `CAPTURED` is reserved for a future exact receipt join. This is
diagnostic truth only and has no entry, exit, learning, sizing or order
authority.

`IndependentReconcilerScheduler6431` retains the original 128-row and
2.5-second limit per repair call. A full-sized result is explicit evidence that
the row ceiling ended the pass, so the same IO owner may run at most eight
passes separated by a suspending 250 ms pause. The full reconciler callback
still executes once per outer cycle. Exact pass, repaired-row, burst and yield
counters are printed. For the measured 1,702-row backlog, the deterministic
model requires 14 passes in two bounded bursts, never more than 1,024 rows in a
burst. This repairs durable learning delivery; it does not alter a trade or
replay an economic event.

## Causal predictions and rollback conditions

- Required and full Android suites compile and retain all 9536 transaction
  semantics. Any missing selector, test failure or changed financial golden
  result rejects the candidate.
- The exact runtime finalized-bus backlog converges instead of decreasing by
  only 128 per 30-second cycle. Duplicate publication, a nondecreasing backlog,
  scheduler starvation, screen failure, restart failure, higher blocking work
  or an accounting divergence rejects the mechanism.
- No runner is reported as captured from a held flag. Exact realized winners
  remain independently reported from canonical receipts. Loss of any runner
  trace, peak observation or receipt rejects the diagnostic change.
- Strict-under-ten timing, PAPER losses, zero LIVE evidence, GC/PSS and all
  unresolved cost conflicts remain failures until the exact successor capture
  measures otherwise. They are not inferred from these source changes.

## Seven outcomes and missing proof

| Outcome | Causal prediction | Required candidate proof |
|---|---|---|
| Discovery | No scanner or source filter change | Same full-mint/source episodes with censored, unanswered and duplicate cases retained. |
| Qualified offers / confirmed buys | No lane, V3/V4, FDG, sizing, wallet or sender authority change | Exact mint/lane/setup/attempt joins and zero lost prior controls; LIVE results remain unknown without receipts. |
| Heard-to-decision | No direct timing change | Every original-clock observation, including late, waiting, never and pending; strict `<10 s` must be 100%. |
| Decision-to-call/send/confirmation | No execution change | Exact attempt clocks and signatures, with unfilled and unknown cases retained. |
| Processing / GC | Bounded catch-up replaces 128 rows per outer sleep with at most eight yielding passes | Runtime pass/row/burst/yield counters, backlog before/after, allocation, GC, heap, PSS, ANR, screens and restart. |
| Automatic profit capture | Runner diagnostics stop promoting held peaks into achieved gains; stop/floor code is unchanged | Per exact lot: fresh executable net quote, peak, moving floor, trigger, dispatch, partials and terminal receipt. Manual/mixed sales separate. |
| Reconciled net equity | Delivered outcomes may reach learners sooner; no payoff claim follows | Same-currency cash plus verified open risk, costs, external flows and drawdown. Four conflicts including 2X2Nitaj remain unresolved. |

No risk, exposure, capital, route, slippage, safety, stop, profit-floor, live-mode,
wallet or order limit changes. No 25–200% automatic winner, larger captured
runner, positive after-cost account growth or progress toward 40,000x is claimed
from source, replay, PAPER output, an observed peak or a successful build.
