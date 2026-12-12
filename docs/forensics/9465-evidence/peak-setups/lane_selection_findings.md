# PEAK classification repair and lane selection audit

## Status and scope

The pending 9465 change repairs a specific information loss in `LanePlaybook7907.evaluate8084`: the classifier previously removed **every otherwise firing setup** when the coin was at least 80% above its observed low and at least 0.88 of its observed high. Those measurements still identify the PEAK timing band. They no longer falsely imply that the individual setup predicates did not fire.

The original branch and reason are retained as superseded source beside the repair. No setup predicate, timing threshold, lane envelope, static retirement, current-token setup validation, safety check, route/depth requirement, execution economics, or profit target changes in this repair. A matched setup remains a candidate fact, not an instruction to buy. The retained losing control regains its firing identities too and still faces the same admission authorities.

Baseline repository is `f08f4a02466ffa306dc793c0b90671837f9abeec` (9464). The before-classifier snapshot includes the separately approved supplied-feature-clock repair, so the comparison isolates the PEAK branch. The current installed report is `aate_pipeline_20261213_043237_003.txt`, version 5.0.9464 at line 31. Pending code is not evidence of a new installed build or profitable fills.

## Exact production and test anchors

Paths below are relative to `aate_9465/lifecycle_apk/app/src`.

| Owner | Anchor | What is established |
|---|---:|---|
| `main/kotlin/com/lifecyclebot/engine/cortex/LanePlaybook7907.kt` | `evaluate8084`, line 1427; superseded branch at 1448 | Existing predicates are evaluated first. Envelope and 8383/8555 retirements continue to apply. The PEAK-only clearing branch is superseded. |
| Same file | `decide8084`, line 1470 | A chosen setup must be in the fired set; no fire, incomplete data and classifier error retain distinct outcomes. |
| Same file | `timingBand8094`, line 1676 | PEAK timing measurement is unchanged. |
| Same file | `classify8084`, line 1357; cleanup line 1393 | Existing cache and reclassification wiring are retained. The 4,000-entry cleanup trigger is not a hard capacity limit. |
| `main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt` | `firedSetup8535`, line 79; native named check 556; CORE check 665 | Current matched identity feeds the native bridge. CORE can no longer lose all names solely to this PEAK mask; native eligibility is still required. |
| `main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt` | current predicate/executable validation 2455; safety 589; structure 611; critical inputs 1015 | The adapter revalidates a setup on the current full mint's features. A historical FAVOUR cell cannot fabricate a firing setup. Safety, structural state, economics, price freshness, route and depth still act. |
| `test/kotlin/com/lifecyclebot/engine/Aate9465PeakSetupTruthTest.kt` | tests at 39, 57, 67, 78, 86, 107, 120 | Seven focused actual-owner tests pass. |
| `test/kotlin/com/lifecyclebot/engine/Aate8555LaneSweepTest.kt` | line 30 | The old source pin is preserved as superseded and now requires measured PEAK timing with the classification repair. Other lane sweep tests remain. |

`peak_manifest.json` records the exact source/test hashes, saved before source, evidence files and runnable commands. Host tests extract the actual relevant Kotlin owners, not a Python reimplementation of the predicates. Full application compilation/CI remains the integration owner's gate.

## Two identified coins and their clocks

The same existing early-launch predicate family appears in an observed runner prefix and an observed losing prefix. Their frozen dataset/research recipe fields match. Research's full grading horizons differ from the 15-minute dataset horizon, so complete endpoint labels are not pooled.

| Item | Observed runner prefix | Matched losing control |
|---|---|---|
| Full mint | `4tzyR5mUjL87xe2oUWSfjBWEY9upzdv3gR2w9rthpump` | `8fpi6HJDVP8bZ4tb6pCdouz9czqVD7LYuVMRWVa3pump` |
| Lane / decision | SHITCOIN / `1796969900360` | SHITCOIN / `1796991641573` |
| Brisbane time | 11 Dec 2026, 16:18:20.360 | 11 Dec 2026, 22:20:41.573 |
| Dataset / research line | 14664 / 54662 | 20222 / 80552 |
| Current age / cap / liquidity | 0.0641 min / $3,905.17 / $963.60 | 0.137 min / $2,899.16 / $590.88 |
| Runup / current-to-peak / drawdown | 96.501% / 0.990868 / 0.913179% | 80.3047% / 1.0 / 0% |
| Buy pressure / 5-minute change | 95.2675% / 98.3119% | 100% / 80.3047% |
| Observed short tape | 11 buyers; 4.6136 SOL net; velocity 3 | 18 buyers; 0.5055 SOL net; velocity 4 |
| Original research entry clock | `1796969908178` | `1796991650189` |
| Prefix target/stop ordering | net +25 at `1796969920000`; net +100 at `1796969936304`; eight-mark prefix ends `1796969945000` | original stop 15 at `1796991694523` before any net +25; ten-mark prefix ends `1796991697581` |
| Actual classifier change | empty matched set → seven preserved existing names | empty matched set → the same seven preserved names |

