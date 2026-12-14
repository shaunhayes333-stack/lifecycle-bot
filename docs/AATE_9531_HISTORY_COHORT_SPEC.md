# AATE 5.0.9531 history-cohort runtime repair

Baseline: `682c21dfc8e430e330f744edb00726e5b224356b` (5.0.9530). Candidate: current tree. Date: 15 December 2026, Brisbane.

## Observed failure

The 9530 Android APK compiled and was signed, but both required and historical unit-test stages failed because `Aate9528HistoryRepairPressureTest` referenced a local `repair` variable outside its test method. The separate max-history runtime also failed the unchanged execution-spine acceptance witness:

- ledger cash 3.234074 SOL versus journal cash 3.067474 SOL, delta 0.166600 SOL;
- ledger realized 0.357632 SOL versus journal realized 0.187632 SOL, delta 0.170000 SOL;
- open-cost and raw-quantity deltas were zero;
- 5,124 historical sells had no matching projected buy lot;
- all 8,194 canonical economic events were committed and no current event was pending, stuck or missing.

Three `HISTORY_REPAIR_JOURNAL_BATCH_TIMEOUT_9528` observations and two outer journal-boundary timeouts preceded the failure. The startup FIFO first became reliably available about 51 seconds after launch. The 5-second internal boundary therefore abandoned each repair pass after a durable prefix instead of completing one account cohort. This is incomplete historical projection, not proof of a wallet loss. The acceptance witness remains correct and unchanged.

## Causal prediction and change

1. Use a named 60-second history-repair boundary. It exceeds the measured 51-second cold-start backlog but remains finite. A timeout still aborts and cannot publish authority or reconcile a partial account.
2. Retire each historical suppression key only when its ledger stamp and durable journal stamp have paired. This prevents a timed-out pass from retaining keys after its queued rows later become durable. Duplicate/no-op keys retain the existing complete-cohort cleanup.
3. Restore the missing local fixture in the second 9528 test. No production behavior is weakened to make the suite pass.

No order, wallet, live-mode, size, exposure, capital, risk, stop, profit-floor, route, admission or safety limit changes. The dynamic stop and fluid profit-floor logic are untouched.

## Named comparison and required measurements

| Measure | 9530 baseline | 9531 acceptance requirement |
| --- | --- | --- |
| History cohort | 5,124 unmatched sells; cash and realized mismatch | zero unmatched repair sells; exact cash, realized, basis and raw quantity conservation |
| Batch pressure | 32-row FIFO; 5-second timeout, three aborts | 32-row FIFO; every batch durable or explicit fail-closed timeout; no partial publication |
| Suppression keys | cleanup only at function end | receipt-driven removal after both stamps plus cohort cleanup |
| Strict heard-to-decision | 321/600 under 10 s (53%); 279 failures | report every candidate; 100% strictly under 10 s remains required |
| CREATE discovery | n=89, p50 93.9 s, p90 485.5 s | still open; no claim until original-clock device evidence meets target |
| Memory/runtime | heap 251/512 MB at capture, peak 96%, PSS 568 MB, hard trims 5, pressure-pruned 718, ANR hints 4 | complete max-history smoke, screens and restart with no accounting failure; memory improvement requires matched evidence |
| Trading outcome | zero verified LIVE fills in the runtime | no profit claim; require exact signed entry/partial/terminal receipts and reconciled after-cost equity |

## Tests and missing proof

Source tests lock the 8,192-row cardinality, 32-row maximum journal tail, finite backlog-aware timeout, once-only authority publication, no current-session fanout and paired-key cleanup ordering. Required Android and full historical suites must compile and pass. The exact commit must then pass signing, predecessor upgrade, max-history runtime, accounting witness, screen/restart checks and release gate before any installable candidate is reported.

Still open: original-clock CREATE latency, PSS/heap/GC/ANR, discovery through confirmed buy, each dynamic stop and fluid floor from executable quote through receipt, automated versus manual exits, four historical cash conflicts including 2X2Nitaj, automatic 25–200% winners, larger runners, drawdown and reconciled account equity.
