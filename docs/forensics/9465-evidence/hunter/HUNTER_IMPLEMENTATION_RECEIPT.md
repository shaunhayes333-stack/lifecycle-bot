# Hunter 9465 implementation receipt

Baseline: published 9464, `f08f4a02466ffa306dc793c0b90671837f9abeec`. These changes repair restart continuity, immutable producing-model attribution and causal validation in the existing Hunter owners. They do not introduce a different live strategy or claim that the owner's weekly realised target has been met. Files remain uncommitted in the shared integration checkout.

## Frozen implementation

Paths below are relative to `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/`.

| Owner | Changed contract and source anchors |
|---|---|
| `HunterTape9384.kt` | Version 2 retains exact raw Double bits for bars and scored features, lag/source/model generation and original fire identity. It also retains cuts, developer snapshot and open bar. v1 remains readable but missing provenance is UNKNOWN, not fabricated zero lag or SHIPPED. `write` 59–88, `read` 90–125, exact continuation dimensions 116–118, `readArray9465` 131–134, receipt codec 141–165. |
| `RunnerHunter9230.kt` | `onBarClosed` 413 onward freezes the exact live scoring receipt and producing model; snapshot/restore 667–718 restores original remaining fire window without re-dispatch. `grade9230` 807–876 preserves raw labels, routes late-proven paired coins to paired authority and attributes SELF evidence only to the producing full generation. `pruneModelRecords9465` 777 onward retains current, pending and original active-fire producers while bounding inactive records at 64/7 days. Target record fields 734–740 and codec 1079–1095 retain old counts and append a supported denominator. `targetLine9461` 337 onward places that denominator before raw legacy bands. |
| `HunterSelf9462.kt` | `Observation9465` 42 onward retains full mint, exact receipt and feature/target/model identities with separate decision/observation/label-availability clocks. `firstPicks9465` 151–161 counts the first executable receipt once per mint, including unknown selected outcomes. `fitCausal9465` 163–201 groups complete mints by Brisbane birth day, embargoes unavailable labels, checks compatible recipe/market/chronology and uses exact serving features. Original 80-tree training, 800/8,000 row limits, 250-new-row cadence, quantile, label clipping and paying comparison remain. `maybeTrain9462` 203–225 also paces unsuccessful bootstrap fits. Row codec 229–265 keeps legacy rows without invented proof. |

Normal checkpoint/restart grading is idempotent in the tested owners. Preferences and tape are separate persistence mechanisms; arbitrary-interruption crash-atomic exactly-once grading is not established. The Double feature payload at the retained 8,000 × 45 limit is 2,880,000 element bytes, in addition to existing Float vectors and object/provenance overhead. This is an element-size calculation, not a measured phone heap result.

## Final local verification

`run_host.py` compiles the actual three owners and existing FastLaneWindow, plus the unchanged TreeRanker kernel and isolated Android/provider boundaries. Tests compile in a separate module. Final `tests.log`: **30 tests, zero failures**, 0.598 seconds. This is a Kotlin 1.9.24 / Java 21 / JVM target 17 host receipt, not Android CI or phone acceptance.

The tests exercise exact codec round trips and malformed payload controls; actual scorer/grader before/after restart; full identity/hash collision controls; wrong model, market and recipe controls; nonfinite inputs and missing NaN branches; out-of-order receipt clocks and equal-time picks; unknown first selections; current/pending generation retention and inactive eviction; late paired classification; successful and unsuccessful training cadence; positive serving and losing/unknown fallback controls; and preservation of the original fire clock. Existing Aate9384 and Aate9460 cases are included. The two new test owners are `Aate9465HunterContinuityTest.kt` and `Aate9465HunterValidationTest.kt`.

## All retained paths: actual owner comparison

Input: `retained_tape/aate_launch_hour_1796676799686.jsonl.gz`, SHA-256 `c2fe28939a65d57403fffadd526a4ba2d8be8a1820616fccc8a095266dc913f3`. The complete 1,090,995-record census includes 12,607 PATH_8741, 4,137 FACTS_8840, 1,278 TAIL_9241, 1,301 RUNNER_CROSS_9050, 17 VENUE_PATH_9250 and 1,071,655 decision/manifest records. There are no duplicate full path mint IDs.

`full_tape/owner_parity.json` covers all **12,607 paths, 67,090 bars and 30,606 scored moments**. The new lossless codec changes **zero bar values, zero feature vectors, zero pick decisions and zero return labels**. Actual grading before and after restoration has zero mismatches across 381 known pump pick labels; repeating the checkpoint has zero book changes. All 12,457 unknown moment outcomes remain unknown.

The actual old v1 codec rounds every retained bar's values and cannot retain any of the 30,606 scored feature vectors. Holding nominal facts constant, recomputation differs in all 30,606 feature rows and 18,148 of 18,149 known net labels. The median absolute net difference is 0.000002058 percentage points and maximum 0.000132089 points. There are **zero shipped threshold flips on this bank**. The repair's measured benefit is exact continuity and attribution, not an invented selection gain from tiny rounding differences.

