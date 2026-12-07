# Partial receipt identity survives SQLite — 5.0.9322

## Observed money discrepancy

The exact 9321 Runtime run **47805180002**, artifact **16057201860** (SHA-256 `30b4c45b6706f94e73233387bbba320973d479f1e64bdf5b4e5c460538000e86`), records a reproducible post-restart accounting failure. `device_checks_8418/log_after_restart.txt` names the PAPER CryptoAlt position `ALT:2:PAPER:ASSET_5ec3df7f:BUY:CRYPTO:59888071:51`, and its distinct second partial event ending `:2`, with `fillIndex=0` and `DUPLICATE_FILL_INDEX`. The same log attributes **0.250946 SOL skipped cash** and **0.002207 SOL skipped realized P&L** to that rejection. A later terminal row consequently appears to leave an incomplete lot.

This is a PAPER runtime observation, not a new LIVE loss or a verified historical profit claim. The earlier runtime-window currentness failure is a separate defect.

## Source cause

`CanonicalPaperPartialOperation6510` writes an immutable `operationId` and positive `partialSequence` into its journal `Trade`. Its operation ID is exactly `positionId + ":" + sequence`, with the same ID carried through the canonical economic event. The in-memory rows retain distinct indices.

`TradeHistoryStore` schema version 10, its `tradeToContentValues` writer and all three SQLite readers omit both fields. A reload therefore resets every partial to the model defaults, blank operation ID and sequence zero. `JournalEconomicReplay6619` correctly rejects two distinct partial fills sharing one position/side/index, so the persistence omission causes it to abandon the second receipt's real economics. The replay guard is retained unchanged.

This omission is present in frozen 9321 and the retained predecessor source. The available local Git history is shallow; its boundary commit is not identified as the original introducing commit. The original owner and missing persistence boundary are established directly.

## Repair

Schema **11** adds `operation_id` and `partial_sequence` without replacing the table or changing existing values. The actual writer saves both fields and each of the three readers restores them. Existing signature, raw quantities, cost basis, proceeds, fees and event IDs remain unchanged.

For rows already written under schema 10, `JournalReceiptIdentity9322.restore` recovers only the positive canonical decimal sequence already encoded by the original PAPER partial writer in the exact position-matching receipt ID. It requires PAPER mode, `PAPER_SIMULATED` proof, a SELL/PARTIAL_SELL row, zero stored sequence and no contradictory operation ID. Stored nonzero values, unrelated receipts, wrong positions, live rows, absent proof, malformed numbers, overflow and ambiguous text remain unchanged. No timestamp ordering, guessed sequence, price or money reconstruction is used. The unchanged raw legacy SQLite row remains evidence; the read projection restores its original identity.

## Validation

Six new `Aate9322JournalReceiptPersistenceTest` methods cover the actual schema, writer and public database reader with real SQLite JDBC, version-10 upgrade retaining existing money and unknown identities, exact legacy recovery, malformed and conflicting identities, preservation of already stored values, and wiring of all three readers. **All six pass locally.** The identical tests against the frozen 9321 schema/writer/reader reproduce two failures: ordinary SQLite reload and legacy upgrade both lose the partial identity. Four negative/preservation/source controls still pass.

The local witness compiles exact source blocks for the production schema, writer and public database reader, plus the actual identity helper and `Trade` model. Android SQLite/ContentValues ports use JDBC and mocks; surrounding validation/enrichment ports pass through the supplied valid rows. This local scope does not claim that the complete Android `TradeHistoryStore` class has executed. The committed tests target that full production class in the exact Android regression run.

A separate control runs the complete production `JournalEconomicReplay6619.replay` algorithm and the strict legacy decoder with controlled prevalidated-row/configuration boundaries. With both partial indices lost to zero, it reproduces **0.250946 SOL skipped cash and 0.002207 SOL skipped realized P&L**. Restoring the original indices 1 and 2 preserves both partials and the terminal sale, produces cash **10.150946 SOL** and realized **0.150946 SOL**, and leaves zero remaining cost/quantity. A repeated event still fails duplicate-receipt validation and receives no second credit. These are controlled accounting fixtures matching the observed discrepancy, not a claim to reconstruct the complete historical trade or establish Android acceptance.

The complete original runtime artifact is retained. Exact successor Android/historical identity preservation, SQLite upgrade, unchanged runtime witness, signed APK and phone acceptance remain required. Repairing this persistence fault does not establish that all money reconciliation, first-decision latency or GC targets are complete.
