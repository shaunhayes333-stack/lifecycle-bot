# AATE 5.0.9534 exact transfer recovery

Immediate release parent: `f771e98db6ecab2838d37a643baaea46b265e623` (invalid 5.0.9533 transfer). Intended source baseline: local commit `d66f922e3b9ed3cde7f81ee4a8bbbfa367428cee`. Measured accounting baseline: rejected 5.0.9532 runtime `49388405120`, artifact `16810811693`. Date: 15 December 2026, Brisbane.

## Reproduced transfer defect

The 9533 source, host tests and release preflight were complete before publication. Publishing through the Git-data API then produced remote tree `c42642488dd2f3d14d14c4f795d0f263c172eb15`, while the intended local tree was `114fbfa1ab54052df625f2495f399d5382ad547f`. A fetched byte comparison isolated the mismatch to two large files: `docs/DATA_MAP.md` and `BotService.kt`. Both remote blobs were truncated by the transfer path. Commit `f771e98d` is therefore rejected regardless of CI state and is not an installable candidate.

9534 is an additive fast-forward recovery. It restores only those two mismatched blobs from the exact tested 9533 tree, records the transfer failure, updates release evidence and version identity, and keeps the combined 9533 behavior unchanged. Remote acceptance requires the fetched Git tree to equal the local committed tree before any CI result is interpreted.

## Underlying combined repair retained

- History repair returns explicit completion. Any failed durable boundary resets the owner and exits before orphan reconstruction, replay or publication.
- HEARD preserves the immediate first attempt, original source clock, two-new-episode fairness, thirty-second deadline and exact-mint evidence wakes. Unchanged fallback work is paced at three seconds and does not schedule the unrelated generic duplicate pass.
- Safety, entry economics, sizing, wallet state, live mode, routes, dynamic stops, fluid profit floors and financial limits are unchanged.

## Measured comparison and limits

The named behavior baseline remains rejected 9532: 6,474/8,192 canonical events at the witness, 2,157 `SELL_WITHOUT_MATCHING_BUY_LOT` refusals, cash and realised disagreement, and a current terminal committed after the witness. Host controls for the intended combined tree retain 8,192/8,192 history events with a 32-row journal peak, 58/58 HEARD scheduler cases, 34/34 evidence-tool tests, 139/139 locked rules, 144 entry controls with 36 expected historical flips and zero unexplained changes, and 400/400 separate-production Kotlin cases.

Those are source and host controls only. 9534 remains unproven until the exact remote tree passes Android compilation and XML suites, max-history runtime accounting, screen/restart/heap checks, signing, predecessor upgrade, release gate and artifact acceptance. No result yet proves automated 25–200% winners, larger runners, strict original-clock timing, dynamic-floor receipts, positive after-cost equity or the 40,000x research objective.

All four cost conflicts including 2X2Nitaj, manual-sale separation, per-lot stop/floor/dispatch/receipt evidence, birth/provider unanswered cases and the brain/hunter/oracle/cross-talk audit remain open.
