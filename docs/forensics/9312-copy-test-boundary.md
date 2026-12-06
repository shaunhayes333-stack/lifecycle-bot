# 9312 — compile the Copy outcome test across the app module boundary

## Failure and correction

The required Android test gate for commit
`57a95189e5be843e3532d2ae3469486a2c0ef654` failed in
`:app:compileReleaseUnitTestKotlin`, before tests ran.
`Aate9311CopyOutcomeTest.entryCodecPreservesDelayedSignalWithoutConsultingCurrentMode`
asserted `restored.copyEntry9311!!.wallet`, then accessed
`restored.copyEntry9311.observedAtMs`. Kotlin cannot retain that smart cast for a
public nullable property declared in the separately compiled app module.

The final test preserves the parallel correction from parent commit
`0a0aec1d336ac83b47dc5c64a57b4cc15f299de7`: it binds
`val copyEntry = requireNotNull(restored.copyEntry9311)` once and checks the same
wallet and observation clock on that local value. Its exact file SHA-256 is
`8c93af617cb157ecb9435539a86cda72ae6ff391ee428e4a5416e099477b6744`.
The complete snapshot equality, invalid-evidence and legacy-absence assertions
remain. Production nullability, visibility, codec and trading behavior are
unchanged.

## Validation and its limit

The earlier local harness compiled the owner and tests together, which did not
represent this Gradle module boundary. The updated boundary check first compiles
the actual Copy owners and the unaltered entry snapshot model/codec into
`production.jar`; it then compiles the existing five test classes separately,
using the jar on the classpath and a friend path for internal test access.
Android/provider/persistence boundaries use the same controlled harness adapters.

Against that separate owner module, the original 9311 test reproduces the exact
compiler failure at line 237. Both the earlier locally validated
`val restoredCopy = restored.copyEntry9311!!` correction and the final preserved
`requireNotNull` variant compile, with **32/32 existing tests passing in each
run**. The final variant was recompiled and rerun after the parent merge; these
are two validations of the same 32 cases, not 64 independent tests.
The scope includes signal handoff, canonical outcomes, restart,
partial/final identity, corrupt persistence, concurrent wallet updates and the
existing SmartMoney regressions. No assertion is removed and no production
visibility workaround is added.

The local receipts are retained under `validation/copy9312` in the working
environment: `results.txt` records the first local variant, and
`results-final-parent.txt` records the preserved final variant.
This checks the concrete module-boundary failure and existing
behavioral cases; the successor still requires the complete Android release and
runtime gates for its exact published commit.
