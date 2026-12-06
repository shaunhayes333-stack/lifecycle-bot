# 9314 grading restore integration correction

Audit N22. This is a test-only correction on published 9314 commit `3e41b9b518fbaeb9c9d246d86d804d6b66d996c4`. Application version remains 5.0.9314, code 9814. The production labeler, checkpoint codec, workflow, sampling/learning policy and all existing locked rules are unchanged.

## Exact failure

Build `47702464976` at the earlier 9313 commit `2933b12fb6f7299ad61b8ed853b860806827493b` recorded the same single failure in both Android unit-test selections:

| Selection | Artifact | Executed | Failures | Errors | Skipped |
| --- | --- | ---: | ---: | ---: | ---: |
| Required | `16011511417` | 4,635 | 1 | 0 | 0 |
| Complete historical | `16010759764` | 11,497 | 1 | 0 | 0 |

Both failures are `Aate8013GradingScheduleTest.followedCoinsSurviveRestartsAndLeavingTheWatchlist`, original line 38. The assertion expected the expired-row predicate to end in `return@forEach`. The production pending reader now runs that identical predicate in `restorePendingRows9313`'s validated row visitor, where the correct local return is `return@visit`. The test was checking a retired iteration label, rather than a changed expiry outcome.

The inherited test bytes are identical in 9313 and the initial 9314 source: SHA-256 `eff11a20be95c70a5ff3c21f9c713ef65e6630c5dd30137c46e6a11406112d9c`. The local frozen class reproduces **2 tests, 1 failure**, at that same assertion. Original CI inspection files remain under `validation/ci9313/`; the independent local reproduction is `validation/grade_restore9314/baseline/results.txt`.

## Correction and behavior preserved

Both original test methods and every other assertion are retained. Only the stale return-label assertion is replaced by `assertFollowedRestore8013`, which runs the actual observation encoder, complete transport validator, restored-row owner, schedule predicates and followed-priority selection.

The fixture writes seven observations through the production encoder. It deliberately puts an expired row first so a local rejection must continue to later valid rows. The actual restore must publish exactly these five survivors:

| Observation | Completed main horizon | Next checkpoint | Age at restore | Required outcome |
| --- | --- | --- | --- | --- |
| Expired completed row | Yes | 24 hours | 24 hours + 10-minute grace + 1 ms | Refused |
| Followed row | Yes | 24 hours | 20 hours | Restored and still followed |
| Final-grace row | Yes | 24 hours | Exactly 24 hours + 10-minute grace | Restored and still followed |
| Finished schedule | Yes | Schedule exhausted | 2 hours | Refused |
| Recently completed schedule | Yes | Schedule exhausted | Exactly 1 hour + 10-minute grace | Restored, without followed status |
| Unfinished obligation | No | Schedule exhausted | 48 hours | Restored; age alone does not erase unfinished work |
| Valid row after rejected rows | Yes | 24 hours | 2 hours | Restored and still followed |

Assertions check the complete surviving identity set and corresponding last-seen ownership, the stored next-checkpoint index and booked net value, the actual transition from not-due at 20 hours to due at 24 hours, and followed-first ordering in `selectedPending8401`. The pre-existing off-watch mark-request and continuation-owner source assertions remain. This tests restart ownership and schedule continuity; it does not claim a real off-watch quote or a profitable outcome.

The fixture snapshots and restores `pending`, `lastSeenAt`, `lateFirst8153`, `pendingMints8475` and `terminalOutbox8395` in `finally`. Default null/empty model snapshots avoid restoring unrelated model state. Independent review confirmed these are the owner maps touched by this fixture.

## Local result and limits

The corrected complete class passes **2/2 tests** in the recorded local run. No test method was added or removed. Test SHA-256: `719afc6e75b3abc344386086832b1d6519706d6535c1b0bded0a7ac8cde5d4bf`.

The reused labeler harness compiles the unchanged production owner/codec declarations first, then compiles the actual repository test separately with friend visibility. It includes the complete production observation class and complete encode/restore/selection/schedule methods. Leaf model types use explicit null/empty adapters. No Android Context, SQLite, preferences transaction, actual market quote, wallet, or LIVE execution is exercised. HotSpot and the harness JSON library are not ART or Android org.json. Full exact-successor Android validation remains required.

Production source hashes remain:

- `ForwardReturnLabeler7731.kt`: `29499759397c52837f0595c935845b6c8ae62544f72ad6fc218374ad79e55f83`
- `ForwardCheckpoint8401.kt`: `05e5e022d3bbb6a36ef3c9b86a84b38d190b776e95626ff275c7c10aa17d1c83`

The source and test receipts, baseline/current results, harness boundaries and hashes are retained in `validation/grade_restore9314/`. Related restore assertions were inspected: no remaining test refers to removed `restorePending7735` or `forEachPendingRow9313`; GoldenTape/8410 use the current visitor scope, and 8521/8527/9313 use the validated reader/current restore owner. Other `return@forEach` assertions belong to different owners. No other instance of this stale restore label was found.

This resolves the reproduced assertion failure in source and local execution. It does not convert the failed 9313 release into an accepted release, accept the earlier 9314 commit, or close phone GC/latency, checkpoint performance, trade accounting or economic targets. Those require their own exact-build evidence.
