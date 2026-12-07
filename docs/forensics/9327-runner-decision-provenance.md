# Runner pick and decision provenance

## Source defect and scope

The hunter's existing `admitted` and `firstGate` counters describe the first
`ForwardReturnLabeler7731.observe` callback inside a pick's original thirty second
window. They do not identify an admission decision, an FDG allowance, a ticket,
an execution completion or a confirmed fill. An aggregate evidence funnel counts
candidate/lane episodes, which is a different population from hunter picks.
Without the original full pick identity, those two aggregates cannot be joined.

This change extends the existing `DecisionEpisode8535` journal. It introduces no
second trading authority, per-print log, database write on the decision path, or
permission to extend a pick's window.

## Recorded identities and clocks

The hunter records each accepted pick once with its full case-sensitive mint,
original pick time, original price, existing process-local dispatch identity,
runtime mode and generation. A journal-owner process UUID distinguishes process
instances. The record identifies whether the existing dispatch callback was
invoked, absent or threw. An invoked callback does not prove evaluation completed.

The pick's identity travels with the immutable `EntryPick` in market-cell evidence.
Admission may link it only when the full mint, clock, identity and price match a
retained original pick and the assessment lies inside the unchanged window.
Equal mint/time values do not merge a replacement pick. Reading hunter evidence
also verifies the original object is still the active pick, rather than matching
only its timestamp.

The first labeler callback keeps its lane, source decision clock and verdict in a
separate field, with no invented candidate version. It is deduplicated by the full
original pick identity, so two accepted picks with an equal clock keep separate
first verdicts. A candidate link comes only from the candidate's captured pick.
Its journal preserves the owning lane, actual
candidate version, chosen setup, admission terminal/reason and decision clock.
If the same episode is reassessed with another or absent pick, it is marked as a
conflict and must not be attributed as an exact pick outcome.

FDG, ticket and execution callbacks retain whether their producer supplied the
exact candidate version. A latest-version fallback is explicitly inexact. Desk
attempt IDs retain their original text; the exactness check also checks an
attempt's lane, mint and version. An `EXEC` callback remains a callback receipt,
never a claim of transaction finality or profit. Later stages can be observed after
the pick window ends without renewing entry permission.

All candidate episodes, including a `CHAIN_CURVE_READ_8951` source context, retain
the source and scanner strings captured when assessment starts. Those strings are
observed context, not proof of which scheduler dispatch caused the evaluation.
A curve callback does not acquire an invented hunter pick.

## Bounded exports

The existing journal retains at most 256 pick records and 512 candidate episodes.
The existing pipeline hunter status includes the latest eight full pick identities
and at most 32 retained candidate rows per pick, with explicit omission counts.
The existing diagnostic export adds a pick source with a limit of 64 picks and
nested retained candidate rows. It shares the existing byte/time budget and reports
its own sample receipt and omitted rows. These are bounded process samples, not
complete history. A missing retained link means there is no exact link in the
sample; it does not prove the candidate was never evaluated.

## Related authority composition review

`watchFirst7994` previously returned from its runner-ticket, specialist and pooled
positive exemptions before testing an applicable durable compatible negative.
It now reads the current cell/band once, preserves the existing sample/coverage
conditions, and checks that exact negative before those exemptions. A cold or
uncovered record stays advisory. A currently positive cell does not fire the old
negative rule. PAPER behavior and the existing numerical thresholds are retained.
The LIVE thin/invalid stand-down also stops stamping `notePositive7975`: absence
of cohort evidence cannot become the positive receipt read by `TradePlan7739`.
The separate ticket and proven-positive paths keep their existing receipts.

The `proof8536` consumer also explicitly preserves a certificate before its older
rehearsal filter. The current source and unproven-edge base reasons do not match
that filter's evidence-door markers, so this is composition protection; it is not
presented as proof of an observed source-refusal demotion. The setup fallback in
`PerCoinTruth9256` now passes the original decision clock into the native cache
reader, in addition to checking the returned source timestamp.

## Verification and remaining evidence

`Aate9326RunnerPickTraceTest` adds twelve owner tests covering full identity,
first-labeler separation, future/expired windows, wrong mint/price/identity,
equal-clock replacement, lane/version isolation, inexact fallback, exact attempt
receipt without fill claims, conflict reporting, bounded retention, curve-source
context and the actual captured-pick production callsites. Two existing evidence
funnel tests remain passing in the focused host witness.

Four added `Aate9325LearnedGateOwnerTest` cases cover the actual watch-first
ticket/certificate composition, cold/positive/uncovered/PAPER controls, and final
source proof context with the exact fallback clock, plus thin-data neutrality at
the actual positive-plan receipt consumer. The focused proof/gate harness
has 44 passing methods including 21 retained methods; the current setup/native
adapter harness has 26 passing methods. The journal harness has 14 passing methods.
These host witnesses compile the actual owners or exact production blocks with
documented external fixtures. They are not Android, device latency, transaction
finality or profitable-trading acceptance.

The complete release must run the preserved Android suite and source gates.
A successor process export is required to demonstrate that real picks and curve
reevaluations carry these identities through their actual decisions. Profit claims
still require exact signed buy/partial/final-sale reconciliation and causal price
paths. The new schema cannot reconstruct identifiers absent from older captures.
