# 9323 — retain the validated journal frame's actual revision

## Observed failure and source cause

The exact 9321 runtime run `47805180002`, commit
`34f9a630dce637aafaecc138e29413ca017b714b`, failed its original execution witness
with `forensicCurrent=false`. Its retained completed accounting sample had zero
cash/basis/realized/quantity deltas, so those values did not prove the current
account. The observer correctly refused that stale sample.

A concrete source defect was reproduced in `JournalEconomicReplay6619.replay`:
it read the journal revision **before** waiting for
`TradeHistoryStore.getAllValidTradesSnapshot`. The validated-row owner can capture
a newer revision after that wait. The resulting replay then contained the newer
rows but carried the older revision. Its publication fence could not cache that
already-computed result, forcing another complete history walk. The runtime
artifact does not contain the per-pass clocks needed to establish this as the
sole cause of that run's stale-proof failure.

## Repair

`TradeHistoryStore` now returns the exact revision and bounded rows from the same
existing `ValidRowsMemo7346` frame. The underlying validation, captured ceiling,
shared build lock, newest-first ordering and 20,000-row replay limit are
preserved. Existing list-only callers retain their API and behavior.

The replay stamps and caches the revision returned with those actual rows.
A journal mutation after capture still prevents memo publication. An unavailable
row read carries unknown revision `-1`, so it cannot manufacture a current empty
history. No accounting arithmetic, tolerance, receipt admission, forensic
currentness test or acceptance observer was relaxed.

## Deterministic evidence

The host witness compiled the complete production `replay()` implementation,
its actual economic, result and memo helpers, and the actual validated-frame
methods. Android/configuration/telemetry and already-validated row transformation
were explicit controlled boundaries; this was not an Android integration run.

| Case | Frozen 9321 | Repaired 9322 |
| --- | --- | --- |
| Revision advances before rows are captured | Two rows from revision 101 labeled 100; result cannot be cached | Same two rows labeled 101; exact result reused on unchanged read |
| Revision advances after row capture | Captured revision 100 remains uncached while journal is 101 | Same rejection retained |
| Row source is unavailable | Empty fallback labeled current revision 101 | Unknown revision `-1`; no reusable memo |

Four new `Aate9322JournalRevisionFrameTest` methods passed against the real frame
owner in the host witness. Three retained historical source-guard methods retain
their names and now require the exact frame contract: the 8358 reconciliation
hook, 6619 replay authority, and 7343 unchanged-answer guard. Earlier 9321 failure
repairs separately reproduce and fix the two retained historical methods for
FDG return extraction and carried-mark source clocks. The pre-8395 sealed-return
fixture is byte-identical, and mutations removing the sealed-cost guard or
replacing the held mark's source clock are both rejected.

## Related partial-receipt replay evidence

The same complete replay owner independently exercised the strict
`JournalReceiptIdentity9322` decoder from the companion persistence repair.
A BUY, two distinct partials and a terminal SELL reproduced the observed
zero-index shortfall. Restoring the two exact receipt indices recovered
**0.250946 SOL cash and 0.002207 SOL realized**, matching the runtime's named
skipped economics. Both partials and the terminal were applied; final basis and
remaining quantity were zero. A partial-only fixture retained the exact
remaining basis and raw quantity. Repeating the same economic event remained
rejected and never added its money twice. Only identity fields changed.

This is a deterministic reproduction of the named money discrepancy, not a
claim that a new installed phone run has reconciled. Exact successor compilation,
required/full Android tests, signed upgrade and runtime acceptance remain open
until their own receipts are available. Phone GC, latency and profitable-trade
acceptance remain separate open audit requirements.
