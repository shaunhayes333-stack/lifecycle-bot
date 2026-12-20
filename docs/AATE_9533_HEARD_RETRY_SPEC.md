# AATE 5.0.9533 history completion and heard retry repair

Immediate source baseline: `814a62e2f90f73b048de3b01e6b36fce689e2a48` (rejected 5.0.9532). Accounting device baseline: runtime run `49388405120`, artifact `16810811693`. Timing/heap device baseline: `682c21dfc8e430e330f744edb00726e5b224356b` (rejected 5.0.9530, artifact `16806017258`). Date: 15 December 2026, Brisbane.

## Reproduced defect and causal prediction

The 9530 capture retained 89 CREATE episodes but emitted 741 `HeardClock9075` nudges. `fastLaneEvaluate7277` then performed a complete pipeline pass and, for every HEARD handoff that returned, performed the generic second complete pass 1.5 seconds later. The original heard clock released the claim and offered the same unchanged episode again on the next one-second sweep. Recent `DecisionWait9478` rows show repeated `PASS_RETURNED` passes for the same mint without a first verdict. The phone also recorded 676 full passes owned by `HEARD_NUDGE_9079`, 1,715 MB allocated by 613 metered passes, 2,944 MB/min process allocation, 31% GC blocking, 96% peak heap and 568 MB PSS.

The exact 9532 runtime then exposed a separate accounting control-flow defect. The max-history repair crossed only 6,474 of 8,192 canonical economic events before the acceptance witness. Its 32-row durable boundary timed out after a partial BUY prefix, but `repairCryptoHistory6659` returned `Unit`; `reconcileJournalAuthority6663` therefore continued into `repairOrphanedOpenLots6662` as if the cohort were complete. Receipt reconstruction emitted terminal SELLs against that prefix, and replay named 2,157 `SELL_WITHOUT_MATCHING_BUY_LOT` refusals. The witness failed cash, basis, realised, quantity and currentness while all functional device checks passed. A current simulated SELL also committed 913 ms after the sampled witness, confirming that the sampled account was moving rather than reconciled.

9533 changes the repair contract to explicit completion. Any failed durable boundary returns `false`, resets the repair owner for an exact durable-suffix retry and exits reconciliation before orphan SELL reconstruction, replay or publication. Deferred crypto startup also stops adding open projections after an incomplete pass. It does not extend the timeout, discard history, relax accounting or manufacture a pass.

One returned pass is not new causal market evidence. Birth, supply, reserve and proof arrivals already wake their exact mint through bounded `InputLanded9411`. Therefore:

- preserve the immediate first HEARD attempt and two previously-unattempted slots per sweep;
- pace unchanged fallback attempts at three seconds while keeping the original episode, source time and 30-second deadline;
- return after the one complete HEARD pass instead of scheduling the unrelated generic second pass;
- leave evidence-arrival reruns, decisions, admissions, safety, sizing, orders, wallet state, stops, floors and exits unchanged.

For one unresolved episode the deterministic upper bound changes from 30 handoffs x two complete passes to attempts at 1/4/7/.../28 seconds x one pass: 60 to 10 complete passes, an 83.3% reduction in unchanged fallback work. This is a prediction, not a measured phone improvement. The first attempt is unchanged; 1/4/7-second fallbacks remain inside the strict under-ten-second window; late, never, waiting and unfilled cases remain visible on the original clock.

## Controlled tests

`Aate9533HeardRetryBudgetTest` requires immediate first attempt, three-second pacing, first-attempt fairness, unchanged failed-episode visibility and a production return before the generic second pass. Existing 9309, 9321, 9478, 9479 and 9508 clock/handoff contracts are updated only for the new cadence. The new class is included in both the pre-APK `test_heard_progress_9508.py` source-model selector and the required Android regression selector. The combined candidate's scheduler suite compiles and passes 58/58 locally. Existing 9411/9422 tests continue to protect immediate causal input reruns and their per-mint bound. The runtime line now separates total handoffs, first attempts, retries, returned full passes, no-full-pass returns and in-flight claims; the release evidence parser rejects inconsistent denominators.

