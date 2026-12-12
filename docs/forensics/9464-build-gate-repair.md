# 9464 build gate repair — 13 December 2026 (Brisbane)

## Failure and exact scope

Main `de1eb62954d10ad3a3df88b349021e6b196f1ef3` is version 5.0.9464.
Build AATE APK run `48998787630`, job `150710249022`, failed in the standalone
Cortex regression step before Android setup, APK compilation, signing or the
release acceptance gate. Six references to `LiveHeadroom9464` were unresolved:
two in `CortexGradeBook8144` and four in `LaneSetupEpisodes8372`.

The production class exists. The standalone JVM harness enumerates its production
sources explicitly and had not added the new class or its two service inputs.
The unchanged harness reproduced the same failure locally.

## Repair

`lifecycle_apk/ci/cortex-jvm/run.sh` now compiles the actual
`engine/LiveHeadroom9464.kt`. `HeadroomServiceAdapters.kt` supplies only runtime
mode and heap-pressure observations for the standalone JVM environment. The cap
rule and both production learning books are not replaced with mocks.

Five additional integration tests exercise LIVE/PAPER and every pressure level,
unavailable observations, a pressure transition in the actual pending episode
book, unchanged normal/PAPER capacity, and the actual grade book's existing
evidence retention priority. They also verify that trimming creates no synthetic
grade, outcome or live trade.

The full prior harness plus the new tests passes: **308 tests, zero failures**,
using the pinned Kotlin compiler and a separate production/test module. Local Java
is 21, with JVM target 17; GitHub uses Temurin 17. This is a JVM receipt, not an
Android compilation, phone-performance or trading-profit receipt.

## Preservation and acceptance

This repair changes no production source, strategy, gate, threshold, size,
retention policy, persisted data, signer or version authority. Version remains
5.0.9464 because that release has no accepted APK. The installed capture supplied
at 03:02 on 13 December identifies 5.0.9463@f501974ad, not 9464.

The exact successor still requires the existing Android required and complete
historical suites, APK signing/identity/security verification, upgrade continuity,
runtime acceptance and accepted-byte release gate. An
`UNVERIFIED_TESTS_FAILED` artifact is not delivery-ready. No gate is weakened.

All prior operational audit rows remain open on their original evidence. The
memory compaction work under review is not included in this build repair. The
owner's current follow-through is better token selection, evaluated from the new
bank under the existing opportunity-first, tape-clock and fair-replay standards.
