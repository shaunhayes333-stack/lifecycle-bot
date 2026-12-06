# R13: the forming-run trial reaches its live consumer

## Concrete producer/consumer defect

R13 retains the owner's 4 December choice: in PROJECT_SNIPER, MOONSHOT and CORE, an independently identified forming run passes the chase heuristic in paper. Live needs at least 100 passed coins whose own-print managed returns have `mean - 2 SE > 0` after the existing 3% modeled round trip.

Before this repair, `LiveEdgeGate7877.formingRunPass9257` filed `FORMING_RUN_PASS_9257` through `notePassed9257`. That producer populated a pooled research side. The live consumer, `PerCoinTruth9256.passProven9257`, instead required an earlier profitable LIVE position of the same mint and setup whose `clearedDoors` contained that exact reason. The pass producer never wrote that authorization stamp. The `passProvenPure9257` test used in the status report was not used by the live consumer. A passing report therefore did not establish the live exception it advertised.

The historical success of 8096/8114 remains a design reference. This defect does not justify a blanket ticket exemption: the owner subsequently selected paper-first validation, and current run formation, safety, prices, executable cost and position rules remain requirements.

## Repair and scope

`LiveEdgeGate7877.formingRunTrial9302` is the shared producer/consumer seam. It still requires a currently forming run and one of the three named lanes. Those cheap checks precede public-key validation. A bounded exact-key cache avoids repeatedly decoding already validated full mints. Only an actual PAPER chase pass enrolls a sample. LIVE does not add paper votes.

`FormingRunProof9302` keeps the first decision timestamp for each exact full 32-byte mint and lane. A second sighting, even after the former ten-minute deduplication window or a restart, cannot add another sample. Lanes have separate evidence. The old pooled totals are retained as diagnostics and do not seed this proof because their distinct-mint, lane and mode provenance is unavailable. The book is capped at 20,000 identities; at capacity it stops enrolling new identities instead of evicting them and allowing duplicates.

The existing grade worker replays the mint's own recorded prints after the existing 33-minute due time. Entry delay, entry window, 30-minute management horizon, 15% stop, trail of 15% after +25%, and 3% modeled cost are unchanged. The new trial requests complete-horizon evidence: a witnessed stop can close the unit early; otherwise its exit uses the first valid witnessed print at or after the management horizon, within the bounded 32-minute path query. A positive mark from a short, still-open path cannot count as a completed winner, including when a later observed horizon exit lost money. The opt-in completion check leaves other replay callers unchanged.

Missing, unfilled, disordered and future-dated paths do not produce positive samples. Their original identities remain eligible for later grading. The live proof requires **zero unresolved matured entries in that lane**, so 100 priced winners cannot hide an unpriced mature member of the same trial. An observation still waiting for its management horizon does not block an already established record, but it becomes unresolved when that horizon matures. Missing outcomes are not recast as fabricated losses or profitable fills. Pending, missing and unresolved-matured counts are reported beside the proof.

The book persists both pending identities and completed results in `forming_run_proof_9302.txt`. A single coalesced background writer writes and syncs a replacement snapshot before publishing its revision as durable; decision threads do not write the file. Only one write is queued or running, and a failed write leaves new proof ineligible until an enrollment or grade tick retries it. The file declares its row count, and malformed or truncated snapshots cannot restore only the profitable members. Results become eligible only at the clock when the phone graded them; an earlier decision cannot borrow a later grade. In the app, proof also waits for its snapshot revision to be durable. The live consumer calls the existing `passProvenPure9257` on that lane's eligible unique samples after those coverage and durability checks. A valid pre-existing exact-mint clearance remains an alternative. There is no model-sign waiver and no new return threshold.

This is a managed path study, not reconciliation of actual money. Its 3% modeled cost is not a quote or a replacement for the candidate's current executable costs. Passing R13 clears only this chase heuristic; actual price, safety, venue, cost, sizing, holdings and execution gates continue to decide whether a buy can execute. No production profitability or completed live fill is asserted by this code change.

## Bounded proof diagnostics (5.0.9303)

The compact capture now includes the proof as a separate `runtime_health.formingRunProof9302` object, and the full report has a separate three-lane status line outside the older 900-character pooled-door clipping. The sample has its own clock and reports `NOT_LOADED` without causing a load. Loaded lane records expose count, mean, the same two-standard-error lower bound, pending, missing, unresolved matured coverage, statistical eligibility and durable eligibility. The book revision, written revision, outstanding-write flag and queued/running-writer flag distinguish insufficient proof from a write that has not completed. Old pooled counts remain explicitly non-authoritative.

The diagnostic reader reuses existing scalar evidence under the book's existing monitor, bounded by three lanes and 20,000 stored identities per lane. It allocates no entry copies, price paths or full proof arrays and performs no grading, file loading or writes. JSON and status formatting run outside the monitor. The proof's entry criteria, timing, statistics and live fallback are unchanged.

## Verification

`Aate9302FormingRunProofTest` exercises the production paper producer, grade worker and live consumer together. It covers a fresh first-entry mint after 100 completed unique paper samples; failure before the grade clock; repeated sightings; lane separation; rejection of legacy aggregate votes; missing, short and future paths; gross gains below modeled costs; nonforming or live-only observations; persistence, exact mint validation and immutable votes; and the difference between complete trial paths and unchanged legacy replay. It also checks that 100 winners cannot hide a missing matured observation, that an unresolved identity can later complete, that cached proof notices a new observation maturing, and that a truncated file cannot silently drop cohort members. Existing 9257 tests retain the sample-count and two-standard-error boundary checks.

This is focused policy and replay verification. Android integration, on-device capture and actual subsequent trading performance require the deployed build's evidence.

`Aate9302FormingDiagnosticsTest` additionally exercises the production DTO, JSON formatter and actual first full-report supplier. It checks unloaded-state preservation without worker or file activity, statistically valid but undurable proof, pending versus matured/missing coverage, historical clocks, null empty statistics, old pooled counts without authority, and all three lane records surviving the former clipping limit.
