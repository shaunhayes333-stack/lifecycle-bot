# AATE 5.0.9541 — exact-source publication recovery

## Named comparison

- Accepted behavioral reference: `ef950ad5b2ab89d04c1a97f240ec06e7e0cff1d1` (5.0.9537).
- Exact parent and rejected publication: `58219265a2babfa15a516f3a3278b5f3e8a62906` (5.0.9540).
- 9540 build run: `49441840165`; stopped before Android compilation with `No current regression receipt` and zero failing XML tests.
- 9540 runtime smoke: `49441840156`; cannot accept a commit whose published production source is incomplete.
- That smoke also exposed an independent compile defect in the intended finalized-bus source:
  Kotlin rejects `consumer !in consumerAcks` because `ConcurrentHashMap.contains()` has
  ambiguous value semantics. 9541 uses the explicit key query `containsKey(consumer)`.

## Reproduced defect

The locally tested 9540 `Executor.kt` was 2,232,188 bytes and 33,780 lines with SHA-256
`bc447e78beceacecb78b8a9ad94b603857f2a663561157e25e4511a585564ef6`. The exact remote
9540 commit contains only 786,440 bytes and 12,150 lines. It ends before
`rejectPartial9539`, `requestPartialSellWithDelivery8527` and the actual end of the class.
The release receipt correctly refused the different Git object before Android tests ran.

## Causal prediction

Restoring the complete tested source and checking its exact byte count, line count, SHA-256
and tail markers before the receipt prevents a shortened or substituted Executor from being
reported as the tested release. It does not predict a trading, latency, heap or profit change.
The 9540 finalized-bus bounded retry implementation and tests are carried unchanged and must
finally execute in the exact 9541 Android suite.

## Changes

1. Restore the full intended `Executor.kt`, including the explicit `Unit` callback helper.
2. Add `test_publication_integrity_9541.py` and run it before `build_evidence.py --release-check`.
3. Keep `Aate9540FinalityRetryBudgetTest` and `test_finality_retry_pressure_9540.py` in the
   focused and complete suites.
4. Replace the ambiguous concurrent-map membership expression with an explicit key query and
   source-lock both the required expression and removal of the rejected form.
5. Record 9540 as rejected; do not reuse its smoke, signing, upgrade or artifact evidence.

## Acceptance

- Exact published source tuple passes before the receipt.
- Current-parent release receipt passes with explicit coverage.
- Focused Android tests, complete release XML, runtime smoke, release signing/security,
  predecessor upgrade, release gate and accepted APK all name one exact commit.
- No automatic after-cost growth, 25–200% winner, runner capture, strict-under-10 latency,
  OOM recovery or device behavior is claimed without later per-position/device evidence.

## Open proof

The 9493 cost conflicts (including 2X2Nitaj), strict-under-10 failures, CARDS/VOICES/MASK,
device heap/PSS/GC/OOM, exact partial/final cash, dynamic floor actuation and reconciled open
risk remain open. Manual, LIVE, PAPER, shadow and missing evidence remain separate.
