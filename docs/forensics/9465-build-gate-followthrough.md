# 9465 tracked-source build-gate follow-through

The first published candidate, `572a5ca6db93caec0b80834d246c0e95b696701d`, failed Build run `49028762680` at the new-declaration guard. Android compilation and required regressions were skipped; this candidate was never accepted for delivery.

The guard found one implementation-only helper exported publicly: `JournalReceiptCoverage9465.scopeValid`, at line 13 of `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/JournalReceiptCoverage9465.kt`. Its only caller is `through` in the same object. The correction makes it private. Its predicate, callers, signed-slice handling and all test assertions are unchanged. There is no new exemption or artificial caller.

The earlier local declaration check saw 31 additions while three new production files were untracked. CI saw the complete tracked candidate and checked 61. The corrected local check explicitly compares every tracked candidate source against accepted base `f08f4a02466ffa306dc793c0b90671837f9abeec`, verifies there are no untracked app sources, and checks 60 public additions after the helper becomes private. Source preflights are repeated on that complete scope; the original narrower receipt is retained as historical evidence.

All release gates remain required for the successor commit: Android compile, required regressions, the complete historical suite and unchanged baseline comparator, signing/security, upgrade and runtime. This correction makes no claim about installed trading outcomes or weekly target completion.

## Test fixture compilation follow-through

Candidate `a8fb435129c464bf09cb70a22f8882e7a13f8db2` passed release APK compilation and signing/identity/security, then failed `:app:compileReleaseUnitTestKotlin` in Build run `49029532781`. The complete required-stage log contains exactly one compiler diagnostic: `Aate9465ProfitArbitrationTest.kt:93:9 Val cannot be reassigned`. No test executed in that attempt.

The new fixture assigned `ts.position.isPaperPosition = true`; the real `Position.isPaperPosition` is a constructor `val`. The fixture must instead assign `ts.position = ts.position.copy(isPaperPosition = true)`. This preserves the position ID and every other value and leaves all assertions intact. Production source does not change. The isolated host fixture must use the same immutable model contract, so it cannot hide this mismatch again. The compiler diagnostic and focused rerun are retained under `9465-evidence/fixture-compile-followthrough/`.

The subsequent audit-only candidate `4e9a175489859108ec49b39127737ad9e1c779c0` contains the same production and test source as `a8fb4351`; its results cannot override the confirmed test-compilation failure. The corrected test still requires a fresh complete Android release run.
