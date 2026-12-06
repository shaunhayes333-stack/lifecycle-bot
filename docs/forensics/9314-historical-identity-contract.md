# 9314 historical test-identity continuity — N24

Date: 7 December 2026, Australia/Brisbane. Base source: `564ff50f6c3e54dd26c7da0952884cef3f5b04e7`. Version remains **5.0.9314 / code 9814**.

## Confirmed failure and narrow repair

Build **47709414130**, job **146271360845**, failed its historical identity comparison after all observed JUnit cases passed. Required XML contains **4,652 tests / 0 failures / 0 errors / 0 skips**; full XML contains **11,514 / 0 / 0 / 0**. Both include all 14 required repair classes and all 132 expected methods. The final workflow failure is a missing baseline identity, not a failing trading assertion. Upgrade and accepted-APK publication were skipped.

The unchanged comparator reported exactly one missing identity. Its replacement already executes and passes in the full XML:

| Class | Historical identity | Required replacement |
| --- | --- | --- |
| `com.lifecyclebot.engine.Aate7869SpecialistExecTest` | `pendingAttemptBindsByMintAndIsConsumedOnce` | `pendingAttemptBindsExactPositionAndRemainsReplayableUntilItsOriginalExpiry` |

The repair adds this pair to the existing `RENAMED_TESTS` map in `ci/unit_regression_delta.py`. It preserves the ten existing mappings and the comparison functions. The replacement must be present and pass; the map does not excuse a missing, failing or skipped replacement. `ci/test_unit_regression_delta.py` adds a concrete fixture that inherits the existing four behavior controls, avoiding duplicate comparison/assertion logic.

The application test, its stronger exact-position/expiry assertions, production code, workflows, version, all 30 locked rules and frozen `ci/baselines/8089-unit-results.json` are unchanged. The baseline remains main `32ec87f7a0daaeb690559e27aa7f60984b643ebe`, Actions `38437811388`, SHA-256 `2fcef2e03b883801dcc413c68341eeb9d4245e7753c652a9d2a96b51bad297b2`. This correction adds no test exclusion and does not alter the expected application behavior.

## Exact evidence and reproduced result

The retained artifacts belong to `564ff50f6c3e54dd26c7da0952884cef3f5b04e7`. ZIP digest, size, metadata identity, paths and CRC were independently checked. Artifact-inspection acceptance describes its own evidence category; it does not override the failed Build.

| Evidence | Artifact ID | ZIP bytes | ZIP SHA-256 |
| --- | --- | --- | --- |
| Required XML, Build 47709414130 | 16013764042 | 922,758 | `90cb5c406d94d06cbd6fe0eae024dd127caf9007c2259f9d3dd645c7ca00c1f9` |
| Full XML, same Build | 16014521800 | 4,685,929 | `d30b0e2a78925c458f2afd0ead764447dd6cf09276250b28d316090af2abe4dc` |
| Runtime 47709414102, `runtime-logcat-7768` | 16014745174 | 20,793,269 | `0897ef9f869e341829e64f950c624eb3ea075cf5d6744b0521033cbf3d7be0ae` |

The corresponding inspection JSON SHA-256 values are:

- Required: `7449064c45a7f8f0c62a6a63b1fbdc113530c2c9bac108cbfe0f17e2a5a145a8`.
- Full: `eef7c4b8c875b4b202fc875fbd665275244f18d029965786dad56d735cdc16c1`.
- Runtime: `3a591d37f02531fd19bbd65943770360df74b3a7a2b8b9f880db513a7bf1892a`.

They are retained under `/workspace/scratch/49e408b8992d/validation/ci9314-android`. `full-gate-failure.json`, SHA-256 `9398ed31f13191ff8a35b08faed6cead2c55dcd2aa980bcdb9b984aacf785450`, binds the actual job log, frozen checker/baseline and same-XML replay. Its log shows the one missing identity followed by exit code 1.

Local validation uses the downloaded full XML without modifying or synthesizing its results:

| Check | Observed result |
| --- | --- |
| Original checker against full XML | Exit 1; 11,514 tests, zero failed assertions, one missing identity, zero skipped baseline tests |
| Repaired checker against identical full XML | Exit 0; 11,514 tests, zero failed assertions, zero missing identities, zero skipped baseline tests |
| `python3 ci/test_unit_regression_delta.py -v` | 8/8 pass: four retained controls plus four exact-mapping controls for pass, missing, failure and skip |

The Python controls are separate from the Android counts. Receipts are in `/workspace/scratch/49e408b8992d/validation/baseline9314`: `baseline-full-xml.txt`, `current-full-xml.txt` and `focused-controls.txt`. `receipt.json` has SHA-256 `262c843418c8cc86fdff708c793636365e86f9b5fdd688c22caa0d9adc0dd61a`; `final-manifest.json` has SHA-256 `ae2523c6711b1c7f93f398a811876d6e9743595bf7f125aea7af4756a8f1c689`. The repaired checker SHA-256 is `8430b65258ec02552b03026362257efb900db5a9dd1cd500217791c350370dcf`; its Python test file is `d9731cbacbc99c8b48f3deda1dd26afa4ad1a12163ddd0d32d95c4e63ba54fd4`.

## Runtime and remaining acceptance

Separate exact-source Runtime **47709414102**, job **146271360911**, passed its API 30 debug/PAPER witness: **150,626 ms**, **23 new identified PAPER buy tickets**, zero unidentified committed receipts and **seven device checks**. Pending-checkpoint status reports no blocked read, restore failure, write refusal or dirty checkpoint before or after restart; the later process reports 1,926 restored observations. Those functional checks do not establish complete historical-data reconciliation.

The pre-restart report remains critically degraded: **77% reported cumulative blocking GC**, **512/512 MB heap (100%)**, **9,522 ms average cycle**. Its heard-to-decision acceptance population is **693 = 355 completed + 296 waiting + 42 never**, with **p90 528.6 seconds**. That percentile includes unfinished observations. The report advertises 727 seconds uptime; the separate 36-second restarted process reports 24% cumulative blocking GC. Different process durations do not establish an improvement. These emulator observations neither explain the phone's GC cause nor demonstrate timely live protective execution or after-cost profitability.

N24 extends the register to **111 current IDs / 47 historical rows**, preserving every preceding row and all 30 locked rules. Publish the exact correction and require its own successful required/full comparison, release identity/signing/security, predecessor upgrade and runtime gates before any accepted APK is delivered. The successful local replay does not retrospectively accept `564ff50` or satisfy the successor's gates. Phone installation, funded LIVE behavior, latency, full learning continuity and economic outcomes remain open.
