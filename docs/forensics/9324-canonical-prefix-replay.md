# 9324 — replay exact carried positions before retained receipts

This is the canonical replay consumer portion of N66. Source parent:
`7b8a2a430eab9afa25577add088fc6ac3dd3a87f`. The durable checkpoint owner and
canonical/quantity restoration consumers have separate evidence. The 9323
restart evidence is retained in `seed58-fixture-receipt-join.json`: the original
`persisted-position-58` has a valid BUY/terminal SELL pair, while the restarted
process exposes an unexpected mint-only carry with 2,000,000,000 raw units.
No source-only control establishes that the successor runtime is accepted.

## Canonical replay ownership

The public replay takes one `EconomicEventSchema6464.replayFrame9324()` containing
the version, retained events, total monetary carry, exact carried lots and
provenance state. The internal fold receives that same immutable frame.
Before the retained suffix is applied, exact paper lots seed position quantity,
position mint, remaining position basis and tracked mint quantity. Prefix cash,
realized P&L, fees and global basis are already included in the total carry and
are applied once. Original prefix receipts are not replayed a second time.

A retained SELL with a known position uses the existing exact-mint, oversell,
terminal-dust and receipt-duplication rules. A valid typed money receipt without
a matching position retains its cash, global basis, realized P&L and fee
effects, while leaving unidentified per-mint quantity/basis unresolved. It
cannot consume another carried or re-entered position. The result explicitly
reports incomplete provenance and the count/first identity of unattributed
sells; it cannot claim a complete inventory merely because totals match.

Snapshot and parity expose `provenanceComplete9324`, `provenanceReason9324` and
`unattributedSells9324`. Incomplete provenance cannot migrate the ledger, trigger
the historical carry correction or emit converged parity. The raw parity stays
available so existing numeric divergence hard stops retain their inputs.
Only the two positive canonical-supersede predicates, in
`JournalEconomicReplay6619` and `ForensicReconciliation6635`, additionally require
complete provenance. Their numerical tolerances and all other predicates are
unchanged. Existing status tokens remain, followed by explicit provenance.

## Actual-owner controls

The host harness compiles the full production `CanonicalPaperReplay6464`, the
actual event/frame DTOs and actual `CarryLot9324.fromEvents`. Storage/input
capture, ledger values, canonical inventory/quarantine and telemetry are
explicit deterministic host boundaries. Durable checkpoint and Android restart
acceptance belong to their separate owner tests.

| Control | Frozen 9323 | Repaired |
| --- | --- | --- |
| Terminal suffix closes one of two same-mint prefix lots | Refuses the valid close: cash 7, basis 3 | Cash 8.19, basis 2; second position preserved |
| Capture of replay inputs | Three independent reads | One frame capture; zero split reads |
| Unmatched legacy SELL | Credits the receipt and invents empty attributed inventory | Same cash 10.19, realized 0.2, fee 0.01; raw quantity 100 retained, provenance incomplete |
| Unknown ownership with all scalar deltas zero | Emits converged parity and allows migration | Explicit unavailable provenance; migration refused |
| Stale correction with incomplete carry | Attempts a carry correction | No correction; raw cash delta remains visible |

Ten new methods in `Aate9324CanonicalPrefixReplayTest` cover the actual fold,
including prefix partial plus suffix final, cash/basis/fees exactly once,
same-mint re-entry, unmatched legacy SELL, two carried positions, duplicate
delivery, wrong mint, the unchanged terminal-dust/oversell boundaries,
unavailable frames and positive-proof guards. Three retained
`Aate7474ExactPositionOpenCostParityTest` methods also pass: **13/13 total**.
No historical method or assertion was removed.

Receipts:
`/workspace/scratch/c04b7a8d4539/canonical-prefix9324/frozen/receipt.json` and
`/workspace/scratch/c04b7a8d4539/canonical-prefix9324/repaired/receipt.json`.
The companion JSON records source hashes and the captured DTO/helper hashes.
Exact successor required/full Android, signed upgrade and restart/current
accounting acceptance remain open.

## Retained source assertions and prepared artifact acceptance

The separate retained source-only selection passes **34/34 methods**, including
canonical supersede policy, revision/race handling, quarantine, main-thread
status preservation and seven GoldenTape contracts. Original class/method
identities and complete selected assertion bodies were preserved. No literal
assertion repair or further production change was needed. Four mixed
behavior/source methods concerning unchanged orphan, learning and exit helpers
are explicitly outside this selection and are not counted as executed. The
companion JSON embeds the complete receipt, including each method's source-body
hash and the selection boundary. Original receipt:
`/workspace/scratch/c04b7a8d4539/canonical-prefix9324/source-pins/receipt.json`.

The exact 9324 XML acceptance runner is prepared at
`/workspace/scratch/c04b7a8d4539/acceptance-9324-tests`. After publication and final
inventory generation, it binds the published commit/run to the dynamic
`integration9324` full/required lists and freezes their hashes. Full continuity
uses all **12,014 verified 9323 methods**; required continuity retains the prior
**5,167 required identities**, each independently proven in the accepted full
XML. The failed 9323 required watchdog is not treated as accepted.

Preparation verified the original official full/required archives, detected the
required archive's absence of XML, checked suite status counts and rejected
wrong source/run/artifact identities. The retained preparation metadata records
the verifier/materializer hashes. This was preparation only: no candidate
binding existed and no remote polling occurred. The successor must still pass
official identity, digest, byte length, CRC, exact methods, historical continuity,
duplicates, suite counts, failures, errors and skips before unit acceptance.
