# 9465 exit telemetry repair: source, evidence and validation

**Local implementation is complete and the focused actual-owner suite passes 44 tests.** This receipt covers the telemetry/export work only. Root owns execution retry behavior, final integration, versioning, Android compilation and release acceptance. No phone result is attributed to this uninstalled source.

Base: `f08f4a02466ffa306dc793c0b90671837f9abeec` (accepted 5.0.9464). Working checkout: `/workspace/scratch/c230fc83bfd0/aate_9465`. Exact source fingerprints and input digests are in `implementation_receipt.json` beside this report.

## Data-derived defects and repaired behavior

### A recovered BTC sale mixed two denominators

The four-row verbatim excerpt `journal_20261213_041118/critical_rows.csv` contains the owner's BTC partial and final receipts, GPT6.3 final receipt and BJL final receipt. It has all original 81 columns and is an excerpt of the 20-row paste, not the complete journal.

BTC is full mint `C5xph2yL6gMdxmuLGxJBkGpmuDFfyi5fqkBNhvL6pump`, recovered position `LIVE_RECOVERED_6686:C5xph2yL6gMdxmuL:runtime`. The final row records raw entry price 0.000566962984, raw exit price 0.001867302486, sold basis 0.022954 SOL and displayed net 0.014663 SOL. These yield approximately **+229.35% raw price return** and **+63.88% net on sold SOL basis** respectively. Its held peak is approximately +64.0%, and its trigger gain +61.14%. Subtracting the raw return from that held economic peak produced the invalid −165.3-point journal comparison; comparing the raw return with the trigger produced +168.21 points. The original actual owners reproduce this mechanism. Using the rounded 64.0 peak in the fixture produces −165.4; the original row's unrounded peak is unavailable, so the test does not force a false rounding match.

The repaired owners compare quantities only when both the return type and the unit denominator match. The held mark owner records existing `costSol / qty` for a SOL-economic return, or existing entry price for a token-price return. A sold slice obtains its unit cost from its recorded sold basis and exact consumed raw quantity/scale, with the stored sold quantity as fallback. A denominator correction or an unknown legacy denominator blanks the derived comparison. It does not rewrite MFE, MAE, timestamps, samples, accepted marks or raw prices. Relative tolerance 1e-9 allows floating arithmetic noise only; proportional partials retain their denominator, material basis changes do not. Matching unit basis does not prove identical trade size, liquidity or fee conditions, and the resulting gap is not labelled pure execution slippage.

The historical BTC CSV does **not** contain a held unit-denominator witness. Therefore the correct legacy output is a blank peak/fill comparison with an explicit unknown-basis status, while the signed receipt's approximately +63.88% return remains separately visible. A controlled matching-unit fixture demonstrates the approximately +2.74-point fill versus trigger result; it is not claimed as newly recovered historical truth. A DL5-shaped cost correction from 0.051900 to 0.052872 at a controlled constant quantity demonstrates why a matching type alone is insufficient.

Source anchors (relative to `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/`):

| Owner | Implemented behavior |
|---|---|
| `truth/PositionDisplayTruth8078.kt:60–85`, `observe` | Metadata-only return type and existing unit denominator; peak execution behavior unchanged. |
| `truth/PositionExcursion8082.kt:24–50`, `observe` | Preserve existing extrema/path; mark revised or mixed basis unknown. Persist metadata through the existing off-lock writer and archive. |
| `truth/ExitReturnBasis9465.kt:18–57` | Finite unit costs, exact sold-quantity preference, matching-denominator guard, and signed receipt net return with no extra fee subtraction. |
| `truth/StopFill9441.kt:39–105` | Same-basis comparisons; exact signature joins; true Trade receipt passed into the bounded status book. A nearby partial or re-entry cannot lend a clock. |
| `TradeJournal.kt:112–199` | Receipt return, conservative comparison, raw evidence and explicit coverage/status columns. |

### Recovered partials remain slices, not invented lifetime economics

BTC's partial records sold quantity 387.589093, sold basis 0.007651 SOL, proceeds 0.012233530 SOL and displayed net 0.004582 SOL. Its final records sold quantity 1162.767280, basis 0.022954 SOL, proceeds 0.037616740 SOL and displayed net 0.014663 SOL. The two displayed net values sum to **0.019245 SOL**; this is explicitly the retained slice sum, not proof of the recovered position's full lifetime.

`truth/JournalReceiptCoverage9465.kt` groups only the exact full mint, position ID, mode and entry clock; reads only signed LIVE_FINALIZED rows at or before the exported row; rejects conflicting signatures/events; distinguishes unknown raw quantities, missing partials and completed quantity chains. Even a controlled fully closed raw chain is labelled `RAW_CHAIN_CLOSED_ORIGINAL_ECONOMICS_UNPROVEN`. It never supplies whole-position net.

`TradeJournal.kt:117–126`, `finalizedPositionNet9295`, is unchanged: whole-position net requires its exact durable terminal with matching position, full mint, mode, economic event and LIVE_FINALIZED state. No missing original BUY, rounded quantity or inferred partial chain creates that authority.

