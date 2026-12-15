# AATE 5.0.9540 — compile recovery and bounded finalized retry

## Named comparison

- Accepted behavioral baseline: 5.0.9537, `ef950ad5b2ab89d04c1a97f240ec06e7e0cff1d1`.
- Rejected exact parent: 5.0.9539, `f3f5e3b0f0c9309302fc333c760b0abbb8df53e0`.
- 9539 build `49436680230` and smoke `49436680045` both failed Kotlin compilation at `Executor.kt:24932` and `:24935`: the extracted expression-body helper inferred `Unit?` where its callers returned `Unit`. There is no 9539 APK, Android XML, signing result, upgrade result, release gate or accepted artifact.

## Engineering change and causal prediction

The partial-refusal helper now declares and returns `Unit` with a block body. This preserves its optional callback and exact refusal reasons while repairing the deterministic compiler failure.

The finalized trade bus now keeps one exact unresolved-ID set per consumer. Publication/register adds the immutable terminal identity; ACK, explicit exclusion and durable terminal discovery remove that same identity. Generic retry selects at most 32 due IDs per consumer and failed attempts return to the tail. ModeLearning retains its existing owner eligibility and priority ordering but selects from unresolved IDs rather than sorting all retained terminals. `pending()` copies only its bounded result, not the entire missing history.

The prediction is bounded retry work and allocation under the captured 5.0.9494 population, while preserving exact consumer delivery, durable ACK/exclusion parity and failure fairness. No scanner, hunter, oracle, lane, FDG, entry, order size, exposure, wallet, route, slippage, stop, hard floor, catastrophe, profit threshold, live-mode or manual-trade authority changes.

## Reproducible comparison

The captured population was 5,494 canonical terminals and 29 registered consumers. The former retry shape could visit 159,326 terminal/consumer pairs per pass. The 9540 source-backed model caps this at 928 selected identities per pass, a 99.42% reduction, and the failure-tail control visits 101/101 identities across four 32-item passes. This is a deterministic source/model comparison, not Android heap, device, LIVE outcome or account-growth proof.

`Aate9540FinalityRetryBudgetTest` pins exact ACK/exclusion settlement, the 32-item limit, failure fairness and removal of the full-history retry/pending scans. `test_finality_retry_pressure_9540.py` pins the captured-load comparison. The unchanged 139 locked rules and ART verifier budget pass. The complete local host suite passes 400 tests.

## Required release evidence and open blockers

Do not call 9540 installable until exact-commit Android compilation and XML, full Android suite, runtime smoke, signing/security, predecessor upgrade, release gate and accepted artifact all pass. Device heap/PSS/GC, OOM absence, retry backlog convergence, screen/restart health and LIVE finality delivery remain unproved.

Strict original-clock timing, discovery through confirmed buys, CARDS/VOICES/MASK after-cost contradictions, all four 9493 cash conflicts including 2X2Nitaj, exact per-lot dynamic-stop/fluid-floor receipts, manual separation, automated 25–200% winners, larger runners, frequency, losses, drawdown, open risk and reconciled after-cost equity remain open. A green build, retry model or PAPER result closes none of them.
