# AATE 5.0.9643 engineering specification — partial receipt and mark epoch

## Named baseline and acceptance boundary

- Behavioral baseline: exact rejected source `e4cf1b1b6707586e1e027c8880b917dcd40f5d10` (5.0.9642).
- Immediate mechanical parent for the current release check: `9ea6fce0577511491d21be207f3d174c03488192`. It contains the same 9643 production repair but failed before Android setup because its publication-integrity tuple still named the 9642 Executor.
- Device-behaviour comparison baseline: `daae10cd3d184874dff42e0b162366e822559066` (5.0.9641).
- This repair does not change mode, position size, capital/risk limits, hard stops, catastrophic exits, safety, route, impact, price-continuity, finality or wallet authority.
- A green build is mechanical evidence only. Device acceptance still requires an exact fresh partial receipt and a post-partial executable mark; growth acceptance still requires reconciled LIVE after-cost results.
- 9642 is not installable: its complete historical suite contained 13,891 tests with one failure, zero errors/skips and zero malformed XML. Upgrade, runtime dependency, release gate and accepted-artifact publication were skipped.

## Captured defects

### NOAH partial journal basis

Exact PAPER lot `PAPER:5ncjxroYnJJ9DaXQA3gCNRCVDx6XgdioHb1BCXxrcMYt:50600:51` sold 88% with sold basis `0.09445333392000001 SOL` and net `+0.15415342113394692 SOL` (`+163.2059%`). The journal substituted the already-shrunk host remainder basis, about `0.01288 SOL`, and quarantined the row as an implied `+1196.84%` contradiction.

Root cause: `Executor.recordTrade` accepted only `Trade.entryCostSol` as exact exit-slice basis. The PAPER partial carries the canonical receipt in `Trade.soldCostBasisSol`, but the fallback read the mutated host position.

Causal prediction: resolving SELL/PARTIAL_SELL basis in the order explicit entry slice, canonical sold slice, then host fallback preserves the exact receipt after host mutation. A genuinely inconsistent percentage/SOL pair remains quarantined.

### NOAH post-partial mixed mark epoch

The same partial finalized at `04:37:08.630`. At `04:37:09.001`, the remainder combined the new `peak163/floor120` with an older negative host mark and triggered `TICK_PROFIT_LOCK_GAPPED`; the terminal PAPER price receipt was `MODEL_FALLBACK` with zero quote input/output.

Root cause: the profit-lock branches did not prove that the current mark was observed after the canonical partial mutation that changed the lot and floor. Hard-stop branches are a separate authority and are not implicated.

Causal prediction: for a partialed remainder, defer only profit-lock evaluation until `markObservedAtMs > canonical.lastMutationMs` and the canonical sold basis is positive. Unpartialed lots and all hard/catastrophic stops remain unchanged.

## Reproducible tests

- `Aate9643PaperPartialJournalBasisTest` recreates the exact NOAH sold basis/net/percentage, proves the sold slice passes, proves the shrunken remainder fails `PNL_PCT_SOL_BASIS_MISMATCH`, and checks resolver precedence.
- `Aate9643PostPartialFloorFreshnessTest` recreates the 371 ms mixed-epoch race, requires deferral, accepts a mark one millisecond newer than the mutation, and checks that the guard is below hard-stop authority and applies only to the two profit-lock branches.
- `Aate9643LifecycleProjectionUnitsTest` proves canonical/state/sell ledgers retain funded-lot units while occupancy compares distinct `mode + mint`; it also preserves mode identity when deciding whether a closed lot contradicts an open occupancy row.
- Repository build-evidence/no-regression tests and verifier budgets must remain green. Required and complete Android XML must report exact denominators and zero new failures/errors/skips/malformed files.

### 9642 full-suite source-contract failure