The seven SHITCOIN names are FAST_CROWD, FRESH_LAUNCH_MOMENTUM, MICRO_CAP_IGNITION, BREAKOUT_RUNNER, TX_VELOCITY_BREAK, BUYERS_DOMINATING and NEW_HIGH_PUSH. ACCELERATING_TAPE also passes its raw predicate in both cases but remains excluded by the untouched 8383 retirement. The envelope passes both rows. Their research receipts show native readiness and `NO_TRIGGER`; the host corpus projection lacks some observation metadata and can express the old empty set as DATA_INCOMPLETE instead. The exact reproduced defect is the erased firing set, not equality of every historical terminal string.

The runner also appears in CORE at dataset 14682 / research 54676 with `NATIVE_CORE_NO_NAMED_SETUP`. The fixed classifier makes its existing current names available to that native check. It does not prove which name a historical learned ranker would select, that all other native checks pass, or that an order would fill.

Later research marks have gaps. The runner's later stop lies outside the contiguous prefix; its largest later gap is 540,749 ms. The control's later gap is 222,767 ms. Prefix crossings are evidence of a current opportunity/control distinction; they are not completed delayed-execution returns or wallet profits. No +10-second target-exit replay is asserted from barrier-only rows.

## Complete actual-owner corpus comparison

All 57,900 dataset rows were read and replayed. The matcher, menus, envelope, static lane floor constants, retirement horizon logic, classifier and decision owner come from the current Kotlin source. Ranking/book access uses an explicit first-item fixture; it is not a replay of a historical learned book. Unknown/unexported private inputs remain unknown. Opportunity counts include only executable predicates whose required inputs are exported.

| Comparison | Count |
|---|---:|
| Unchanged matched sets | 56,105 |
| Changed matched sets | 1,795 |
| Changed physical rows with a fully exported executable predicate | 1,397 |
| Unique `(full mint, lane, decisionMs)` among those rows | 1,389 |
| Distinct mints among those identities | 450 |
| Restored executable predicate references | 4,447 |
| Other changed rows, excluded from opportunity totals | 398 |

Every changed row is asserted to have had PEAK timing, a passing envelope, and an empty baseline matched set. Timing and envelope outputs are identical before and after. The 398 excluded rows can contain quality-only or incompletely exported predicates; they are not counted as additional executable opportunities.

For the 1,389 unique supported decision identities, 813 have same-recipe LIVE witnessed prefix evidence. Of these, **121** show net +25 before the original stop, **180** the original stop before +25, and **512** are unresolved. At net +100 the corresponding counts are **28**, **232**, and **553**. The +25 target cases involve 35 distinct mints; stop-before-25 involves 61; unresolved involves 189. Category mint counts overlap because the same mint can be observed across lanes and times. The +100 target cases involve nine distinct mints. None of these numbers is a count of extra trades or realised wins.

The remaining identities are 217 with no exact research match, 271 without prefix evidence, 87 with missing/different frozen recipe, and one other runtime mode. Runtime mode 9286 and trading mode 9347 are retained separately; absent 9347 mode is not inferred.

| Decision date, Brisbane | Unique supported identities | +25 before stop | Stop before +25 | Unresolved prefix | +100 before stop |
|---|---:|---:|---:|---:|---:|
| 11 Dec | 860 | 61 | 105 | 336 | 12 |
| 12 Dec | 446 | 55 | 71 | 133 | 16 |
| 13 Dec | 83 | 5 | 4 | 43 | 0 |

The table omits nonmatching/missing-prefix/recipe categories from its outcome columns; those columns intentionally do not sum to all identities. These are retained-bank observations, not all-Solana coverage. No strategy thresholds or profit objectives were fitted to these cases.

