# Per-token entry economics: first authority restriction (local candidate)

## Scope and control

The baseline is 9546 `89c2c9557b2e1e6918cd5772b16dddace4b97a77`.
A setup's pooled net mean was passed from `LanePlaybook7907.selectedRecord8153`
to `StrategyMove8153`, added to modeled cost, and returned as `STRATEGY`.
That basis bypasses the existing spent-move reduction. A profitable setup
record can therefore change the economics verdict even when every observable
fact about the candidate and its quote is unchanged.

The entry-cost caller now invokes a token-input-only method. It keeps the
existing observed range, dated hour, entry clock, spent-move logic, documented
launch handling, configured hurdle and downstream safety. The historical
estimate remains available to controlled comparisons and is no longer read
by this caller. No order, route, wallet, size, eligibility toggle, stop,
slippage, profit-floor or hold behavior was changed in this patch.

| Controlled case (4% cost; 6% hurdle) | Baseline/mechanism | Local candidate |
| --- | --- | --- |
| Identical late candidate; supported pooled +6% net setup | 10% gross, passes | 1% token estimate, fails |
| Earlier candidate with independent in-band room | 20% gross, passes without pooled estimate | Same 20%, passes |
| Observedly missing move outside launch window | Unknown | Unknown, defers |
| Known early move with nonfinite cost | Cost cannot pass | Still cannot pass |

The focused Kotlin fixture exercises the actual source method and exact cost
function. Synthetic rows cannot attribute a real trade to the mechanism. In
particular, a missing spent-move receipt is not zero or an observed forecast.

## Authority trace beyond the initial cost caller

| Decision seam | Producer to consumer | What is proven / status |
| --- | --- | --- |
| Score floor | `ScoreExpectancyTracker` bands and `LaneExpectancyDamper.admissionScoreFloorDelta` → `CanonicalEntryFloor7266.resolve` → `FinalDecisionGate.evaluate` | Real live reader. Group performance can move the same candidate's admission floor. Do not change the safety floor or assume it drove a specific receipt. |
| Gross forecast, token-cost path | `LanePlaybook7907.selectedRecord8153` → `NetEdge8030.executableMove8153` → `StrategyMove8153` | Patched locally. Same late token 10% with prior becomes 1% on token facts, below a 6% cost hurdle. Earlier independently supported case stays eligible for this gate. |
| Gross forecast, admission pocket | `CandidateAdmission8136.pocketGross9177` → assignment to `decisionGross` / `net` → actual cost check | Patched locally to shadow only. Exact branch comparison: 4.3% token, 6.4% cost; BASE and READY could each replace it with 39.4%, flipping fail to pass. Candidate preserves 4.3%; same-cost 20% token control passes. Counters no longer say the shadow value answered economics. |
| Tactic selection | `LosingPatternMemory.stats(lane, score)` → `LaneBucketPivot.shouldVeto` → `Executor` paper/live tactic rotation | Pooled losses can rotate a tactic. The caller does not hard-veto despite the helper name; do not misreport it as a safety block. |
| Alternate entry decisions | Missing-gross proven-net, model, market-cell and role-stage fallbacks; `refusedPays9338` exception | Still binding in some cases. Separately, `LaneAuthority8577.roleDecision9221` may promote advisory refusals using a stage/setup record; its hard list retains execution economics. Need provenance tests to distinguish genuinely current per-token predictions and a recycled cohort estimate; fail closed or defer on absent evidence rather than relabeling it. |
| Sizing | `Kelly8365.setupShare8365` → `LiveRiskPolicy7807.edgeKellyFracFor8057`; `MinPromotion8188` can fall back to setup economics when an exact admission gross is absent | Group statistics can reach order amount. The similarly named `promotionReasonRefusal8329` result is only telemetry at both current call sites (8370), not a veto. Existing early-runner, depth, caps and exact re-quote stay intact; these paths are unmodified. |
| Stop and lock | `LaneExitTuner.getSlMult` → `StopAuthority7887.stopFor8418`; `getTpMult` → `BotService.tickLockArm8489` | Lane multipliers can change live stops and lock arming before lot-specific checks. Do not remove protective floors or modify an already-open lot incidentally. Replay the exact lot and verified executable quotes before changing exit authority. |

This is a traced inventory, not proof that the same defect caused every loss.
Averages used for reporting are not order authority. A model trained across
compatible historical tokens should be evaluated on this candidate's dated
facts; its group summary must not silently become this candidate's forecast,
permission or protective floor. Do not remove money-safety holds, invent
missing observations or count simulations as fills.

## Release boundary

Local proposal, not an APK or main push. The 144 historical economics controls
are preserved alongside the new check. Before promotion require a matched
same-input tape with prior automatic winners and recent losers, raw per-token
identity, original clocks, safety and exit controls, and exact-commit signed
Android tests, upgrade and runtime acceptance. No live outcome, volume, heap,
latency or equity improvement is established by this candidate.
