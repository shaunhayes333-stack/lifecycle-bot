# Shadow maximum uses the current proof cohort

## Cause and change

The concurrent 9326 diagnostic selected the largest finite close after the reporting cutoff, while the displayed current proof also required the current trade contract and an entry after the reporting or learning epoch boundary. An excluded legacy extreme could therefore appear to explain the displayed current proof. The maximum now applies the same `ShadowPersist8355.proofEligible8394` predicate used by `proof8344`, with the same `sinceMs` argument. This changes a diagnostic only: proof gates, limits and treatment of legitimate large returns are unchanged.

The retained aggregate close arrays contain value, time and cohort fields but no mint or position identity. The report now labels `cohort=proofEligible8394 identity=UNAVAILABLE`; a value and timestamp do not attribute a trade. Missing eligible rows remain unavailable. The current proof owner has a lower time bound rather than a new upper-bound filter; this repair preserves that behavior.

## Controlled verification

The focused host probe compiles the exact `maxClose9326` function extracted from frozen commit `4335c007b40072cfd5b4bf88724563fe0d9c0d0e` and from the repaired source, together with the exact existing eligibility method and contract constant. The learning epoch is an explicit fixed-clock test boundary. Production and test code are compiled as separate modules.

Six new cases cover legacy two-field rows, wrong contract, pre-window entry, missing or nonfinite opening proof, an unavailable cohort, uncapped legitimate extremes and eligible negative maxima. The original largest-close method is retained as a seventh control. Frozen source fails four cases and passes three; repaired source passes all seven. All six original `Aate9326ParkedCoinOnAnswerTest` method identities are preserved. Only its maximum fixture changes to provide valid cohort fields.

This is an exact extracted-owner diagnostic proof, not a whole Android integration claim. The complete Android test/build gates and all six retained 9326 methods are separate parent integration checks. No private trade or wallet fixture is included in this receipt.