## Controls, runtime cost and acceptance

Seven host tests cover: the exact runner and losing control; CORE's existing named predicates; no-fire fading tape; missing current breakout witness; unchanged envelope/other retirements; unsafe/frozen/unsellable or missing depth/route/price, stale price and weak economics; and the coin's own RUG_PRONE/binding SHEET_AVOID state. Both coins still refuse or defer under the corresponding control. Admission proof/book fixtures are explicitly injected boundary conditions, not historical execution records.

No new map, history, persistence format, model invocation or I/O is added. Preserving matched lists and diagnostic reasons does retain more objects than replacing them with empty lists. An OpenJDK 21 Instrumentation graph measurement with compressed references, all reference fields accessible, and 4,000 distinct affected classification keys measured **961,104 bytes before and 1,537,424 bytes after**, a **576,320-byte** increase. This is a deliberately dense affected-frame host fixture, not measured Android heap, a universal maximum for all setup combinations, or a hard cache bound. Existing cleanup removes entries older than 60 seconds only when its size exceeds 4,000. The runtime tradeoff must remain visible beside the semantic repair.

`peak_tests.log` is 7/7 green. Full-app CI and installed-phone runtime/trading receipts remain required. The four latest exact hunter picks in the 04:32 report each have `candidateRows=0` and independent native first labels; this change is not claimed to reach or fix those four picks.

## Unchanged authority and open lane work

All twelve buyers are enabled, alive and execution-eligible in installed report lines 1232–1243. That demonstrates access, not successful execution. Native and candidate counters use different cohorts; they must not be turned into conversion rates. `lane_runtime_matrix.csv` keeps the separate counts and source lines.

The static 8555 table and lane envelope remain unchanged. The older 8383 table has existing early-family and grading-horizon exceptions, so a literal table membership is not always an active exclusion. The 8555 table is direct membership. It mixes documented scope contradictions with fixed historical cohort conclusions; those require separate current-token and target-recipe examination.

Examples that prevent simplistic removal: MOONSHOT `C226q5bDJ4QM7TRyK1fQSfD58Xd5HbteHvBJm8Ejpump` has a retired IGNITION_5M alternative but an active LAUNCH_CONTINUATION and native readiness; its +100 prefix therefore does not establish that the retirement caused a missed order. The MOONSHOT losing control `NmY8NBQGEwNCUVwdyRHNskbWrr7nb633nf2j5P5pump` retains BUYERS_DOMINATING while BASE_BREAKOUT_FLOW/IGNITION_5M are retired, and reaches its original stop before +25. A BLUECHIP TREND_PULLBACK case at approximately $19k cap is still outside that native lane's $1m scope. DIP_HUNTER's FIRST_DIP_BOUGHT age of 3–20 minutes conflicts with its native two-hour minimum. None justifies enabling an incompatible setup.

Downstream routes are not all target-backed. `GateOutcome8418.doorProtects8715` reads the target book. In contrast, `LaneAuthority8577.memeEntryRefusal8626` still calls legacy `selectionGateRetired8696`, and the latter reads endpoint retirement evidence. The PEAK repair does not resolve or conceal that distinction. Existing per-coin/native exemptions and current-state checks still apply. Exact compatible target-band work belongs in those existing owners after recipe/clock compatibility and actual before/after controls; no unvalidated ranking model or new live authority is added here.

The separate SetupBand cell-completeness proposal remains **OPEN / MEASURED and unshipped**. Its two production owners are restored to baseline, with the proposal, tests and full-corpus/heap receipts preserved. Its added counts produced zero new PAYS cells and did not justify memory growth on the current phone.

## Reproduction files

`make_library.py` / `run.sh` extract and replay raw predicates; `join_replay.py` preserves exact research recipes and prefix clocks. `make_classifier.py` / `run_classifier.sh` build the actual before/after classifier; `compare_classifiers.py` verifies the full comparison and writes receipts. `test_peak.sh` runs seven focused owner tests. `measure_peak_heap.sh` runs the before/after retained graph fixture. `classifier_comparison.json`, `changed_opportunity_receipts.json`, `peak_exact_case_receipts.json`, `prefix_distinct_mint_counts.json` and `heap_summary.json` contain the numerical receipts. All timestamps in this report are Australia/Brisbane unless explicitly epoch milliseconds.
