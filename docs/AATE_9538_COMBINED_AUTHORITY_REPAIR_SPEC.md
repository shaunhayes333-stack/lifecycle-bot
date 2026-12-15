# AATE 5.0.9538 — combined runner, exit-authority and evidence repair

## Frozen boundary

- Baseline: accepted 5.0.9537, commit `ef950ad5b2ab89d04c1a97f240ec06e7e0cff1d1`, tree `fb72438f5f184435c4d61dbba33696b4d9b51d05`.
- Candidate scope: five reproduced source defects from the complete 5.0.9537 capture and source audit.
- No order size, exposure, wallet, route tolerance, risk limit, stop depth, hard floor, catastrophe exit, live-mode or manual-trade authority changes.
- The research objective is after-cost account growth. A build, replay, peak or PAPER result is not a financial result.

## Named baseline evidence

5.0.9537 passed its Android/release gates but failed the behavioral requirements:

- strict original-clock under ten seconds: `n=408`, pass `157`, fail `249`, pending `2`;
- heap `449/512 MB`, PSS `757 MB`, 60 blocking GCs / `279.567 s`;
- finalized learning remained missing `2969/4063` after restart;
- PAPER training net `-0.075711 SOL`; PAPER validation net `+0.422780 SOL`;
- no verified LIVE outcome.

The exact runner reproduction is soluna mint
`2WqVVMAC31zxo1VcFmUvgahwZYP9Qaz27w4c7KCKpump`, position
`PAPER:2WqVVMAC31zxo1VcFmUvgahwZYP9Qaz27w4c7KCKpump:14605:68`, entry lane EXPRESS.
At 00:13:45.003 the runtime offered a 95% 6x bank near +802.4%. The source sent the request to the full-close door; no partial receipt existed. A later full floor closed the whole position near +415.69% / +0.449 SOL, leaving no intended 5% tail. This is PAPER evidence only.

## Changes and causal predictions

### Exact 6x bank

`Executor` now submits the exact 0.95 request to the confirmed partial-sale authority. `RunnerExitContract8136` exempts only the exact named reason from the ordinary 20% residual clamp, and `RunnerDoctrine8584` recognizes that reason as its own exit. A callback emits success only after an applied non-terminal receipt. Ordinary 95% requests remain clamped to 80%; protective full exits remain full.

Prediction: on a confirmed untouched lot, exactly 5% of the pre-sale raw quantity remains. A refusal leaves the original quantity and does not print success.

### PAPER peak identity

`PositionDisplayTruth8078.ratchetPeak8080` now refuses a PAPER peak while the shared identity gate suppresses the mint or the mark-invalid latch is active. A repaired, valid mark can ratchet normally. LIVE behavior is unchanged.

Prediction: an identity-rejected price cannot arm a trail, floor or learner excursion as a PAPER peak.

### PAPER terminal ownership

`Executor.doSell` no longer publishes `CLOSE_REQUESTED` at intent entry. It performs the duplicate guard, settle deferral, lot checks and moonbag/runner hold first, then publishes immediately before `paperSell`. No deferred release is needed for an ownership stamp that was never validly acquired.

Prediction: a held request leaves the position OPEN, so a later stronger exit can start; actual door entrants still converge through the existing terminal CAS.

### One position census

`UnifiedPositionRegistry.entryConflict9538` takes one immutable open-position census and answers exact-mint and symbol-family conflicts from it. `BotService` consumes that single answer instead of rebuilding the eight-source union twice.

Prediction: exact/family decisions are identical while this path performs one census instead of two per unopened candidate. Whole-phone allocation improvement remains unproved.

### Automatic LIVE evidence for DNA

Both LIVE DNA escape reads formerly used `computeLeaderboard(environment=null)`, mixing PAPER and LIVE. The clean LIVE board still included manual/operator/user terminal rows. `StrategyTelemetry.computeAutomaticCleanLiveTerminalLeaderboard` now retains only deduplicated LIVE terminal SELL rows whose original and normalized reasons are non-manual. Accounting and operator boards are unchanged.

Prediction: PAPER or owner-captured profitability cannot excuse an automatically losing LIVE setup. A qualifying automatic LIVE lane retains the existing escape. This makes evidence stricter and does not create order authority.

## Controlled regressions

`Aate9538CombinedExitRepairTest` covers:

- exact 95% bank versus ordinary 80% residual control;
- partial-door wiring and no full `doSell` call;
- rejected, repaired and invalid PAPER peak states;
- paper close-stamp ordering and absence of premature release;
- exact mint, family and excluded-lane decisions from one census;
- automatic LIVE terminal, manual, normalized-manual, PAPER and partial evidence rows;
- both DNA readers using the automatic clean-LIVE board.

The required Android selector explicitly executes `*Aate9538*`. The complete historical suite, mutation comparisons, signing, upgrade, runtime smoke and release gate remain mandatory.

## Unresolved and blocked

- CARDS, VOICES and MASK show PAPER peak/cost contradictions. A safe generic-sweep fix must use one immutable final fill preview and must not hold a protective gap. That atomic implementation is not in 9538.
- H1t is the named false-pending reproduction. The source ordering is repaired, but no successor device receipt exists.
- Finalized-bus catch-up still failed to converge and the 9446 OOM remains open. 9538 removes one duplicate registry census only; it is not an OOM fix.
- Four 9493 cash conflicts, including 2X2Nitaj, remain excluded. Independent signed entry cash, every fee, sale leg and terminal receipt are missing.
- No successor LIVE evidence yet proves more 25–200% winners, runner retention, positive net equity, lower drawdown or strict under-ten-second completion.

## Release acceptance

The exact candidate must pass focused and complete Android XML suites, runtime smoke, signing/security, predecessor upgrade, release gate and accepted artifact publication. Those gates establish installability only. Financial improvement requires chronological matched device evidence with exact mint, position, setup, lane, clocks, partials, terminal receipt, costs, open risk, external flows and reconciled equity.