### Multiple sends have their own clocks and reasons

BJL full mint is `BJL6UgRceGFc5JVtX7EPrVQdCbertqNtyVdAFWyHETCH`, position `LIVE:BJL6UgRceGFc5JVtX7EPrVQdCbertqNtyVdAFWyHETCH:74791:4`. Its row preserves **450.409 seconds decision-to-confirmation**, 86.087 seconds call-to-first-send, a 363.473-second first-send-to-final-confirmation span, and two sends. Its rounded execution path shows a much later recovery attempt; it does not retain an exact final-signature send clock.

`truth/ExecTrace9087.kt:67–88,124–215,242–285,428–447` now retains each signature's own send/call/quote/reason and binds confirmation to that signature. Original decision, first send, raw prices and overall delay remain. Legacy multi-send confirmation timing is unknown rather than mislabeled as chain confirmation. The exact controlled two-send test yields a 1,509 ms confirming-signature interval while preserving the 450,409 ms total; that 1,509 is a synthetic regression clock, not reconstructed BJL precision. A single signed legacy send is explicitly labelled as legacy inference.

The submitted caller's reason is a new field beside the original decision reason and canonical journal exit reason. GPT's canonical `LANE_HARD_15PCT_SL_SHITCOIN` and recorded `PROTECTIVE_EXIT_CATASTROPHE_6450_RISKCLOCK` decision are preserved separately, not overwritten. Unknown/nonfinite per-signature quotes and approved prices serialize as JSON null, so they cannot discard an otherwise valid trace or its clock.

## Export compatibility

All **81 original column names and positions** remain the CSV prefix. Seven new execution fields and 12 receipt/basis fields follow them, for 100 columns. The direct prefix regression uses the owner's exact original header, actual ExecTrace/hold/stop column lists and current exporter wiring. New data does not shift downstream consumers' existing offsets. Existing accounting, raw price, fee, signature and economic-event fields remain.

## Validation and limits

- Baseline actual-owner reproductions: **2 passing tests**, proving the old BTC mixed-basis mechanism and old BJL-shaped first-send clock conflation. Log: `baseline/tests.log`.
- Modified actual-owner suite: **44 passing tests**, comprising **21 new tests and 23 existing regressions in 10 classes**. Log: `after/tests.log`; compiler output: `after/compile.log`.
- Actual compiled owners include ExecTrace9087, PositionExcursion8082, StopFill9441, both new pure helpers, JournalQuantity9279 and SellProof9115. The host boundary uses the verbatim production Trade declaration. Android and unrelated service collaborators are boundary adapters; this is not an Android emulator/live-wallet test.
- Existing tests retained: clock, five-second total budget, stop-fill, every-sale hold, off-lock persistence, hold path and fill-versus-quote. Two old clock fixture expectations have explicit superseded-by-9465 comments: unsigned/multi-send segment uncertainty now stays blank while the original first-send and total span assertions remain. No test gate was disabled.
- Added cases cover recovered partials, cutoff before final sale, duplicate/conflicting receipts, foreign mint/mode/re-entry, unknown clocks, raw quantity mismatch, unit-cost revision, proportional partials, old metadata, unchanged peak ratchet, signature ownership, repeated sends, unknown final signature, persisted retry provenance, nonfinite JSON quotes and exact 81-column prefix.
- `git diff --check` passes. Full Android compilation and required release tests remain root's integration gate; no installable 9465 APK is claimed here.

The fresh installed-9464 pipeline corroborates current signed closes but does not establish GPT catastrophe prevention by the narrow retry. Grokia's FAILED_RETRYABLE rung returns do not prove ordinary unsigned provider exhaustion. It also reports stopFill sales=0/measured=0 despite five canonical session closes: the existing in-memory producer is not demonstrated to cover every reconciler close. The journal calculation is independent of that status ring. See `new_pipeline_comparison.md` for exact report lines and full identities.

## Peer review handed back to owners

The root retry review identified a generation-capture race during a long provider failure; root moved capture to liveSellInScope entry and added the original-generation regression. Root owns the remaining callback/finality cleanup.

Hunter review confirmed full-precision continuation, original pick time/identity, no dispatch during restore, per-producing-generation evidence and causal day/label embargo. Three concrete issues were sent to memory_execution and accepted for correction: late paired-market discovery must not credit SOL model authority; a null causal fit must still obey the existing 250-new-row cadence; nonnull continuation arrays must validate their exact dimensions. All three were corrected and covered by the owner's actual-owner 30/30 suite (`implementation_9465_hunter/tests.log`), then read-only peer-checked. Current model read/pin and publication share the Runner monitor; pruning does not acquire a coin monitor, so no new lock-order inversion was found. Normal checkpoint/restart behavior is covered; independently persisted preferences and tape files do not establish crash-atomic exactly-once grading across arbitrary interruption.
