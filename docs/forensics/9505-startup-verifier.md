# 9505 startup verifier repair

## Observed failure

The owner reported on 14 December 2026 (Brisbane) that AATE no longer loads. The latest saved phone capture is 9498 and predates the report; it does not identify the installed failing version. Independently, the exact 9504 release APK at `d13dba6dd8ecd444e0d7af68805e0c437a42769d` fails its mandatory Android 35 upgrade/startup check.

[Build 49157788825](https://github.com/shaunhayes333-stack/lifecycle-bot/actions/runs/49157788825), job 151219283423, passes compilation, signing, required regressions and historical tests. After installing over accepted 9497 and entering the preserved PIN, the service loads FinalDecisionGate and fails:

```text
java.lang.VerifyError: Verifier rejected class com.lifecyclebot.engine.FinalDecisionGate
FinalDecisionGate.evaluate: [0x6B43] copy1 v60<-v320 type=Undefined cat=3
at com.lifecyclebot.engine.BotService.startBot
at com.lifecyclebot.engine.BotService$deferStartUntilServiceReady6516$1.invokeSuspend
```

The evidence is the run's `release-art-evidence` artifact 16696077075. The failing APK is an unverified artifact, not an accepted release. Latest accepted predecessor: 5.0.9497 at `42ed73366fdcd177174295ba13eb1b247591bae6`, build 49133381940. The source changes after that predecessor failed earlier gates until 9504 reached this release startup check; their failures cannot date the introduction of this verifier defect.

## Source and emitted code

The 9504 DEX method has 664 registers and 34,968 code units. At 0x6B43 it copies the nullable orthogonal agreement value from v320 into the argument frame for FdgBrainChain.evaluate. Successful assessment paths assign v320. The skipped and early exception paths initialize another register before merging. Android rejects the method without needing any particular token data. The Kotlin source initialized the nullable value correctly, but the enormous compiled method did not retain valid register state across these branches.

The green Runtime Smoke Test uses a debug APK on Android 30. It does not validate the optimized release APK on Android 35. Even the package `compile -m verify` command returned success before the class failed when the service loaded it; the actual startup and first-loop gate remains mandatory.

## Repair and invariants

1. Collect the orthogonal assessment in a small non-inline method. Return bonus, agreement and composite in one immutable result. The decision method has one initialized result instead of three mutable values spanning exception joins. A blocked candidate retains a zero bonus and unknown agreement/composite; an exception before assignment does likewise. Exceptions after assignment retain the same partial values and side effects as before.
2. Extract the existing 604-line evidence sizing sequence into a separate non-inline method, at the same point in the decision. The moved body is byte-identical to 9504: SHA-256 `e74743dcd86fbe66438c5550d17384115028cc3f9a13023c305e9ab2ca110c43`. Inputs, cache reads, arithmetic, floors, check order, tags, exception handling and cross-talk stamps are preserved. The existing R8 keep rule preserves the method boundary.
3. Lower the FDG declaration ceiling from 484 to 391 and the token ceiling from 27,076 to 23,010. The actual declaration count falls from 471 to 391. These guards retain reclaimed headroom; they do not establish ART acceptance.
4. Show a bounded app-specific failure excerpt in the release job log, including the verifier's register detail. The failure predicate, timeout and all acceptance requirements remain unchanged.

The sealed economics return remains byte-identical to its existing fixture. Capital limits, admission rules, dynamic stops, sliding profit floors, runner reserve, wallet state, PIN, historical learning and transaction paths are unchanged. No data reset or uninstall is part of this repair.

## Acceptance and remaining evidence

Run the production-helper regression, source and locked-rule checks, 342 pure-model tests, required Android regressions, complete historical suite, signing/security, in-place release upgrade, actual release ART/bootstrap/first loop and the exact-commit runtime smoke. The upgrade exercise uses the published 9497 predecessor in an unfunded emulator. Confirm that the upgraded PIN, canonical data and first-install identity survive.

Only the accepted artifact from the successful candidate run is deliverable. Then obtain an owner-phone startup observation for the installed version. The broader rolling audit remains open. This repair establishes no improvement in discovery, fill frequency, execution latency, profit capture or after-cost account equity without new attributable evidence; its immediate outcome is restoration of a loadable release.

## 9506 acceptance follow-through

9505 at `d566b17669de500400c5723fe4dd079904c81c38` compiled and passed release signing/security, all 5,838 required tests, and the separate debug runtime checks. Its complete historical suite ran 13,176 tests with one failure and no errors or skips. `GoldenTapeRegressionTest.V5_0_7720_the_field_manual_leaves_no_footprint_inside_the_giant_evaluate` still required the old literal declaration ceiling of 484, while the source guard had correctly been tightened to 391. The other 13,175 historical cases passed. The mandatory release upgrade/startup gate was skipped, so 9505 has no accepted APK and no release-startup proof.

9506 preserves the exact production method extractions. It corrects that historical assertion to require a positive ceiling no larger than 391; further reductions are allowed and increases are refused. The actual historical test is also executed in the small pre-build JVM runner, alongside the 13 orthogonal-producer cases. No test is removed, skipped or added to a failure baseline, and no release acceptance condition changes. Both version markers advance and the build specification names the actual parent. Run every original gate again for this exact successor before delivery.
