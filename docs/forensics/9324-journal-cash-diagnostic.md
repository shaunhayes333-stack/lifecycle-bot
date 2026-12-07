# 9324 — compare journal cash with one atomic owned-cash snapshot

## Evidence and cause

Source parent: `7b8a2a430eab9afa25577add088fc6ac3dd3a87f` (9323).
Runtime run `47824334805`, official artifact `16063941771`, SHA-256
`af531a1522264a2351e3c4c34d96a706c00ee5603da08da5af1003154bedd1d4`.
The verified `device_checks_8418/device_logcat.txt` records treasury `0.019382`
and spendable cash `5.790498` at line 301650. At line 302082 the old
`PAPER_LEDGER_VS_JOURNAL_DIVERGENCE_6619` diagnostic reports
`ledgerCash=5.790498 journalCash=5.809879 delta=-0.019382`.

`JournalEconomicReplay6619.publishLedgerDivergence7343` read
`PaperCapitalAuthority6577.cashSol()`, which returns spendable cash. Whole-history
journal replay includes the owned treasury balance. Moving cash into treasury
therefore created a diagnostic deficit equal to the treasury despite preserving
owned money. This is separate from the later persisted-carry quantity mismatch;
correcting this diagnostic does not repair that quantity defect.

## Source change

The existing diagnostic takes one `PaperAccountLedger6430.snapshotAtomic6643()`
and compares `cashSol + treasurySol` with journal cash. Both values come from the
same locked ledger snapshot, matching the existing forensic 8685 cash basis.
The canonical supersede predicate, tolerance, labels, exception boundary,
memo-hit refresh, replay arithmetic and publication rules are unchanged.

Direct capture also preserves the prior diagnostic on an unavailable atomic
read. The former facade caught that error and returned zero, which could emit
healthy parity when journal cash was zero. The new capture remains inside the
existing try/catch and writes no new result or healthy label when it fails.

## Focused owner evidence

The host harness compiles the complete actual replay and diagnostic, actual
revisioned memo and trade model, actual atomic ledger snapshot body, and actual
treasury transfer bodies. Snapshot counters and fault injection exist only in
the host adapter. Android, persistence, asynchronous publication and telemetry
are explicit boundaries; this is not Android runtime acceptance.

| Control | Frozen 9323 | Repaired |
| --- | --- | --- |
| Treasury-only transfer of 0.019382 SOL | Delta -0.019382 | Delta 0 |
| Back-fund to spendable cash | Delta 0 | Delta 0 |
| Genuine missing 0.25 SOL with treasury present | Delta -0.269382, divergence emitted | Delta -0.25, divergence emitted |
| Atomic captures per diagnostic | 1 through the facade | 1 direct capture |
| Actual replay memo hit after treasury transfer | Same replay object; false delta -0.019382 | Same replay object; delta 0 |
| Same memo hit after a missing cash debit | Deficit remains visible | Exact -0.25 deficit remains visible |
| Atomic read failure, journal cash 0, prior deficit | Replaces deficit with 0 and emits healthy | Retains prior -0.25; no healthy label |
| Canonical parity clean, then revision-raced | Supersedes only clean parity | Identical policy |

Five new `Aate9324JournalCashDiagnosticTest` methods pass. They cover actual
treasury movement, a real missing debit, the single-capture source contract,
actual replay memo reuse and the no-fallback exception contract. The host fault
control separately executes the unavailable-read branch. The retained
`Aate6751LegacyDivergenceSupersededByCanonicalTest` remains unchanged.

Receipts: `/workspace/scratch/c04b7a8d4539/cash-diagnostic9324/frozen/receipt.json`
and `/workspace/scratch/c04b7a8d4539/cash-diagnostic9324/repaired/receipt.json`.
The companion JSON records source hashes and outcomes for this bounded scope.

Exact successor required/full Android suites, signing, signed upgrade and
runtime/restart acceptance remain required. No observer or gate was changed.