The sole XML failure was `Aate9642PolicyEvidenceProvenanceTest.production_does_not_turn_conviction_or_fdg_boolean_into_probability` at line 59. `ExecutableOpenGate` already supplied neutral effect as positional `0.0`, but the regression contract deliberately searches for explicit `effect = 0.0` beside `pWin = null`. The successor names all fallback contributor fields explicitly. It also adds `Aate9641*`, `Aate9642*` and `Aate9643*` to the required regression job, so current release-contract tests cannot first appear only after APK compilation and signing. This keeps the value neutral and the test intact; it is a provenance/readability and harness-coverage repair, not evidence of improved trading.

## Baseline measurements and missing proof

| Measure | 9641 | 9642 exact smoke | 9643 requirement |
|---|---:|---:|---|
| Strict original-heard under 10 s | 289/598 (48.3%) | 275/542 (50.7%) | Report all attempts; no regression claim from a changed denominator |
| CREATE p50 / p90 | 97.1 / 483.0 s | 102.6 / 485.0 s | Must improve on-device; owner target remains 100% under 10 s |
| GC blocked wall time | 31% | 41% | Must fall; no closure from compilation |
| Allocation rate | 2,582 MB/min | 2,249 MB/min | Report with stage/job denominators |
| LIVE realized 25–200% / >200% | 0 / 0 | 0 / 0 | Exact signed entries, sale legs, costs and terminal cash required |
| NOAH partial row | not observed | quarantined false contradiction | Exact sold-slice basis must publish without contradiction |
| Post-partial floor | not observed | mixed-epoch immediate close | Fresh post-mutation executable mark required |

The exact 9642 allocation evidence also remains open: `POST_VERDICTS_9448` allocated 113 MB / 386 KB per run across 300 runs, `POST_REGISTER_PRIME_9448` 32 MB / 109 KB per run, and total `NATIVE_POST_9433` 195 MB / 666 KB per run. Those measurements are not fixed by this accounting patch.

The four 9642 lifecycle projection alarms are also source-traced: the watchdog compared occupancy's distinct `mode + mint` rows to the raw canonical lot count. The successor compares occupancy with distinct keys while retaining raw lot counts for position-state, sell-boundary and exit-coordinator projections. It does not merge, close or quarantine a lot.

Unresolved evidence carried forward: all four 9493 cost conflicts including `2X2Nitaj`; Hki repeated price/impact-incompatible attempts; lifecycle projection convergence; strict-under-ten failure; memory pressure; automated LIVE quote-to-peak-to-floor-to-dispatch-to-receipt; realized winners, larger runners, losses, frequency, drawdown, open risk and reconciled LIVE equity.

## First 9643 publication rejection and exact correction

- Exact first main candidate `9ea6fce0577511491d21be207f3d174c03488192` was rejected by build `50585107879`, job `156086543391`, before Android setup or compilation. Validator relay typecheck/tests passed; `Cortex and source-model behavioral regressions` failed in `test_publication_integrity_9541.py`. Signing, Android XML, predecessor upgrade, runtime dependency, release gate and accepted artifact did not run.
- This was not a JUnit failure and produced no XML artifact. The fail-closed publication guard expected the exact 9642 `Executor.kt` identity (`2,248,633` bytes, `34,006` newline-delimited lines, SHA-256 `21fbfe...dce`). The intentional 9643 resolver replacement is exactly `2,248,417` bytes, `34,004` newline-delimited lines and SHA-256 `9608d4...7e86`. The only production diff is the reviewed two-line replacement of inline exit-basis selection with `JournalEntryCostBasis9643` calls.
- The corrective candidate updates the guard to that exact audited 9643 identity. It does not relax the equality check, remove any required marker, change production Kotlin, alter a test expectation about behavior, or claim an Android result. The product version remains `5.0.9643` because no 9643 APK was compiled or accepted from the rejected commit.
- Runtime smoke `50585107867` belongs to the rejected commit and is retained as device diagnostic evidence only. It cannot satisfy the corrective commit's exact runtime dependency or promote either commit.
