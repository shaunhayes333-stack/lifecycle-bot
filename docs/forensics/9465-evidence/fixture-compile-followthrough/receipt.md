# 9465 immutable PAPER fixture compilation follow-through

The repository change is one test-fixture line. It replaces direct mutation of immutable opening mode with `ts.position = ts.position.copy(isPaperPosition = true)`. The same banked position ID and all other constructor state are retained. No production file changed against 4e9a175489859108ec49b39127737ad9e1c779c0.

## Evidence and result

- CI Build 49029532781 failed at `compileReleaseUnitTestKotlin`, test line 93, before test execution. The original diagnostic is retained with source-log hash and the compact excerpt.
- Models.kt declares `data class Position` at line 55, `val isPaperPosition` at line 159 and mutable `TokenState.position` at line 571.
- The old host boundary used a plain class and had both properties' mutability reversed. The focused runner now matches those three real declarations. Original boundary and receipts remain preserved.
- The original test, compiled against the corrected boundary, reproduces `val cannot be reassigned` at line 93.
- The corrected test compiles and all **19 arbitration tests pass**. All 19 method identities and every assertion remain unchanged; only the requested assignment differs. The existing PAPER banked-peak assertion still resolves the same position ID and returns 10000.0.
- An initial optional relative-output host invocation compiled but failed to locate the JUnit class from the app working directory. This launcher-only record is preserved; the scratch runner now resolves output/test paths absolutely, and its complete final run passes.

## Source identity

Final test SHA-256: 65083f55bb2ec9c6ff7ce5c5baea8710955092062e196bd23a9775973dc0dd0d.

The exact one-line patch is `repository_fixture.diff`; `faithful_boundary.diff` records the type alignment. Compact before/after results are `baseline_compile.log` and `after_tests.log`. The JSON receipt carries source, log and diff hashes plus the unchanged test identities.

This closes the reproduced fixture compiler defect only. Exact successor Android required/full historical, signing, upgrade, runtime and accepted-byte gates remain mandatory. It does not establish installed trading outcomes.
