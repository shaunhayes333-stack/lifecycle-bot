# 9465 tracked-source build-gate follow-through

The first published candidate, `572a5ca6db93caec0b80834d246c0e95b696701d`, failed Build run `49028762680` at the new-declaration guard. Android compilation and required regressions were skipped; this candidate was never accepted for delivery.

The guard found one implementation-only helper exported publicly: `JournalReceiptCoverage9465.scopeValid`, at line 13 of `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/JournalReceiptCoverage9465.kt`. Its only caller is `through` in the same object. The correction makes it private. Its predicate, callers, signed-slice handling and all test assertions are unchanged. There is no new exemption or artificial caller.

The earlier local declaration check saw 31 additions while three new production files were untracked. CI saw the complete tracked candidate and checked 61. The corrected local check explicitly compares every tracked candidate source against accepted base `f08f4a02466ffa306dc793c0b90671837f9abeec`, verifies there are no untracked app sources, and checks 60 public additions after the helper becomes private. Source preflights are repeated on that complete scope; the original narrower receipt is retained as historical evidence.

All release gates remain required for the successor commit: Android compile, required regressions, the complete historical suite and unchanged baseline comparator, signing/security, upgrade and runtime. This correction makes no claim about installed trading outcomes or weekly target completion.