`Aate9533HistoryRepairCompletionTest` locks the production ordering: both internal boundary exits return `false`; the outer reconciler resets retry ownership and returns before orphan reconstruction; deferred startup adds no open rows after an incomplete pass. The class compiles independently and passes 3/3 against the combined source. The existing 8,192-row pressure model still passes with all 8,192 rows retained, peak journal tail 32, upload handoff eight and one complete-cohort publication. Repository evidence-tool tests pass. The complete separate-production host preflight also passes all 400 Kotlin tests on the combined candidate. These are host controls only; the exact Android classes, retained suite and runtime still require the official exact-tree XML and device artifacts.

## Named-baseline outcome plan

| Outcome | 9530 measured baseline | 9533 acceptance measurement | Missing proof / regression bar |
| --- | --- | --- | --- |
| Discovery | 600 retained heard episodes; CREATE 89, WATCHLIST 511 | Same source populations, denominators, censored and unanswered cases; compare unique full mints and sources | No reference discovery may disappear because a retry was paced |
| Qualified offers -> FDG -> confirmed buys | 12 trade-path episodes, nine admitted, zero FDG allows/tickets/fills | Per full mint, lane, setup and original clock through every terminal | Zero verified live fills in baseline; counts alone cannot establish recovery |
| Timing | strict under 10 s 321/600; 277 failed, two pending; CREATE p50 93.9 s/p90 485.5 s | Compare passed/late/never/waiting and heard->decision->call->send->confirmation | First-attempt latency must not regress; no omission of late/never rows |
| Processing / GC | 741 nudges; 676 HEARD passes; 1,715 MB/613 metered passes; 2,944 MB/min; GC 31%; peak 96%; PSS 568 MB | `heardRetry9533` handoffs/first/retry/full/no-full/in-flight, per unresolved episode, pass MB, total alloc, GC, heap/PSS, ANR | Source reduction is not phone proof; birth/provider no-answer must be reported separately |
| Automated profit capture | No LIVE fill or signed automatic close in the baseline artifact | Exact per-lot executable net quote, peak, moving floor, trigger, dispatch and terminal receipt | Separate manual sales; no peak/simulation substitutes |
| Reconciled equity / drawdown | 9532 failed at 6,474/8,192 events with 2,157 unmatched SELLs; four historical cash conflicts remain excluded | Exact complete-cohort witness plus signed cash, fees, partials, terminal cash, open risk and drawdown | 2X2Nitaj stays `CANONICAL_RETURN_MISMATCH` without independent receipts |
| 25-200% winners / runners | No verified LIVE cohort; runner evidence was one missed +1,281% and one PAPER +801% | Automatic realized after-cost counts and larger runners with denominators and later path | A successful build, lower allocation or token peak is not achievement |

9532 is rejected and is only the named source/accounting baseline. 9533 requires exact remote tree identity, required and complete XML suites, signing/security, predecessor upgrade, max-history accounting/runtime, all screens, restart, release gate and accepted APK. Carry every prior audit item forward; a green package or lower work count is not growth evidence.

## 20 December follow-up: three-second pacing was still an amplifier

The later exact 9638 smoke measured 117 first HEARD claims, 706 retries and 621 FAST_LANE passes with identical inputs that ended at the identical gate. Thus 9533's change from every-second duplication to 1/4/7/.../28-second callbacks reduced work but did not establish that the remaining polling was causal. Preserve this document as the original prediction and partial repair. The 9640 successor specification replaces repeated fallbacks with one six-second fallback while keeping exact input-landed wakes; see `docs/AATE_9640_HEARD_FALLBACK_AND_MOTION_EVIDENCE.md`. No 9533 historical result is rewritten.
