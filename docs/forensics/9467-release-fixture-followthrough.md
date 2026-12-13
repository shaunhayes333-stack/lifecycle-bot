# 9467 release regression follow-through

13 December 2026. This continues A05 release acceptance and retains the entire 317-item current register. The owner explicitly authorized main-branch build publication after the earlier local-only investigation. Wallet transactions remain prohibited.

## Actual first-candidate result

Published main `dcf459208a9d4a326252b63ad8019c2d6bfb0d1a` built version 5.0.9467 / code9967. Build run49084313475 failed after release compilation and signing passed. Required XML contains5835 tests,3 failures,0 errors/skips. Full XML contains12948 tests,2 failures,0 errors/skips. All12896 prior test identities remain, all19 prior failures pass, and all52 added tests pass. Upgrade and accepted-artifact gates were skipped; the emitted APK is UNVERIFIED_TESTS_FAILED and was not delivered as accepted.

Runtime run49084313459 passed for the same commit. Its API30 debug emulator witness lasted122010ms; all seven device checks passed. Execution was PAPER and the LIVE dashboard motion check used auto_trade=false in an unfunded environment. Light idle passed; deep idle was unavailable. This does not establish phone performance, funded execution, release upgrade continuity or current WXMR quantity.

## Four distinct failing test fixtures

| Existing identity | Failure | Additive correction |
|---|---|---|
| Aate9261AllocMeterTest.aPassStillTimesItsStagesWithTheMeterClosed | A real shared singleton can open its first allocation window after180seconds; the test assumed it was still newly initialized. | Establish the named closed-window precondition using a scoped test-only fixture, then retain the stage order and empty-allocation assertions. |
| Aate9263JobAllocTest.aClosedWindowMetersNothingAndRunsTheJob | The same shared clock can make begin9263 return a legitimate mark. | Use the same fixture; retain null-mark, job return and absent-accounting assertions. |
| Aate9274LaneOwnDesignTest.wired | The source pin required mode to be the final argument, before the additive current-liquidity context was appended. | Pin the complete current call and its non-shadow block, retaining exact mint, lane, decision clock, setup fallback and mode. |
| GoldenTapeRegressionTest.V5_0_7730_a_stop_that_waits_for_proof_is_not_a_stop_and_every_lane_settles_in_live | The ordering pin searched for the removed non-atomic filter; indexOf returned-1. | In the bounded heal method, require attribution before atomic reservation, reservation before due targets, and due targets before dispatch. |

The two allocation failures occurred only in the required selection; their unchanged methods passed in the full selection. The lane call pin failed in both. The7730 method was selected only by the full suite. Every original test identity and all prior emergency/balance/LIVE settlement assertions remain.

`AllocMeterClosedWindowFixture9467.kt` is test source only. Under the existing meter monitor it snapshots openUntil,nextAt,countersAnswer, sets a closed schedule with available counters, runs the original assertions, and restores the values in finally. It does not reset counter holders, epochs, collected measurements or production cadence.

## Focused verification

- Complete unchanged AllocMeter9261 and CycleClock9238 owners compile with the three complete affected/pass-stage test classes. The sole Android adapter returns the configured JVM test defaults and counts its calls. Both original failures reproduce in an actual open meter window. The seven distinct corrected methods pass in fresh, overdue and open-window JVM contexts:21 executions,0 failures/ignored tests. Six normal/exception checks preserve all three scheduling fields, holder count, raw epoch and adapter-call counts; the original exception propagates.
- Both exact source-check methods are compiled in isolated wrappers. The actual emergency predicate and snapshot helper are retained; inert, fail-counted wallet/cache boundaries must not be reached. The final24-case matrix has both original failures, both patched passes,19 rejected adverse mutations and one accepted whitespace-only formatting change. Earlier too-broad dispatch and guard matches were exposed by concrete mutants and tightened before publication; those counterexamples remain in the evidence.
- No production source, build version, dependency, workflow selection, test baseline, verifier budget, ownership, balance, protective-exit or economic authority changes in this continuation. The production correction remains9467; this is a new candidate for that unreleased version, not an accepted APK claim.

Host receipts are retained under release_9467/retry_meter and release_9467/retry_source_pins in the review evidence. The prior required/full ZIPs have SHA25659c7be00fd72a7c021585b9fda1f15e9bb455c498a40516087b5479c0f51b1f6 and0297bf64bcf17877fb357e3bd43216cf708ae1117ccbd4a00480533052923536 respectively; both match GitHub digests and pass ZIP CRC verification.

## Remaining acceptance

The successor exact commit must pass the unchanged Android required/full, signing, upgrade, runtime and downloaded-byte gates. N225/N209 remain uncorrected source mechanisms; N226/N228 migrations, N203/N204 phone memory, N215 targets, N224 complete desk coverage and every original closure requirement remain open. N229 still needs installed causal acceptance; N230 still needs current full-owner raw-balance and actual heal disposition evidence. No code or CI result supplies those missing observations.
