# Per-mint entry review after 9554

Source: 9552 handset pipeline at 22:08 Brisbane, exact live position IDs
cross-checked with the 22:36 export. The latter identifies the exporter,
not necessarily the decision build of all older rows. No fills are replayed here.

| Mint prefix | Entry evidence retained | Observed outcome |
|---|---|---|
| LAST / 5o84YapLYe | MOONSHOT BREAKOUT_RUNNER, market hunt; original runner peak preceded the purchase by 9h51m. Earlier native observation lacked liquidity; a later economics refusal lacks matching tape. | 2.351s decision to confirmation, −0.010456739 SOL net; no positive retained held mark. |
| edgekit / 3Q6cD5BbY1 | EXPRESS/QUALITY impact/exhaustion refusals 21:50–21:52; MOONSHOT HOLDER_SURGE bought at 21:57. The refusals were different tickets and pool evidence differs. | 2.738s decision to confirmation, −0.005224162 SOL net; no positive retained held mark. |
| 51vkEs / 51vkEsAG6r | MOONSHOT FIRST_PULLBACK_AFTER_RUN; native ELITE read included acceleration and breadth, quote mark age 5.1s. | 2.490s decision to confirmation, −0.004727408 SOL net; no positive retained held mark. |
| RIPS / Byaa1S6qqD | Same named FIRST_PULLBACK_AFTER_RUN lane as 51vkEs, different mint, mark age 0.4s and different hunter inputs. | 1.993s decision to confirmation, +0.004062806 SOL net; 24.9% held peak is an estimate. |
| Elves / 7V3jHQVbGV | Discovered at a recorded age of 5s. Express qualified natively; retained stages also record unread data, concentration and safety refusal. Later chart showed +7458%. | No joined fill; no permission to retroactively disregard liquidity or safety. |
| DOLLARs / BdBZBAvraB | Three native desks qualified, but the trace contains missing data, LP proof refusal and −1.9% expected net for a retained window. Later chart showed +1348%. | No joined executable entry; these observations might be different windows and are not an at-size missed-profit receipt. |

Source reproduction: a near-high named setup could become executable because
buy pressure was finite (even 0% or seller led) and unsigned turnover cleared
the acceleration floor. A measured falling leg was also ignored. Regress both
cases against the shared setup authority; retain real buyer-led acceleration
without requiring five minutes of candles from a fresh mint. An independent
reclaim keeps its own rules. This is not yet proof of how LAST was admitted:
its exact decision feature vector was not included. Do not install a blanket
post-peak refusal: the report also contains a profitable post-peak entry.
No changes to exits, safety, size, or rollout settings.

## Early runner bank audit

Re-runnable command: `python3 tools/early_runner_bank_audit.py <edge-dataset.jsonl.gz>`.
Input: existing 49,184-row, 7,430-mint historical Edge export, not the 9552 handset.
Take the first retained PRE_IGNITION/IGNITION decision by mint in the six selected meme
desks at recorded age 0–2 minutes. Do not select by outcome, future peak or approval.
Resolve only observed-completion, fill-based modeled stop/trail outcomes on ordered,
contemporaneous timestamps. An admission flag is not a fill. This is a coverage
and label audit, not a test of a new strategy or a live profit estimate.

| First early modeled decision | Resolved loss | 0–<25% | 25–<200% | 200%+ | Unknown |
|---|---:|---:|---:|---:|---:|
| Admission flag | 13 | 0 | 0 | 0 | 132 |
| No admission flag | 52 | 2 | 3 | 0 | 332 |

Four modeled episodes peaked at or above +200% but ended in modeled losses.
For example, CORE 2qXH2bRt had 91.2% observed buy pressure at about 4.5s of
recorded age, a +288.04% eventual marked peak and −79.50% modeled exit. This
contradicts treating buy-pressure alone or a future peak as proof of a good
entry. Unknowns are separate and too prevalent to rank a new live policy.
A 30-minute model cannot prove retention on a six-hour or multi-day runner.

## Live authority and evidence gaps

