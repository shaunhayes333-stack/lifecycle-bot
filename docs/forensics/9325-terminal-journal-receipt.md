# 9325 terminal journal receipt preservation

## Reproduced source defect

The terminal LIVE path in `Executor.liveSellInScope7314` handed an applied
`CanonicalPartialReceipt8527.Capture8527` to finalization, then discarded its exact
quantity and cost witness when constructing the fallback `Trade`. The fallback
defaulted original/consumed raw units to zero, token scale to unknown, sold cost
and gross proceeds to zero, and took the exit lane from the mutable native
projection. A real terminal sale after partials could therefore retain its legacy
floating-point amounts while losing its usable typed receipt.

The supplied private bank, SHA-256
`41e5f8834cc21381ed7ff2e8a5e8fdd4a2fb71926fb6271f95302fb585517ff5`,
contains this shape. Private token IDs, amounts and raw rows remain in the private
analysis. The regression fixture below is synthetic. The journal writer's existing
typed projection is synchronous; this repair does not assert an unproved race
between the two writers.

## Change

`LiveTerminalJournal9325.create` replaces the old constructor at the same call
site. It receives the exact per-invocation capture and preserves the original
fallback if no matching applied terminal transition exists. When one exists, it
requires the LIVE mode, exact mint/position/signature-derived operation identity,
terminal canonical lifecycle, original raw quantity and scale, same entry clock,
and consistent slice proceeds/cost/fees. The captured canonical transition now
also exposes its immutable proceeds and fee deltas; its private constructor and
existing producer remain the only way to create it.

The resulting row retains original raw units, consumed raw units, zero remainder,
original canonical owner/entry context, final-slice cost and proceeds, and the
existing chain economic identity. The terminal slice is never confused with the
whole position. Raw units are never inferred from UI quantities. A later BUY of
the same mint cannot overwrite this row through the legacy mint registry.

The existing fee handoff is preserved: the helper retains the supplied sell fee,
and `Executor.recordTrade` adds the separately assessed performance fee once.
Copying the receipt's already net P&L into that handoff would charge it twice, so
the helper derives the slice gross return from its witnessed cost/proceeds and
leaves that existing one-time deduction in its owner. Whole-position learning
continues to include every partial and all fees in `WholePositionEconomics7835`.

No order, quantity authorization, exit trigger, fee rate, learning threshold,
legacy row, accounting mutation or strategy policy changes. An already malformed
historical row is not silently upgraded without its exact receipt.

## Validation

`Aate9325TerminalJournalReceiptTest` contains 16 methods. They cover a synthetic
two-partial/final ladder, original ownership and clock after native promotion,
raw units beyond Double precision, stale native cost/quantity, unknown entry
price with independently known quantities, exact signature/lot/mode, partial and
invalid transitions, cash consistency, real zero proceeds, later same-mint BUY,
stable duplicate identity, one-time fees, and the actual Executor call-site
handoff.

The host test compiled the actual helper, full applied-receipt source, full legacy
BUY registry, whole-position economics, amount types and fill-lot ledger. It used
exact extracted production Position/Trade/canonical Position/chain-key bodies;
Android preferences and logging were adapted, and unused canonical lookup
boundaries fail explicitly. All 16 methods passed. Substituting the exact 9324
terminal constructor into the same test seam reproduced six failures, retaining
ten controls. Only the wall clock was replaced by the supplied fixture clock in
that extraction. This is a causal producer-block test, not full Executor or
Android execution.

The unchanged oversized-method gate passed: 19 current oversized methods checked
against 20 pinned. The constructor extraction reduces the LIVE sell method, and
the mint-registry handoff does not raise its owner's pinned token budget.

Exact successor Android compilation/regression, restart/durable journal replay,
installed-phone behavior and funded economics remain separate acceptance
requirements. This receipt repair alone does not demonstrate profitable trades
or complete historical reconstruction.
