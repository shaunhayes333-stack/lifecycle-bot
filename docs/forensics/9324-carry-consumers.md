# 9324 — exact carried position restoration

**Audit row N66. Source repair and focused JVM evidence; successor Android, restart and release acceptance remain open.**

## Observed fault

The exact 9323 runtime (`7b8a2a430eab9afa25577add088fc6ac3dd3a87f`, Runtime Smoke run `47824334805`) restored an unexpected open position for the closed CI seed pair `persisted-position-58`, mint `PersistedMint00000000000000000000000000000058`. Its original BUY and terminal SELL each cover 1,000,000,000 raw units. Both durable receipts exist in the primary process. The later restarted process instead exposes `PAPER:CARRY6492:PersistedMint00000000000000000000000000000058` with 2,000,000,000 raw units and 0.002 SOL basis. The sustained accounting witness fails with that quantity difference. The early green witness does not accept this later failure.

The atomic checkpoint/ordinal repair in the event owner prevents the old disk prefix from being folded twice. This companion consumer repair addresses the second independently reproduced error: a retained SELL was replayed before its carried BUY, then aggregate carry was appended after replay and merged into the first open position of the same mint. That loses original position ownership, including partial sales and reentries. The legacy quantity projection also restored the pre-retirement aggregate quantity while canonical positions used the net amount.

The runtime pair is synthetic test history; the checkpoint and restoration owners are production code. No customer loss or strategy result is inferred from this fixture. The separate legacy cash diagnostic difference of 0.019382 SOL equals treasury and is handled under N67.

## Changes

- `CanonicalPositionAuthority6441.rebuildPaperFromEvents6486` feeds each exact carried lot's original receipts through its existing BUY/SELL loop before the retained suffix. Prefix storage ownership takes precedence over wall-clock reversal. Existing suffix timestamp ordering, unit validation, price trust, quarantine, lane/class reconstruction, additional-fill handling and retirement logic remain in that loop.
- `CanonicalLotQuantity6464.rebuildPaperFromEvents6486` uses the same prefix and suffix ordering. It removes the prior replay's position IDs before rebuilding so a prefix-only lot that has subsequently disappeared cannot leave stale sellable quantity.
- Legacy aggregate exposure is restored as a separately identified, explicitly unattributed carry row. It is never merged into a newer same-mint position or assigned that newer position's lane. An exact historical position using the old synthetic ID remains separate through a collision-safe legacy ID. The quantity projection mirrors the canonical legacy row after retirement netting.
- `CanonicalPaperTransaction6486.refundDuplicateActiveMintLots6490` excludes only explicitly unattributed legacy carry from duplicate BUY refunds. That aggregate proves exposure, not a separately identified duplicate debit. Identified duplicate positions continue through the existing refund path.
- `BotService` captures one immutable `ReplayFrame9324`, passes it to both rebuild owners, and records its version, exact-lot count, legacy population and provenance state. Replay/forensic authority's completeness controls are owned by the companion N66 patch; retaining unknown exposure does not establish complete provenance.

## Verification

| Scope | Repaired consumers | Frozen 9323 consumers |
|---|---:|---:|
| Same 13 new JUnit method bodies | 13 pass | 2 pass, 11 fail |
| Identified duplicate refund positive control | Pass | Pass |
| Legacy retirement quantity/basis parity control | Pass | Fail |
| Retained historical source methods | 11 pass | Not rerun |
| Retained historical carry/default-argument behavior methods | 4 pass | Not rerun |

`Aate9324CarryConsumerRestoreTest` preserves the exact seed58 receipt keys, clocks, identity and economics. Its other controls cover partials on both sides of the boundary, additional fills, original first-open/lane/class/price ownership, separate same-mint positions and reentries, clock reversal, unknown price/decimals, original unit quarantine, unmatched SELL isolation, legacy plus exact exposure with no refund/cash credit, historical synthetic-ID collision, repeated rebuild and removal of an expired prefix lot. The unchanged whole-suffix and unmatched-legacy baseline controls pass against both versions.

The focused harness compiles the exact complete canonical rebuild body, actual Position and mint-index declarations, the complete quantity owner, and the exact duplicate-refund method. It uses the actual shared event schema and carry helper. Android context, telemetry, retirement lookup, projections and settlement are explicit host boundaries. The settlement port records every refund attempt and amount; its positive control confirms the preserved path still calls it for the later identified duplicate. The Android test uses the real paper ledger to assert unchanged cash for the unattributed case. This focused run does not claim execution of the complete Android classes or settlement pipeline.

The frozen-owner adapter supplies the same carry frame to the original one-argument API without changing the original method body. It exists only in the host harness. The retained checks execute three unchanged historical source-test classes plus the unchanged relevant methods from `Aate9017PaperLotLeavesTheBooksTest` and `GoldenTapeRegressionTest`. No original method identity or assertion was removed or relaxed.

The two carry/default-argument methods from `Repair6492AcceptanceTest` also pass with their original setup, as do the original unknown-decimal method from `Repair6514PaperExecutionRestoreTest` and quarantine method from `Repair6519ExecutionAuthorityAcceptanceTest`. This compatibility check compiles the actual capital valuation owner, mint projection, quantity conversion owner and ledger arithmetic methods. Their persistence, paired-journal and platform ports remain explicit host boundaries. The unrelated TokenMap and market-cap methods in `Repair6492AcceptanceTest` remain for full Android CI; they were neither rewritten nor represented as locally executed.

The machine receipt records source/test hashes, method outcomes, boundary scope and original runtime evidence hashes: [9324-carry-consumers.json](9324-carry-consumers.json).

## Remaining acceptance

Integrate the matching event-store and canonical replay patches, then require the exact successor's full/required suites, signing, upgrade and sustained primary/restart runtime evidence. Verify that the closed pair remains closed and that partial/reentry ownership remains exact after real checkpoint compaction. Preserve unresolved legacy provenance visibly. No phone GC, five-second latency, live-money or learning-performance closure is claimed here.
