# AATE 5.0.9641 pair-hydration handoff

## Named baseline and observed failure

The release baseline is accepted main `054a40fffaa39ba7dafeef94ca599d6a35499565` (5.0.9640). Its complete PAPER
device window retained 522 original-heard episodes: 270 decided strictly under ten seconds, 250 failed that ceiling and
two were still pending. The bounded HEARD scheduler handed off 184 claims and completed a full pass for 172; only 12 did
not complete. Scheduler capacity therefore does not explain most misses.

The same capture recorded 404 `INTAKE/PAIR_PENDING_HYDRATION` returns. Only 22 exact lane-input callbacks ran (six market
cap, 15 liquidity and one birth), because a no-pair mint returns before any lane can register an input defer. Source trace
found the provider worker could accept a fan-out or fallback price into `TokenState`, but `requestEntryHydration6647`
discarded the fallback result and never returned the answer to the mint. The next pass depended on unrelated supervisor
selection. This is a causal handoff defect, not evidence that a token should trade.

## Engineering change and prediction

`EntryHydrationWake9641` snapshots the exact mint's feature revision, accepted price and observation clock before and after
the existing fan-out plus serial provider cascade. Only a new positive, finite, dated price is `ADVANCED`. The completion
then requires all of the following before scheduling the existing full fast-lane pass:

1. the runtime is still running;
2. the captured runtime generation remains current;
3. LIVE/PAPER mode is unchanged;
4. the watchlist still contains the identical `TokenState` object.

Unchanged or absent replies cannot wake a mint. The wake is keyed to a ten-second observation slot and the existing
fast-lane single-flight still applies. The prediction is narrower than “more trades”: a provider price accepted after a
pre-lane pair return receives an immediate ordinary pipeline re-read instead of waiting for unrelated selection. Lane,
FDG, safety, cost, wallet, sizing, route, signing, stop and sliding-floor authority are unchanged.

## Measured comparison contract

The first successor capture must report `entryHydrationWake9641` together with the complete original-heard population,
pair-pending count and per-mint terminal path. Compare against 9640 by full mint/source/episode, not rolling subtraction.
Required evidence is:

- hydration completions split into advanced, unchanged and no-usable-price;
- advanced completions split into exact reruns and generation/mode/token/stopped refusals;
- each rerun's first sight, pair return, provider observation time, first lane result, FDG result, ticket, call, send and
  confirmation or exact last refusal;
- strict original-heard under-five and under-ten-second populations including waiting, never, late and pending;
- allocation MB/min, GC blocked share, PSS, worker saturation and service restarts;
- for every automatic lot, exact costs, partials, executable-net peak, fluid floor, trigger, dispatch, receipt, final cash,
  open risk and drawdown. Manual, PAPER, shadow and missing outcomes remain separate.

Acceptance requires no lost baseline mint/stage, no duplicate buy, no stale-generation wake and no safety regression. A
source test or green Android build does not establish improved discovery, timing, automatic 25–200% winners, >200%
runners, frequency or after-cost equity. Those outcomes stay open until matched device and exact receipt evidence exists.

## Regression and rollback

Pure tests cover first-price advancement, unchanged/missing suppression and feature-revision throttle cases. Source wiring
tests require generation, mode and token identity checks and the ordinary full-pipeline wake, while forbidding direct buy
or FDG authority. The existing provider-order and coroutine tests remain mandatory.

Reject or roll back the candidate if an unchanged completion loops, an old generation/mode/token wakes, a prior unique
mint or stage disappears, timing/GC/PSS worsens without a matched causal explanation, any protection weakens, or Android
release verification fails. Four 9493 cost conflicts including 2X2Nitaj, exact dynamic-stop/fluid-floor receipts and
independently reconciled LIVE account equity remain unresolved.
