# A24 — EXPRESS terminal cash attribution (partial)

Exact baseline `d96cbf0`; follows the earlier [open-book isolation](a24-express-open-book-isolation.md).
The old native close accepted a trigger mark if no canonical receipt was
supplied. Even when the Executor supplied a receipt, its default native
lookup was the current mode's mint row, with a broad clock interval
rather than the exact lot ID. A same-mode replacement at the same clock
could therefore inherit the older terminal receipt.

Native boarding and restoration now retain the canonical position ID.
A close can add cash and learn only from the matching terminal receipt,
ledger history and EXPRESS lane, with the same reference-identity check
at retirement. The earlier PAPER/LIVE split remains. The BotService waiter
does not grade the trigger mark; the existing canonical Executor and
terminal-partial receipt callbacks retain ownership. Terminal slice net
cash is distinct from the whole lot's after-fee classification. No
Executor, pending admission or trading-strategy changes.

Two exact extracted before/after Kotlin replays with canonical storage
and telemetry adapters failed on baseline and passed after: (1) a
profitable 1.50 trigger did not close the private ride or add cash without
proof, then its 0.91 SOL proceeds on 1 SOL basis less 0.01 SOL fee booked
-0.10 SOL once; (2) after replacement in the same mode, same mint and the
same clock cannot use the old lot's receipt. Updated proper-canonical
precision and terminal-route repository fixtures; no complete Android
or integration test was run. 142 locked rules passed.

**Still open:** legacy or pending projections missing canonical IDs,
receipt-less settlement reconciliation, exact same-mode partial state,
persisted daily-risk and recent-cadence sharing, and PROJECT_SNIPER.
No live calls, orders, or push.
