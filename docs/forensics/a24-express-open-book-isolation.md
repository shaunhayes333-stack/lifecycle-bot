# A24 — EXPRESS open projection isolation (partial)

Exact baseline `5fae18c`, original A24 row in
[the audit index](aate-audit-closure-index.md). EXPRESS stored both mode
projections in one mint-keyed map. Restoring a PAPER position after the
same LIVE mint could overwrite the LIVE cost basis, high-water mark and
rungs. The native exit lookup could then call a losing live position HOLD.
PAPER stop cleanup also did a separate lookup then unscoped removal.

Open/restore now write the matching mode's map, and native stop checks,
rapid stop sweep, partial projection and settlement callbacks read their
own mode. The BotService waiter captures the native object before selling,
and both native retirement and PAPER cleanup compare reference identity
within that selected book so a late callback can't evict its replacement.
Existing cap/strategy, canonical sell permission and shared inventory
ownership are unchanged. Cross-book UI/inventory inspection still enumerates
both books, and per-mode occupancy uses the selected book.

Offline: three focused tests passed with production book, recovery, hard-stop
and cleanup code extracted and dependency adapters for analytics and shared
trailing logic. Baseline failed both the live hard-floor replay (1.25 LIVE
basis, 0.90 PAPER basis, 1.00 mark: HOLD instead of STOP_LOSS) and stale
PAPER cleanup. Source guard confirms mode-specific partial and late-close
wiring. All 142 locked checks and staged diff verification passed.

**Still open:** same-mode exact canonical position ID in the native ride
and mark-only no-receipt terminal fallback, shared daily precision/risk and
recent-ride cadence, shared trail/learning state, and PROJECT_SNIPER
issues are not settled by this patch. Android runtime and actual fills were
not tested. No live, remote push, or strategy changes.
