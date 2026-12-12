# 9465 candidate authority repair and rejected SetupBand proposal

Baseline: `f08f4a02466ffa306dc793c0b90671837f9abeec` (5.0.9464). This is the owning agent's evidence fragment for integration, not a claim that an APK is installed or that target weekly returns are achieved.

## Included: one existing SHEET_AVOID authority throughout CandidateAdmission

`CandidateAdmission8136.kt` resolves whether SHEET_AVOID binds once per decision and reuses it in `bestSetup8153`, native phase/reclaim witnesses, alternative pivot and final refusal. Before the repair, the early selector excluded AVOID even when the final door callback was advisory. This could erase a supported fired setup before the existing R109 authority was consulted. The runtime callback preserves PerCoinTruth/native qualification and also requires the existing GateOutcome target record for this one door. The exact producer key is `CANDIDATE_ADMISSION_8136_SHEET_AVOID_8323`, normalized by the actual FdgGate owner to `ADMISSION8136_SHEET_AVOID_8323`; the short name addresses a different target book. The existing advisory producer keeps observing the door. No GateOutcome producer, threshold, exit, risk or sizing rule is changed.

Actual owner anchors in the working file: memoized authority 564–567; phase witness 533–539; reclaim witness 548–555; selector/witness reuse 655–662; final pivot/refusal 759 onward; bestSetup 1165–1176; runtime composition 1265–1289; exact reason constant 1490. Upstream current features and predicates remain at 2454–2460; fired records 2509–2513; band overlay on those IDs and current cap/liquidity/age/mode 2687–2691.

### Verification and honest scope

Seven focused host JUnit tests pass. They execute the actual Candidate decision methods, the complete actual GateOutcome book owner, and the actual FdgGate key function. Android persistence/tape/provider boundaries are service adapters; PerCoinTruth's app-null test-process contract is represented as binds=true/certified=false. The production tests also remain in the repository for the complete build. A host result is not an Android installation result.

Tests cover advisory and binding AVOID, unchanged hard safety, missing executable price, one authority read, correct pivot, phase and reclaim witnesses, endpoint-versus-target book, and short-versus-wrapped target key. The added FAVOUR controls prove that a sheet label cannot fabricate a fired setup record, cannot supply an absent own record, and cannot overwrite a known weak current move or bypass safety/missing price. Current-metric predicates themselves are unchanged. `sheetFavour8323` still requires the fired setup's own >=20-label positive nonsuspect record; that pooled prior is not a wallet execution receipt.

The separately retained 10-case baseline→fixed boundary replay has three terminal changes (two DEFER→ADMIT and one reclaim REFUSE→ADMIT), one corrected alternative pivot, and six unchanged controls. Two identities are the retained runner `HZfzVNqr87qi7JLmzBFXXrR4e52H4h5w9P7jcq4hpump` and losing control `DQcsAX9sepoiMbGtQb6cNLq3tbJaUxvztZFovVCHpump`. Their injected pooled records are explicitly boundary counterexamples, not reconstructed historical candidate snapshots or proven profitable trades. The exports do not retain all the exact candidate sheet/proof/economics state required for such reconstruction.

## Not included: SetupBand cell completeness — OPEN / MEASURED

The full actual-owner replay reads all 204,213 lines (13,022 seed + 191,191 current research), using the existing LanePocket native horizon/late/pseudo-lane filters and actual ResearchRows.rowNet8983. It has 62,120 native-horizon eligible rows and 56,811 finite current rowNet observations. No diagnostic tpNet or old managed outcome replaces this input.

Baseline: 19,416 independent lane/setup/coin groups, 62,557 cell contributions, 8,167 cells. The proposal retains full mint equality and exact decision/entry/horizon/runtime/trading-mode/recipe/outcome identity, and permits the same coin to contribute once to each compatible new cell without counting repeated decisions as new independent coins in the same cell. It restores 1,388 dimension contributions across 882 rows (302 cap, 274 liquidity, 271 age, 541 mode), producing 63,945 contributions / 8,195 cells. Every stat field of the compact representation exactly matches the first object-based proposal on this corpus. There is no identity clear on the corpus. Compatible unknown→known mode completion is covered by a focused test; the full retained corpus has zero same-decision completions, so this scenario is not represented as observed live damage.

**There are zero new PAYS cells.** Eleven cells change LOSES→UNPROVEN and ten UNPROVEN→LOSES. Existing paying behavior and target authority remain distinct. These are research attribution changes, not demonstrated new profitable selection policy, not a current target-exit backtest, and not evidence of hundreds of paid winners per week.

### Why the proposal is excluded

All graph sizes below are host JVM Instrumentation traversals of SetupBand static roots, with identity-based traversal and zero inaccessible reference fields. They are not Android heap measurements.

| Representation / workload | Retained bytes | Objects |
|---|---:|---:|
| f08 baseline, full corpus | 1,905,952 | 32,760 |
| Rejected object draft, full corpus | 21,629,744 | 574,120 |
| Compact proposal, full corpus | 6,214,528 | 82,879 |
| Compact proposal, configured occupancy fixture | 22,378,832 | 475,600 |

