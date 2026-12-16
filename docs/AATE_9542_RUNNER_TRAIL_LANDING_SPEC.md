# AATE 5.0.9542 — runner-floor landing continuity

## Named comparison

- Accepted behavioral reference: `ef950ad5b2ab89d04c1a97f240ec06e7e0cff1d1` (5.0.9537).
- Exact source parent: `b64a3ac532a4bfed61179e3cf6f40a5918334983` (rejected 5.0.9541).
- 9541 build `49445100147` rejected before Android tests because its fail-closed dead-code guard could not decode the
  deliberately retained diff against corrupted 9540; the clean 9541 candidate has zero invalid UTF-8 segments.
- Independent 9541 runtime smoke `49445100007` completed its functional witness, 23 screens, restart and heap-map
  checks with 59 unique PAPER buy receipts. It also failed the owner behavior bar: before restart only 203/685
  original-clock episodes were under ten seconds and 482 failed (p50 67.3 s, p90 484.0 s); there were zero LIVE
  fills or closes and zero observed 25--200% or >200% automatic winners. Finalized retry pending increased from
  3,756 before restart to 3,948 after restart. This is contradictory runtime evidence, not release acceptance or
  backlog convergence.
- Device counterexample source: owner capture from 5.0.9494 `f2fab9c02`, not a matched 9541 phone window.

## Complete named counterexample

WAHA, full mint `7upa3ZgctPL7QNaXfaZ3F73JJjekbHQo9xnSarPopump`, SHITCOIN position
`LIVE:7upa3ZgctPL7QNaXfaZ3F73JJjekbHQo9xnSarPopump:17893:1`, was an automatic exit, not a manual sale.
The retained hold path peaked at +37.8%. `RUNNER_DOCTRINE_TRAIL_8630` triggered at +15.14%, the first broadcast
failed, the second Jupiter send landed, and the exact whole-position receipt retained +0.391089%. Trigger to fill
was 21.6 seconds and retained trigger-to-receipt loss was 14.75 percentage points. This is one adverse receipt; it
proves a classifier/landing defect, not the return a repaired build would have achieved.

RETURN, full mint `DdLy7GmyFbRoXNt5YCCGe6VF5hTs7gTmLp6PdnQQnMs9`, EXPRESS position
`LIVE:DdLy7GmyFbRoXNt5YCCGe6VF5hTs7gTmLp6PdnQQnMs9:66691:3`, is a second automatic counterexample.
The rapid monitor's positive fluid floor emitted `RAPID_TRAILING_STOP` after a +10.8% retained peak. The exact signed
whole-position receipt was +3.817058%; decision-to-confirmation was 15.407 seconds. Unlike `RAPID_FLUID_STOP`, which
is the negative loss-side branch, this exact label can only be produced when `rapidStopKind7928` receives a positive
floor. It therefore belongs to profit-protection execution, not emergency execution. This receipt also proves a
classifier/landing defect only; it does not prove the counterfactual fill.

## Reproduced source defect

The frozen 9541 parent routes spike, peak-capture and named profit-lock reasons through
`CloseLease.urgentProfitCapture7965`, and both `Executor.startSellRace8083` and `fastLand7980` consume that shared
answer. The three exact automatic runner-floor reasons and the exact positive rapid-fluid-floor reason were omitted.
`BotService.requestSellOffLoop7288` also used a
separate reason list, leaving urgent profit captures on a 5- or 10-second coalescing window even though CloseLease
already treated them as time-critical. All three floor reasons remained ordinary `PROFIT_PROTECTION`, so adding them
to the emergency class would improperly raise slippage; this release does not do that.

## Causal prediction

After a runner or positive fluid floor has independently fired, classify its exact reason through the existing urgent-profit execution
path. The first attempt can use the existing local-first route and unsigned route prebuild; a returned attempt can be
re-requested after the existing one-second fast cadence rather than the ordinary coalesce window. This predicts fewer
avoidable execution delays after trigger. It does not predict the trigger price, a fill, a profitable receipt, or
positive equity.

## Changes and preserved authorities

1. Add only `RUNNER_DOCTRINE_TRAIL_8630`, `RUNNER_HUNTER_TRAIL_9230`,
   `RUNNER_DOCTRINE_LAUNCH_TRAIL_9278` and exact positive-floor label `RAPID_TRAILING_STOP` to the shared
   urgent-profit classifier. `RAPID_FLUID_STOP` remains outside it.
2. Make the off-loop coalesce clock read that same classifier.
3. Preserve trigger calculations, two-mark confirmation, mark freshness, lane hold, exact sell quantity, one-lease
   ownership, wallet checks, fees, route safety and every loss/catastrophe authority.
4. Preserve `ProtectiveExitClass7807` and `SellSafetyPolicy` byte-for-byte against the named parent. Runner trails stay
   non-emergency and keep the existing 500-bps maximum.
5. Add a frozen-parent source comparison and Android regression controls for the four exact reasons, loss-side fluid stop,
   stale cull and manual-sale controls.

## Acceptance and missing proof

- Frozen parent must classify zero of the four exact profit-floor reasons as urgent; candidate must classify all four,
  while both safety authorities remain byte-identical.
- Focused and complete Android XML, runtime smoke, signing/security, predecessor upgrade, release gate and accepted
  artifact must all name the same exact candidate before it is installable.
- A later independent device cohort must retain original trigger, send and confirmation clocks, every failed or
  unanswered attempt, exact partial/final receipts and costs. Strict under ten seconds remains failed until every
  applicable observation passes.
- No 25–200% winner, larger runner, frequency, drawdown, OOM recovery or positive after-cost equity is claimed from
  this source change or a green build.

## Carried open evidence

The four 9493 cost conflicts including 2X2Nitaj, CARDS/VOICES/MASK, phone heap/PSS/GC/OOM, dynamic-floor device
actuation, complete automatic/manual separation, partial/final cash, open risk and reconciled account equity remain
open. LIVE, PAPER, shadow, replay, projection and missing values remain separate.
