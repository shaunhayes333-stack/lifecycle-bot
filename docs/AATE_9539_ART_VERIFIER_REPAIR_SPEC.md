# AATE 5.0.9539 — ART verifier and evidence-label repair

## Named comparison

- Accepted behavioral baseline: 5.0.9537, `ef950ad5b2ab89d04c1a97f240ec06e7e0cff1d1`.
- Rejected source parent: 5.0.9538, `5a06de55f4a9bc5a0f3da33e567181516ce2b3c3`.
- 9538 build run `49433900382` failed `Oversized method verifier budget`: `requestPartialSellWithDelivery8527` was 601 lines / 5,855 tokens and `runManageOnly` exceeded its pinned token budget. Its APK is rejected even if an independent smoke completes.

## Engineering change and causal prediction

9538's five authority repairs remain byte-for-byte equivalent in behavior. 9539 moves the 6x-bank receipt formatter and partial-refusal callback construction out of ART-sensitive methods. It does not raise or rebaseline the pinned budget. The prediction is purely structural: the same applied/refused receipts and authority reasons are emitted while neither modified method is new or larger than the device-proven pin.

The mixed-mode strategy leaderboard also no longer claims that it matches the automatic LIVE decision path. The actual two DNA readers continue to use automatic clean LIVE terminal evidence only. The operator/accounting view remains mixed and is labelled as such.

No scanner, hunter, oracle, entry, order size, exposure, wallet, route, slippage, stop, hard floor, catastrophe, profit threshold, live-mode or manual-trade authority changes.

## Reproducible controls

- `python3 lifecycle_apk/ci/oversized_method_budget_7809.py` must pass without rebaseline.
- `Aate9538CombinedExitRepairTest.partialRefusalReceiptsStayOutsideThePinnedArtBudget` pins the extracted callback calls and retained refusal authorities.
- The DNA test pins both automatic clean-LIVE readers and the honest mixed-mode report label.
- All 9538 exact-bank, PAPER peak, close ownership and one-census controls remain mandatory.
- Required and complete Android XML, runtime smoke, signing/security, predecessor upgrade, release gate and accepted artifact must all name the exact 9539 commit.

## Measured status and missing proof

This repairs a deterministic release failure only. It does not improve the accepted 9537 behavioral baseline: strict under-ten remains 157/408 with 249 failures and two pending; heap/PSS and finalized-bus/OOM pressure remain open; no verified LIVE outcome exists. CARDS, VOICES and MASK cost/exit contradictions, all four 9493 cash conflicts including 2X2Nitaj, exact dynamic-stop/fluid-floor receipts, automated 25–200% winners, larger runners, drawdown and reconciled after-cost equity remain unresolved.