The compact proposal still adds 4,308,576 bytes (~4.11 MiB) over baseline on the real corpus. Its 20,298 receipt objects alone retain 1,623,840 bytes; primitive identity/receipt arrays retain about 1.57 MB. It retains exact full mint strings and shared entry/recipe templates. The original source rows remain on disk. With current phone memory reported around 430/512 MB and no newly PAYS cell, this additional heap is not justified as a release improvement.

The capacity fixture uses synthetic identities/setup names solely to fill 39,322 coin slots, 65,536 receipt slots, 30,000 stat keys and 39,322 distinct 44-character mint strings. It uses the real accepted corpus's receipt templates (4,305 shared strings, 665,874 characters, largest 579 characters), reaches all three configured count limits, and performs zero clears. This demonstrates maximum configured occupancy with this real template vocabulary; arbitrary future string lengths are not a byte-level hard cap. The old cumulative-statistics/identity-clear behavior is preserved in the proposal rather than subtracting an evicted cohort. Idempotence is explicitly scoped to the retained identity cohort, not claimed unbounded lifetime exactness.

The proposal passes 14 host tests: seven new identity/basis/unknown-mode/mint-collision/nonfinite/capacity cases plus seven existing SetupBand tests. Exact receipts, sources, clean patch, complete replay output and measurements are preserved under `preserved_setup_proposal/`. `SetupBand9342.kt` and `LanePocket8934.kt` in the shared repository have been restored byte-for-byte to f08, and the new band test was moved out of active CI. This work is OPEN/MEASURED, not DONE.

## Fresh installed 9464 report: no claim these changes fix its four picks

Input: `aate_pipeline_20261213_043237_003.txt`, 806,493 bytes / 3,828 lines, SHA-256 `abfda3e7c0b8c04f2b629b7d3191599b94ed0ab6effe249dbdf39fa470290057`. Installed version is 5.0.9464@f08f4a024 at line 31. The required ranges 301–794, 1250–1400 and 1880–2450 were processed without clipping: 1,216 lines / 407,820 bytes, full text and per-line hashes retained in `analysis_9464_0432_learning/requested_lines_full.jsonl`.

All four current runner picks occur at line 2326 and each full identity/prefix appears nowhere else in the report. All have candidateRows=0, candidates={} and omitted=0. The exported first label explicitly says FIRST_LABELER_VERDICT_NOT_FDG_OR_FILL. This is missing downstream trace; it does not prove no later evaluation or wallet attempt.

| Full mint | Pick time, Brisbane / ms | First exported native label |
|---|---|---|
| J5GxNrV1sfxZWSromYfLZwzr7QLymDbniduJpFAZo9KF | 04:11:15.707 / 1797099075707 | SHITCOIN NATIVE_THRESHOLD_FAIL_SCORE, +4,757 ms |
| FeQH3ijmk2wsyu1Fh8AEruzcFPV1cztPHqxfpvd7pump | 04:10:42.450 / 1797099042450 | QUALITY NATIVE_MCAP_TOO_LOW, +90 ms |
| EpyRvgmBDuwSKHgFk1wMGVomAc3xcdpco9htHVVwqCzn | 04:10:37.350 / 1797099037350 | SHITCOIN NATIVE_THRESHOLD_FAIL_SCORE, +100 ms |
| 7StF5Tfo3KpzujLUyRSarcnkxGZmvZUdApPNKYZhpump | 04:10:12.590 / 1797099012590 | CORE NATIVE_CORE_OWN_ENSEMBLE_BELOW, +2,198 ms |

No exact SHEET_AVOID receipt connects the included Candidate repair to any of those four picks. The parent owns the upstream native/hunter investigation. A first native lane label is not automatically the authoritative rescue host or final buy refusal.

At report line 2235, endpoint GateOutcome booked=51 is distinct from session target booked=0 / noTape=51. A retained target `LIVE_UNPROVEN_EDGE_8536=n1/-9.9%` is neither 51 completed target trials nor a mature SHEET target proof. The retained 24-hour runner section has 175 identities (172 Solana-shaped + three cross-asset IDs), spans mixed prior sessions/builds, and names no SHEET_AVOID in its per-token admission/binding fields. Its aggregate paper SHEET comparisons do not establish a target authority or an exact token cause.

## Reproduction files

- `harness/compile_authority.sh`: actual Candidate/GateOutcome/key host suite; `harness/authority.log` ends `OK (7 tests)`.
- `harness/compile_band.sh`, `harness/test_band.sh`: preserved proposal, actual rowNet/serializer and focused/existing owner tests; `harness/band_tests.log` ends `OK (14 tests)`.
- `harness/run_compact.sh`: complete seed + research streaming replay; `replay_baseline/`, `replay_compact/` retain normalized rows, stats and heap receipts.
- `harness/maximum_band.sh`: maximum occupancy allocation fixture; it is not an economic replay.
- `changed_cell_verdicts.json`, `restored_dimension_rows.csv`, `candidate_before.jsonl`, `candidate_after.jsonl`, `final_b2_manifest.json` retain the exact comparison evidence.