Historical shipped model first picks remain 472: 402 known and 70 unknown. Known raw outcomes include 227 losses, 59 in 0–25%, 87 in 25–200%, and 29 above 200%. The largest first-pick raw label is +2,222.5339%; the largest of all scored raw labels is +6,042.9224%. These large outcomes are retained without new clipping. Market cohorts and day/entry-kind counts are in `path_targets_summary.json` and `path_targets_by_day.csv`. The SOL and non-SOL families are separate; OTHER paths participate in codec/feature parity, not pump-model authority.

These are historical ten-second-bar, next-retained-close recipe outcomes. Historical exports lack received-time facts, so zero-lag receipt and nominal cut availability are explicit fixture assumptions. They are not observed live fills, complete S10 delay evidence or a weekly profit forecast.

## Actual learner comparison, with known denominators

The actual fixed owner and its retained historical control were run on 27,069 unpaired SOL feature rows. Paired 2,960 rows and OTHER 577 rows are reported separately and do not train unpaired SELF. Every output row retains the full mint, decision, market, entry kind and uncapped raw outcome in `actual_self_selections.tsv`. Summary counts below are unique first selections; unknown members stay in the selected denominator.

| Experiment | Selected | Known | Unknown | Losses | 25–200% | Above 200% | SELF served? |
|---|---:|---:|---:|---:|---:|---:|---|
| Existing row-70% split, known 8,000 window | 215 | 215 | 0 | 125 | 46 | 12 | No |
| Corrected same known 8,000 population | 210 | 210 | 0 | 134 | 42 | 8 | No |
| Corrected retained 8,000, including unknowns | 274 | 182 | 92 | 117 | 33 | 6 | No |
| Offline full Dec 7 birth-day holdout | 790 | 576 | 214 | 361 | 126 | 25 | No |
| Offline full Dec 8 birth-day holdout | 291 | 180 | 111 | 110 | 37 | 8 | No |

The original fitter's published comparison counts 476 passing rows, while these represent 215 first executable mint picks. Its raw mean comparison is SELF +19.2396 ±4.5363 versus SHIPPED +42.9888 ±11.5463, so it does not serve even before correction. On the corrected same-known population, SELF is +12.8978 ±6.9028 versus SHIPPED +45.3356 ±24.2952. The corrected retained population including unknowns has SELF +6.5761 ±5.6444 on 182 known selections, plus 92 unknown selections. No measured bank candidate passes the original no-worse-than-shipped condition. The model defaults remain SHIPPED; no threshold is promoted.

The corrected same-known training split is 4,907 rows / 1,595 mints versus 2,162 test rows / 744 mints. Last training label time 1,796,651,988,000 precedes first held-out decision 1,796,652,010,000. Retaining unknown rows changes the observed retained population, so that comparison is identified separately rather than presented as a pure split-only gain. Full-day experiments deliberately retain every test mint; their test population is larger than the runtime 8,000-row window. Full per-day and first-bar/level counts are in `actual_self_targets_by_day.csv`.

A controlled actual-owner positive fixture demonstrates that a complete paying unique-mint/day comparison can serve SELF. Wrong-recipe, paired, losing and unknown controls retain the existing default. These fixtures prove the serving path remains functional; they are not trading returns from the bank.

One additional proof condition is explicit: the new fitter will not promote an incompletely observed SELF/baseline/SHIPPED comparison. Unknown first picks remain represented, instead of being replaced by later winners or silently dropped. Sparse labels can therefore prolong the existing SHIPPED fallback. This condition is about challenger evidence; it adds no trade refusal. It does not change serving in the measured bank because the original comparison already fails there.

## Target alignment remains open

The learner still fits mean regression with training labels clipped to [−30%, +150%]. Its serving comparison remains mean/standard-error based, rather than directly maximizing weekly counts of realised 25–200% winners and preserving very large tails. Raw grading and reports retain uncapped outcomes, but that does not remove the existing training objective's cap. Hunter's historical R10-style replay is not proof of the current live exit doctrine's realised return. The broader raw-path→label→learner audit is continuing; this implementation must not be presented as completing target alignment.

## Reproduction and remaining acceptance

Run `prepare_full_tape.py`, `run_host.py`, `run_full_tape.py`, and `run_self.py` in this directory; the two summary scripts consume saved full outputs. Frozen source and artifact hashes are in `final_sources.json`. Exact-head Android regression, signed APK/upgrade gates and installed-phone timing/trading evidence are separate integration obligations owned by the parent task. The newest 9464 phone export proves 113 tape restores and 12 late, un-dispatched picks, so the repaired provenance is relevant; it does not prove these changes recover any particular missed live trade.