| Layer | Source path and actual effect | Status |
|---|---|---|
| Discovery / learning denominator | SpecialistCandidateBooks7803.markReady starts RunnerStudy8852; WATCHING and generic qualification do not take a six-hour watch. Never-READY mints are not counted in that bank. | Verified scope; add causal early observation/outcome comparison without new per-mint polling first. |
| Bank label leakage | RunnerStudy8852 previously updated `conviction` to the maximum at any subsequent READY and exported it next to the original selection time. | Local fix preserves first READY conviction on restart, preserves max as explicitly labeled attribution, and leaves legacy original values unknown. The first READY is not first discovery. |
| Setup activation | SetupAuthority8535 let seller-led acceleration grant near-high setup authority. | Locally reproduced/fixed; same venue, price and risk controls untouched. |
| Setup economics | CandidateAdmission8136 computes current setup gross/cost; legacy READY/BASE historical gross remains shadow. TradePlan7739 in 9554 rejects a reclaim anchored to an obsolete range if the fresh range cannot support it. | Source guard; current installation and net effect not established. |
| Positive pooled authority | Cortex7885.strongCohortEvidence8200 wraps top cohort return as a current candidate's evidence. CandidateAdmission8136 puts it and market pocket evidence in its max edge list and can emit `SPECIFIC_EDGE_PROVEN_8136`. FinalDecisionGate candidate base can stand down a generic WAIT on a nonblank specific admit. | Direct source path traced; exact live flip, alternate witnesses and effect on historical winners not yet replayed. |
| Negative pooled authority | CandidateAdmission8136 timing/falling-hour records may refuse rather than keep a coin waiting; LaneAuthority8577.rolePerCoin9225 restores classified certified refusals. Separately the raw lane-label mean in liveLocalGuard8325 is already advisory. | Separate lane protection/risk from token verdict; test changing only the record while holding the mint fixed. |
| Requote | EntryEconomics8329 preBroadcastRefusal compares the mint's own price and cost; a historical chase-miss mean still decides whether its fixed chase cap binds. | A distinct record-dependent decision, not a discovery or network delay. Preserve exhaustion and executable costs. |
| Sizing | LiveRiskPolicy7807 gathers supported cell/kind return moments for sizing estimates; the call graph includes hard wallet/exposure controls. | Audit whether its actual call path still sizes from cohorts post-9553; do not increase exposure or equate it with selection. |

Next replay unit: full mint + pool/source + candidate/version + phase + decision
time. Persist what was knowable then, keep missed watches and false starts in
the denominator, and attach post-decision modeled returns or signed whole-lot
net receipts as separate outcomes. Compare earlier and later qualified episodes
without borrowing future tape or loosening safety. Report lost winners and
avoided losers separately; do not treat zero buys as an improvement.

## Matched Cortex pair (local)

Same live candidate with the same 5% cost, no independent supported edge or
stage carry, and either no Cortex aggregate or a 91-sample STRONG record
(+37% historical mean, 5% standard error). Ran the production decision
selection block and StageCarry8180 before and after with minimal type and
peripheral adapters. Before: adding that record changed both stage carry and
specific-edge selection from null to the pooled record. After: neither
changed. The independent strategy and paper record controls still passed.
The traced record remains available for research; no risk setting, safety
decision, or signed trade changed. Full admission regressions cover the real
entry point and must run in Android CI before any release. This paired input
test does not measure net returns or prove a handset trade would have flipped.

## A chart runner is not automatically a held runner

`TruePathLabel9264.columns9264` takes its legacy peak over sampled prints
for up to 60 minutes from the decision, not only while the replay is in the
position. All four historical +200%-chart / modeled-loss rows predate the
new fields, so their high relative to actual modeled exit is unknown without
the underlying prints. The additive export now emits pre- and post-exit
marked peaks and timestamps. Equal exit-clock prints are not attributed
to either side; open or ambiguous replays give neither comparison. Old
peak and exit fields, and the trading and learning rules, are unchanged.

Production replay and columns passed three focused tests: stop then rally,
held +210% then direct gap through the floor, unresolved/equal-clock prints.
The gap is priced where the next observation actually was, not at the floor.
A runner policy test must use quotes covering the remaining amount and model
latency. Keep the existing +25% net arm / quarter-bank on floor breach and
leave the rest uncapped unless evidence supports a new policy. RIPS's 9552
verified +24.856% held peak raised the full floor to +9.942%; the later
breach produced +0.004062806 SOL whole-position net. The quarter-bank did not
arm at +24.856% under the explicit +25% rule. Neither case establishes that
a new floor would outperform after costs.

Release gate: 9553 failed six Android regressions (five source-wiring
assertions and Repair6512 automatic learner attribution). Do not publish the
unverified artifact. 9554 runtime passed; its required Android regression
step also failed, with exact full job result still pending at this audit.
