# 9465 ordered-label finding and required completion

## Confirmed current behavior

The actual `ForwardLabelRecipe9043.edgeNet9043` method checks the complete observation window's minimum before applying its profit-line estimate. `ForwardReturnLabeler7731.edgeTarget8915` supplies that summary to `EdgeModel8537.learn`. This is an active training path. It is distinct from the `ResearchRows8877` / `CatchHead9069` path whose installed model is unfit and unserved.

The controlled host receipt compiles the complete unchanged `ForwardLabelRecipe9043` owner and calls its private line calculation through reflection. With the original unknown stop-fill default, a 20% stop and 3% cost, the following ordered prices all receive the same **−23% estimated stop label**:

| Controlled path, one price every ten seconds | Ordering that the summary loses |
|---|---|
| 1.00, 2.00, 2.00, 1.45, 1.40, 1.38, 0.50 | Two highs and subsequent profit-line breaches occur before the later collapse. |
| 1.00, 0.75, 0.70, 2.00, 2.00, 1.40 | A stop breach occurs before the later runner. |
| 1.00, 0.50, 2.00, 2.00, 1.45, 1.40, 0.50 | The first path's extrema and endpoint can be retained while putting the loss first. |

The −23% is the legacy floor estimate, not a witnessed sale. The witness's chronological comparison is an information-loss reproduction, not the complete live exit policy or an executable-return backtest. Its illustrative next-ten-second marks do not establish quotes, depth, priority, partial-sale quantities or fills. No old loss is relabelled as a win by this audit.

Source anchors at the 9465 audit snapshot: `ForwardLabelRecipe9043.kt:35` (`edgeNet9043`); `ForwardReturnLabeler7731.kt:2411` (target calculation) and `:2417` (learner call); `EdgeModel8537.kt:70` (retained target reader) and `:112` (model epoch). Final source inventory must refresh line numbers after integration. Receipt: `9465-evidence/ordered-label/manifest.json` and `witness.log`.

## Required additive implementation

1. **Introduce a separately identified ordered recipe in the existing label owner.** Freeze the original full mint, lane, setup, decision and entry clocks, price source, return basis, stop, served keep, partial-sale schedule and exit-policy version. Keep the current recipe and its retained rows readable under their original identity. Do not reinterpret existing coefficients as if they learned the new target.
2. **Replay the actual owners in event order.** The live doctrine requires two distinct compatible marks, not repeated reads of a cached timestamp. Its high pair uses the lower of the two highs, bounded by the position's comparable peak, and both breach observations must cross the same line within the existing 1–30,000 ms pairing window. Preserve LaunchEdge / CoinExit precedence, gross-rung semantics, original cost allocation and the remaining quantity after each partial.
3. **Keep trigger, quote and fill separate.** Record the exact crossing and the requested delay. A bar crossing with no exact intrabar clock yields an interval, not an invented crossing time. A missing delayed quote, insufficient depth, stale mark or incomplete path remains unresolved. Retain original raw prices and unknown coverage.
4. **Version every training and serving consumer together.** Audit the forward writer, retained-row loader, frozen target receipt, model epoch, walk-forward evaluation and serving authority. Apply the same rule to `UnifiedExitPolicyHead`: its historical six-feature vector and stored coefficients lack the new return-basis recipe tag, so changing one input in place would mix incompatible training and inference. Preserve the old model as explicitly legacy while the compatible challenger earns evidence.
5. **Compare against the current owners on the full retained corpus.** Report distinct full-mint/day decisions, original feature availability, adverse and favorable paths, unresolved outcomes, costs, realistic delays and capital occupancy. Preserve the stopped-first controls; a later high never cancels an earlier executable stop. Count whole-position realized returns separately from price excursions and partial-sale returns.
6. **Promote only the verified change.** Require an unchanged-policy reference replay, exact before/after differences, historical test identity preservation, bounded memory and current installed evidence. Report the weekly 25–200% position count and the uncapped >200% tail alongside losses, drawdown and unknown coverage. A source correction or hypothetical maximum is not evidence that the weekly target has been met.

## Status

**N225: reproduced, OPEN.** The source and active consumer are identified and the counterexamples are preserved. A complete compatible model migration is not included in the 9465 repair batch. **N226: OPEN.** The existing exit head's versioned training/serving migration remains a separate obligation. Both retain their original operating acceptance requirements in the full rolling ledger; neither is closed by the other source repairs or by a green build.
