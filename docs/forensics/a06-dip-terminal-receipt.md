# A06 — Exact DIP_HUNTER terminal receipt (partial)
Baseline: `ef51c52`. Original A06 entry in [the audit index](aate-audit-closure-index.md).

On the original path, BotService passed a trigger mark to `closeDip` without
a receipt after sell completion. That same fallback was reachable from
the nullable LIVE canonical completion callback. A terminal ledger row
without the exact terminal receipt could release a native lot and train
against the trigger instead of the actual sell. Even with a receipt, the
native object's mint, mode and broad time range matched a replacement lot.

New and restored DIP projections carry their position ID. Terminal accounting
requires a terminal receipt for that exact ID/mint/book and its canonical
DIP lane plus matching exact history. Observed price cannot enter accounting:
book the receipt's terminal net slice once and classify the whole position
on canonical proceeds minus basis and fees. The existing canonical Executor
receipt paths (LIVE, PAPER and terminal partial) own that outcome; the
BotService waiter no longer records a second close from the mark. No
venue/order, stop, limit or wallet changes.

Three focused host tests passed with exact extracted production close,
ownership, receipt and whole-lot methods; terminal canonical storage and
analytics outputs were controlled adapters. The baseline method failed two
replays: (1) a profitable trigger mark of 1.50 against entry 1.00 banked
the mark while actual canonical sale proceeds were 0.90 SOL on 1 SOL cost;
(2) another terminal same-mode lot of the same mint removed the native
position. The repaired method waits for its own proof, records -0.10 SOL
once and rejects same-mint replacement and opposite-mode receipts. The
repository's existing native-close fixtures were also updated for receipt
ownership; full Android/JVM integration was not run locally.

**Still open:** Active DIP lookup, recent-dip cadence and daily-risk counters
remain pooled across books. Out-of-order/restart lost intermediate partial
accounting, legacy restores lacking a position ID, and canonical callbacks
without an available receipt need independent reconciliation evidence.
Missing proof does not manufacture either a gain or a loss; existing
canonical settlement and stale-projection cleanup remain in charge.
