# A23 — CryptoAlt confirmed entry basis (local)
Baseline `945ea5703`; original A23 audit row in `aate-audit-closure-index.md`.

The Solana spot `CryptoUniverseExecutor` writes USD basis to the canonical
lot from proven quantity, SOL cost and SOL/USD when available, but CryptoAlt
discarded the successful result's mint/signature and used its earlier signal
price in both the in-memory position and the scorer entry. A restart with an
exact persisted position then picked up the different canonical entry.

The hot path now accepts only its own funded LIVE canonical lot (position ID,
asset class, confirmed route mint and signature), takes canonical entry price,
cost and clock, and registers that same price with the scorer. It leaves the
strategy's absolute chart levels and mark observation alone. An unbound
success does not create a synthetic projection, mark the intent confirmed,
or learn a trade; existing signed/reconciliation paths still own the outcome.

Host: three extracted Kotlin/source-wiring tests passed. The old-projection
control (returning draft) fails with a signal of 100, canonical entry 110 and
mark 105; patched projection reports the same loss basis as exact restart.
Wrong ID/mode/mint/signature, invalid basis and unfunded rows cannot supply
that projection. No Android build or real order.

**Partial:** This aligns the hot path with the available canonical row; it
does not turn caller-mark and DLN bridge fallback fields into independently
measured fills. Static-market alias recovery without matching persisted
metadata and any pre-existing misregistered scorer events were not migrated.
A06 is unrelated and remains open.
