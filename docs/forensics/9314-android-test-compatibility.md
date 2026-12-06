# 9314 Android test compile compatibility — N23

## Confirmed integration failure

The original 9314 Build `47705944031`, at commit `3e41b9b518fbaeb9c9d246d86d804d6b66d996c4`, failed `compileReleaseUnitTestKotlin` before executing the required tests. Its diagnostic artifact `16012481731` contains no JUnit XML. `Aate9314CortexExitOwnershipTest.kt` directly imported `java.lang.management.ManagementFactory` at line 10 and called it at line 202. Android's test compile classpath does not expose that Java management API. The same test bytes were inherited by the test-only grading correction at `8002298b7896ced4f02390964b315838b28416df`.

The earlier standalone harness compiled with the full host JDK available. Its 17 behavioral results were real, but that compile boundary did not reproduce Android's missing API. This correction keeps version 5.0.9314/code 9814, all production code, workflows and the 17 existing test methods unchanged.

## Exact monitor assertion preserved

The unit test still runs on a host JVM and still requires the sampler to block on the actual production fusion monitor. Only access to the host management API changes: the test resolves `ManagementFactory.getThreadMXBean`, public `ThreadMXBean.getThreadInfo(long)`, public `ThreadInfo.getLockOwnerId/getLockInfo`, and public `LockInfo.getIdentityHashCode` through reflection. It never reflects on the bean's implementation class or opens a private management member.

The assertion still checks all three facts before replacing the position:

- The captured sampler thread is `BLOCKED`.
- Its reported lock owner is the current test thread.
- Its reported monitor identity equals `System.identityHashCode` of the actual Cortex exit owner.

`BLOCKED` alone is insufficient. The bounded ten-second deadline, latch ordering and existing cleanup remain. Missing host classes or methods throw and fail the test; there is no fallback, skip, assumption, production hook or timing sleep.

## Focused validation

The local environment has no `jlink` or `javac` executable on PATH and no `jmods` directory. No Android SDK was used. The installed Java runtime does contain `jdk.jlink`. That module's `jimage` command extracted only the `java.base` classes from the existing runtime image. A compiler-only jar with 7,633 classes supplies the base APIs while Kotlin's `-no-jdk` option prevents the full host API from being added implicitly. No `java.lang.management` class is present. This is a restricted Java compiler view, **not an Android SDK or a complete Android Gradle build**.

| Check | Observed result | Meaning |
| --- | --- | --- |
| Original full test, separate owner module, restricted compile API | Compilation fails on the same two management symbols at lines 10 and 202 | Reproduces the missing-API compile boundary locally. |
| Repaired full test, separate owner module, same restricted compile API | Compiles; all 17 cases pass on the full host JVM | Removes the static API dependency while retaining the ownership tests. |
| Identical repaired test against frozen 9313 production | All 17 run; 15 ownership failures and the same two unchanged cadence controls pass | Preserves the original counterexample and controls. |
| Repaired test on a host limited to `java.base` | All 17 run; exactly the monitor case fails with `ClassNotFoundException` | Required management support cannot silently turn into a skipped or weaker check. |
| Constant pools of all 22 generated test classes | Zero static management class or descriptor references; exactly four public reflective type-name strings | Confirms the compiled test does not link Android compilation to management classes. |

The frozen 9313 passing controls remain `unchangedLotIsABaselineControlForNumbersAndTheExistingMinute` and `aCurrentWorkerFailureRetainsItsExistingMinuteWithoutPublishing`. The deliberate missing-host failure is `replacementWhileWaitingForTheFusionMonitorCannotPublishOrSpendCadence`.

## Actual-source and adapter boundaries

The harness compiles actual owner method bodies, the real single-thread queue, full production Position, runtime/mode controllers, Ledger/Calibration and pure dependencies before compiling the test as a separate module with friend visibility. It reuses the previously disclosed TokenState storage, voter/profile/regime/host-count/sell-reconciler and minimal Job/StateFlow adapters. Learner restore and persistence remain explicit unavailable boundaries; the fixture selects loaded state and inhibits saving through the actual clock predicate. Android unit tests use the real app types and coroutine/voter implementations. Public JVM management calls and real monitor identity are exercised locally without an adapter.

Receipts are retained under `validation/cortex_exit9314_android/`: `current-results.txt`, `baseline-results.txt`, `original-static-compile.txt`, `missing-host-results.txt`, `static-reference-receipt.json`, `compile-api-receipt.json`, the source/boundary manifests, and the final receipt/manifest. The compile-view recipe and exact commands are retained. These are overlapping validation scopes, not extra Android test counts.

The successor must still compile and execute its complete required and historical Android selections and pass its exact signing, upgrade and runtime gates. No local result here claims an accepted APK, phone installation, GC improvement, a cause for OPSEC/FOLD delays, an executed trade or profitable performance.
