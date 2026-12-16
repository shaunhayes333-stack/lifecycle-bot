# AATE 5.0.9536 — bounded historical journal transactions

## Named baseline and failed evidence

Immediate baseline: `13605bde4e4be13154802b40bb8d9238367efc0a`
(5.0.9535). Runtime run `49402885345`, job `152057200132`, artifact
`16817376181` (`sha256:b66f4406333600109a7a35e53c2d769fbb084bdfdc21b118ca2631b1b7fb5969`)
failed the unchanged 120-second execution-spine witness. The exact annotation
reported `canonicalEconomicEvents=6256`, `committed=6255`, one open event
`seed_sell_2135` / `persisted-position-2135`, ledger cash `12.161408` versus
journal cash `11.760000`, and ledger realised `0.409600` versus journal zero.
It named `NO_COMPLETED_PASSING_CURRENT_WINDOW` and refused cash, basis,
realised and quantity currentness. Android build, unit suites, signing and
upgrade passed; release acceptance did not. No 9535 APK is installable.

The sequence is causal: the 4,096 restored BUY projections were durable and
only about 2,160 of 4,096 SELL projections had committed when the fixed witness
sampled the account. `repairCryptoHistory6659` submitted each restored leg as
its own SQLite transaction. The 9533 completion fence correctly prevented
orphan reconstruction after a failed batch, but it could not make 8,192
individual transactions finish inside the acceptance window. This is a moving
half-account, not evidence of missing wallet cash.

The same source review found a separate durable-retry defect. A historical SELL
stamps the ledger before its asynchronous journal write. If that write fails or
the process stops before SQLite commits, the old duplicate-ledger branch
returned without checking journal durability. Every retry then skipped that
SELL permanently.

## Engineering change and causal prediction

`CanonicalPaperTransaction6486` keeps the existing 32-row bound, exact FIFO
order, immutable event identities and 60-second internal fail-closed boundary.
It now hands each bounded unit to
`TradeHistoryStore.recordHistoricalRepairBatch9536`. The store validates every
row and existing ledger stamp, writes the batch in one SQLite transaction, and
only after commit updates durable IDs, atomic journal stamps, the in-memory
journal, lifetime statistics and deferred hive upload. A failed transaction
commits no subset and returns false, so reconciliation still exits before
orphan repair or publication.

The causal prediction is 256 bounded transactions for the 8,192-row fixture
instead of 8,192 transactions, with peak pending rows unchanged at 32 and no
lost or reordered event. This is a source/model prediction pending the exact
Android runtime. It does not extend the witness, increase a queue, discard
history or relax accounting.

The SELL duplicate branch now retires a ledger-stamped row only when its exact
journal event is durable. An undurable exact receipt is resubmitted through the
same bounded transaction and remains idempotent.

## Controlled verification and acceptance

- `Aate9536HistoricalRepairBatchTest` pins transaction ordering, ledger-before-
  journal protection, durable-only retry retirement, all 8,192 rows, peak batch
  32 and 256 transactions.
- `Aate9528HistoryRepairPressureTest`, `Aate9533HistoryRepairCompletionTest`,
  `Aate8339SmokeTest` and `ci/test_history_repair_pressure_9528.py` retain the
  previous complete-cohort, no-current-fanout and no-orphan-on-prefix controls.
- The complete parent controls, 144 economics cases, historical expected flips,
  Android required and historical XML suites, signing, predecessor upgrade,
  runtime screen/restart checks and release gate remain mandatory.
- Exact runtime acceptance requires all 8,192 economic events durable, zero
  in-flight event, reconciled/current cash, basis, realised and raw quantity in
  the unchanged 120-second window. A source pass or green Android build alone
  cannot satisfy this.

## Seven outcomes and unresolved proof

| Outcome | Expected effect | Required proof |
|---|---|---|
| Discovery | None | Same full-mint/source episodes; missing and censored retained. |
| Qualified offers / buys | None | Same lane, setup, FDG and fill identities; no new order authority. |
| Decision delay | Indirectly less startup I/O contention only | Original heard clocks and all late/never rows on the exact device. |
| Call/send/confirmation | None | Exact attempt receipts; no unfilled case removed. |
| Processing / GC | 8,192 to 256 SQLite transactions for the controlled fixture | Device duration, heap, PSS, GC, queue age, screens and restart. |
| Automatic profit capture | None | Fresh net quote through peak, moving floor, trigger, dispatch and exact lot receipt; manual sales separate. |
| Reconciled net equity | Correct complete historical account before publication | Same-currency liquid cash plus verified open risk, fees, external flows and drawdown. Four cost conflicts, including 2X2Nitaj, remain unresolved. |

No threshold, safety rule, risk/size/capital limit, wallet operation, live-mode
state, sender, route, stop, fluid floor, runner reserve or trading authority is
changed. There is no claim of a 25–200% automatic winner, larger runner,
positive after-cost equity or progress to 40,000x until independent receipts
show it.
