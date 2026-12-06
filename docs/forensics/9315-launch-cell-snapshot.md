# 9315 fresh-launch cell snapshot allocation

Date: 7 December 2026, Australia/Brisbane. Parent source: `698501717584c702f090f045c139ed9c878bb330`. Audit item: **N25**, related to the still-open R01/R04/R05 runtime work. The complete register retains **112 current findings/checks, 47 historical numbered rows and 30 locked rules**.

## Reproduced owner work

`FreshLaunchSelector7737.cellSnapshot` obtains the owning Cell and, under its existing monitor, constructs a new Cell by encoding the first to comma-separated text and immediately decoding that text. The method serves native launch reads, entry shaping, refusal/overturn evaluation and status snapshots. Its returned object must remain detached from the mutable owner.

The decoder appears in 0.7% of sampled running stacks in the completed `564ff50` runtime. That is a sampled stack share, not an allocation share. The actual pre-restart report is in artifact **16014745174**, `device_checks_8418/report_before_restart.txt`, SHA-256 **`92a4e8b18212c95c5380d778a23a4b369d5b6b2ac39f9efb3353e72cf9a1b462`**. That report's severe GC identifies a reason to inspect the path; it does not prove the path caused the severe GC.

The parent owner file has SHA-256 **`acddeaf75d9d489b9b1ce385d689e8eaff48ccdc2243047d22e16f6862b3ca99`**. A bounded host probe compiles its complete Cell class, actual snapshot method and actual overturn/refusal/Wilson/ladder consumers. Supplied boundaries are the owner map, restore-blocked flag, constants and explicit install/read entrypoints. This is not a full Android application run.

## Repair and preserved semantics

The existing Cell now shares numeric acceptance and assignment between its text decoder and a detached scalar snapshot. The owner still takes the same cell monitor. The hot read creates the independent returned Cell without first constructing a text representation, split fields or parsed numeric wrappers. No cache or alternate trading formula is introduced.

Validation is load-bearing. The original snapshot ignores a false decode result and returns a fresh zero Cell; that fallback is preserved. A legacy serialized cell omits several fields and its decoder recomputes others; the scalar path preserves that normalization rather than blindly copying every mutable field. Counts, bounds, finite-value requirements and derived decision arithmetic retain the same acceptance conditions. Signed zero and exact finite Double values remain equivalent. A failed decode of a populated Cell remains atomic and leaves its prior state untouched.

Persistence continues to use the existing text format and decoder. Setup keys, thresholds, learned sample minimums, costs, safety gates, observation windows, holding plans, partials and exits are unchanged. The shared implementation replaces the redundant work in the existing owner; it does not add a parallel snapshot cache or another learner.

## Bounded reproduction

The frozen probe at `validation/cell_snapshot9314` passed **990 snapshot comparisons** and **20 populated-decoder cases**, including valid current and legacy rows, invalid counts/sums, integer boundaries, subnormal and extreme finite doubles, signed zero, NaN and infinity. Returned fields and derived numeric values are compared by raw Double bits; the actual downstream decisions agree. Snapshot and owner mutations remain isolated.

A concurrent probe uses one writer, four readers, 3,000 updates and 12,000 snapshot pairs under the actual existing cell monitor. Every snapshot corresponds to one complete owner state and reader mutation does not reach that state. These are probe observations, not 13,010 independent Android tests.

One warmed host JVM run measured the calling thread's allocated bytes with an escaping returned object and 20,000 calls per fixture:

| Fixture | Original allocated bytes per call | Repaired candidate bytes per call |
| --- | ---: | ---: |
| Default current cell | 2,240 | 80 |
| Plausible report-shaped cell | 2,328 | 80 |
| Precise finite values | 3,216 | 80 |
| Legacy normalization | 1,256 | 80 |

The report-shaped fixture uses reported n=9/n15=11 and rounded rates as a plausible shape; it is not a recovered original serialized cell. The report has 32 cells but no snapshot invocation count. These results cannot be multiplied into saved runtime bytes, attributed to the broad Toolkit meter, or presented as Android/ART savings. They do not establish recovery of OPSEC, FOLD, the original two armed windows or overall GC.

| Frozen local receipt | SHA-256 |
| --- | --- |
| `source-manifest.json` | `39d43897c7b90ef06578fe67740a8c8592211885635c3dce78d34f96d650de9a` |
| `results.txt` | `e72e01669d23bf8e0939a5428fc41c0946f48fb9334b0af633d302533aa26fa3` |
| `READ_ONLY_FINDING.md` | `1aa9f6ebe155fd3e87e6040afe3ee5dd0a06fca76957bd3061c18a773c2eb10f` |

The original probe remains unchanged. The final integrated owner/test hashes and focused test results belong to the separate 9315 source-validation manifest and final exact-commit release receipt.

The integrated owner SHA-256 is **`ca9303e9d0ed9996c91f43d6a5226b4ebb010f6b1c09b27f60d9df2e4c138d17`**; the eight-method test file is **`4abfafdde304e02401ead4376c47bd489747b51ce5455dd7c03e427a5dd87ebd`**. The local integration manifest is **`afb82da8fbe43cb5a7b84c25cef4a087b294aa768b27085a0bda416fcc1fd79e`**, with the detailed owner/test receipt **`b3cb259d6b7d56b64955e694d4db87dadc9f777e0194039bc29358df5b8d7544`**. Its normalized body comparison verifies that the integrated Cell/snapshot match the measured prototype apart from helper names, internal visibility and documentation; no second allocation run is invented.

Seven actual-owner semantic methods pass against both the frozen original and integrated owner in separate local production/test modules. The eighth method uses real Mockito to make the old encoder call fail; that dependency is declared in the Android module but unavailable in the local harness. The local extraction explicitly excludes only that method and its Mockito imports, supplies no fake library and claims only seven executed methods. All eight repository methods remain mandatory in Android CI. All 25 existing static gates pass on the integrated owner/test source; these checks are separate from Android execution.

## Remaining acceptance

The new Android regression class executes the actual production snapshot and decoder, preserving the existing tests. Host allocation counters remain only in the local probe; Android JUnit does not import a host management API or use timing/allocated-byte thresholds. The required selector adds `Aate9315` while retaining every earlier selection. The full historical comparison and frozen baseline remain unchanged.

Require the delivering 5.0.9315/code 9815 commit's own complete required/full tests, signer/security checks, signed-release upgrade, current runtime witness/device checks and accepted APK hash. The parent 9314 results remain separate evidence. Same-work ART measurements and the owner's installed-phone traces are still required before closing allocation or latency targets.
