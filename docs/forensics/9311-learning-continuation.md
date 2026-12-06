# 9311 learning continuity: migration reads and price provenance

## Identified defect and origin

Audit target: **M02**, with **P02 / L16** outcome-delivery coverage remaining open.

`LaunchpadMigration8911` was introduced by commit
`6571388d2` (`V5.0.8911 — follow a graded coin through its migration`). Its
single-worker executor has a bounded queue of 16 pending reads. The original
`DiscardPolicy` silently declined an overloaded submission **after** `ask8911`
added the pool to `inFlight` and recorded a 15-minute reread timestamp. A discarded
task never executes its `finally` block, leaving that pool in `inFlight` for the
remainder of the process. The same-mint migration proof therefore cannot be asked
for again, even after the cooldown. The policy and ownership sequence were still
present in `ac936754eec89060e7960e0cbff263e8549ccaf2` (9310).

This is a source-established liveness defect with a reproducible saturation
scenario. It is **not** a claim that the user's screenshot identifies a
particular discarded pool or that the failure explains every unpriced outcome.

The unmodified 9310 owner was also compiled separately and exercised through its
actual `ask8911` boundary with a controlled RPC: 18 pools submitted, 17 read, and
the discarded 18th pool remained in `inFlight` when retried after 16 minutes of
logical time. No real RPC or phone performance claim is attached to that test.

## Correction

The queue retains its one worker and 16 pending slots. Rejection now reports back
to the submitting owner through `AbortPolicy`, allowing the exact claim to be
released. Each pool reservation has object identity, so an old rejection or
obsolete queued task cannot remove a newer request for the same pool.
The pending-to-running handoff is atomic. A submission error can cancel only a
task which has not started. If another worker already started that task, the
worker keeps its claim until its own `finally`; submission cleanup cannot admit
a duplicate while that read is running. An already-enqueued cancelled task is
inert if a dispatcher later invokes it.

The existing 15-minute RPC cooldown starts when the worker actually begins the
read. A rejected queue submission has performed no provider work and does not
consume that budget. A provider failure **does** consume its normal cooldown;
repeated observations cannot turn it into a busy retry loop. Duplicate pending
reads still coalesce to one task. A second cooldown check after claiming the pool
covers a preceding read that finishes between the first check and the claim.

The owner exposes `pending9311` and `queueRejected9311` in its migration status.
These count current queue/read ownership and process-local rejected submissions,
respectively. Neither counter certifies that a migration happened.

## Validation receipt

`Aate9311MigrationReadLifecycleTest` exercises the actual production owner and
production executor factory, with controlled read/dispatch/clock boundaries:

1. One running read plus 16 queued reads reject a new pool twice. After the queue
   drains, that exact full mint/pool is submitted and read once; no fabricated
   graduation is recorded.
2. A queued duplicate cannot overwrite its owner. The cooldown is measured from
   the read start, including the exact 15-minute boundary.
3. A throwing provider releases pending ownership but remains rate limited.
4. An old submission's rejection cannot release a replacement claim.
5. An obsolete runnable cannot read or clear the current owner's claim.
6. Thirty-two concurrent requests for one pool reserve exactly one read.
7. A submitter which enqueues and then throws leaves an inert orphan; invoking
   it cannot read or release a newer pool reservation.
8. A worker which begins before its submitter throws retains ownership even
   before recording the cooldown. A simultaneous retry is refused; the original
   read runs once and records its normal cooldown.

The focused JVM boundary run passed **14 tests**: the eight new lifecycle tests and
the six existing `Aate8911MigrationFollowTest` / `Aate8912GradingTruthTest` cases.
It compiles the actual `LaunchpadMigration8911` and `LabelEvidence8386` production
files. Network, application state and supporting chain boundaries are controlled
test dependencies; this is not a device or live-RPC result. The existing tests
retain mint/program/account matching, migration-flag boundaries, time ordering,
extreme-price proof requirements and rejection of the completed pump.fun curve.

## Current prices after graduation

The original `ShadowMark8360.observedTimed8372` path dates to commit `d861c2b81`
(8372). It accepted a fresh cached token-state tick without consulting the
mint's migration proof. The cached pair returned by
`ForwardReturnLabeler7731.observedMark8372` similarly discarded the registry's
source and venue before a shadow consumer could distinguish a completed curve
from the current DEX pool. `typedMark8386` chose and published candidates before
excluding that completed curve. A newer retired-curve mark could therefore
outvote an older but still fresh DEX observation, or make an independent price
recovery believe the mint already had an observed current price.

There were two related provenance losses. `TradeTape8100.notePrice8169` accepted
a source but did not store it or its known venue in the price-only row. The
horizon pricer, introduced in `6ae83d451` (8583), copied every provider rung into
the source-less `offWatchMarks7737` pair cache. This included curve RPC results,
whose callback time then replaced their account observation time. The ordinary
off-watch worker already deliberately kept curve results on their typed reserve
owner; the horizon worker did not follow that contract.

The repaired readers exclude a **named completed-curve source for the same
proven-migrated mint before choosing the freshest current mark**. A valid DEX
alternative keeps its own price, venue and original clock. An unknown source or
venue is not guessed from a suffix, price or market cap. A non-SOL curve uses its
actual migration proof, never SOL-completion price arithmetic. The historical
tick, registry and tape records remain intact.

Price-only tape rows now preserve the supplied source and its existing venue
mapping; they still contribute no executed side or volume. The horizon's curve
rung leaves its result on `CurveReserves7951`, which
`ParallelMarkFanout7088` already publishes before returning its price map. It
cannot copy or restamp that result as `OFFWATCH`. DEX/Jupiter responses and the
independent pool-vault rung retain their current behavior. When the provider did
not supply a pool identity it remains unknown.

### Mark validation receipt

The unmodified 9310 owner harness reproduced five counterexamples: retired curve
tick accepted; newer retired registry curve hiding a fresh DEX in both readers;
retired curve suppressing independent recovery; price-only tape losing
source/venue; and the horizon curve response replacing DEX and surviving
graduation as an `OFFWATCH` price with a newer callback clock.

The repaired focused JVM boundary suite passed **12 tests**: ten new
`Aate9311MigrationMarkProvenanceTest` cases plus two existing paper-mark tests.
It covers before/after graduation, another mint's proof, non-SOL curves, source
classification, same-mint identity, a fresher retired curve versus an older
usable DEX price, absent/future/expired marks, delayed older tape deliveries,
executed versus price-only rows, and the horizon curve/DEX response sequence.
The horizon source-wiring assertions remain in `Aate8583HorizonPricerTest` for
the full Android run; they were superseded to preserve provider identity.

The harness compiles complete production migration, shadow, tape, evidence and
mark-identity owners. It extracts the current observed/typed/off-watch methods
verbatim from `ForwardReturnLabeler7731`; app, provider, cache, witness and
downstream fan-out boundaries are controlled adapters. Source hashes and exact
method hashes are retained with local validation receipts under
`validation/migration9311` and `validation/migration-marks9311`. These tests do
not establish phone latency, migration frequency or profitable execution.

## Scope and acceptance

This change restores the opportunity to obtain a migration proof. It does not
declare a pool safe, accept missing price evidence, alter account parsing, change
entry/exit policy, or turn an observed price into realized profit. It leaves
position identity, holding policy, partial quantities and raw historical returns
untouched.

Final Android compilation and the exact release artifact remain root release
gates. M02 stays open for a phone trace joining the original mint/decision to its
proven migration, new venue/quote, subsequent marks and held-position outcome.
The broader per-lane buy-band/shape/holding discovery and historical winner
replay targets are not closed by this scheduling repair.

## BUY decision reference versus the later call mark

The user's 9309 capture identifies an implausible GV4 `Fill vs Decision` value.
The recovered historical journal rows establish one full position, separately
from the 04:39 9309 runtime capture:

- Full mint: `GV4MKSGnQXPhwE7VtyqxrJYSb29VzgjqBjAVQj5uZgc8`.
- Position: `LIVE:GV4MKSGnQXPhwE7VtyqxrJYSb29VzgjqBjAVQj5uZgc8:1318:18`.
- BUY row 67148 at 1796493536644: 0.051700 SOL, 118733.826231 tokens,
  recorded fill USD 0.000024775837630944206. SELL row 67153 at 1796495086520:
  0.048827875 SOL proceeds, the same quantity sold, zero remaining.
- Raw journal basis: **−0.002872125 SOL / −5.5553675048%**. The position CSV
  rounds this to −0.002872 SOL / −5.56%. Its separately joined canonical outcome
  is **−0.003140847 SOL / −6.075139%**. The CSV's −0.000268847 difference uses
  its rounded journal value; the difference against the raw journal value is
  −0.000268722. These are distinct accounting/precision bases.

The input is `coin_grades_journal_rows.json`, source lines 934244–934245,
recovered at `/workspace/scratch/e6bfd8c86345/evidence/`, and the independently
joined position CSV at `/workspace/scratch/289073b5a9c3/work/positions1.csv`.
Those rows preserve the buy/sell signatures, full position, quantity and realized
outcome. They do **not** preserve the original ExecTrace decision-price source.
That CSV's `buy_fill_vs_executor_mark_pct` is 2.5%; it is not the supplied
`Fill vs Decision` diagnostic. The original near-zero writer cannot be assigned
from these rows alone.

The code defect is independently established. `Executor.liveBuy` passed mutable
`TokenState.lastPrice` and its observation clock into `ExecTrace9087`, while
passing the immutable execution ticket's `createdAt` as the decision clock.
`columns9087` then called that later call-time mark the decision price. A valid
earlier approved price and a later near-zero call mark therefore produced a huge
fill-versus-decision number unrelated to the realized position return.

The repaired owner keeps the original raw `px` and `pxAgeMs` fields. New BUY legs
also capture the exact ticket's approved price, its own observation clock,
selection basis, available source and venue, attempt ID and candidate version.
`EntryEconomics8329.approvedReference9311` owns that metadata alongside the
existing approved-price selection: newer seal, immutable mark, bound admission,
then fallback seal. Existing execution consumers read the same selected value
through `approvedPrice9067`. A mark's pair ID comes from that exact immutable
mark. Seal source is captured only from a price fact matching its value and
observation clock. A seal/admission without a bound venue keeps it unknown;
the mutable token-state pool field cannot fill the gap.

The journal's BUY decision price, age and fill comparison now read that exact
bound reference. The later call mark, its original clock and source have
separate columns, including a future-stamped call observation. A missing or
mismatched ticket yields an unknown decision reference. Legacy raw observations
remain readable and reserializable, explicitly labelled `LEGACY_CALL_MARK`;
they are not retroactively claimed as decision prices. Existing report files,
journal fills, raw returns, position identities, partial quantities and fees are
not rewritten. Tiny valid prices and large genuine moves remain valid; the
per-trade ratio has no new price floor or return clamp.

The current `ExecTrace9087` drift consumer is display-only: `liveDrifts9187` feeds
private `means9187`, then the brief's `line9187`. Since 9197, PAPER fills use their
own quote. There is no current Executor `liveDrift9187` consumer. The brief now
excludes legacy BUY references whose sealed decision price is unknown. Its
pre-existing bounded aggregate and nearest-time position association remain
diagnostics, not realized learning evidence or substitutes for exact
signature/position reconciliation.

### Decision-reference validation receipt

The focused JVM run passed **24 tests**: ten new
`Aate9311DecisionReferenceTest` cases; thirteen existing execution-trace,
fill/quote, drift and withdrawn-trigger cases; and a comparison of the actual
9310 versus repaired approved-price owners across **675 combinations**.
Every approved numeric result matched, including absent clocks, invalid prices,
valid tiny prices, and bound/unbound admission proofs. The new tests cover an
unrelated later near-zero call mark, seal/admission precedence, identity
mismatches, unknown provenance, JSON preservation/restart, an authentic tiny
approved reference, an unclamped +900% move and per-signature quote association.

A separately compiled original 9310 `ExecTrace9087` reproduces
**16,700,000.00%** from a controlled near-zero call mark and calls its 100 ms age
the decision-price age beside the earlier ticket decision clock. With the
immutable approved reference supplied, the repaired owner reports the designed
**+1.00%** comparison while preserving the same raw near-zero call observation.
This is a synthetic source counterexample using GV4's recorded fill; it does
not reconstruct GV4's missing historical decision reference or price writer.

The harness compiles complete production ExecTrace, HeardClock, lane identity
and journal-quantity owners, with the immutable intent/proof types and approved
reference methods extracted verbatim. App, provider and dashboard boundaries
are controlled dependencies. Exact source/method hashes and before/after output
are in `/workspace/scratch/49e408b8992d/validation/decision-reference9311/`.
The full Android build and subsequent phone observation remain necessary;
neither this diagnostic repair nor the historical profitable position closes
the release's timing or profitability acceptance.

## Carried 9310 checkpoint test failure

`Aate8085SignedTxIdentityTest.setupFollowUps` still required the literal
`o.put("_outcomeFwd8085"` in `LanePlaybook7907`. In 9310 the ordered checkpoint
already froze `outcomeForward8084` into `PlaybookCheckpointImage9310.Outcome`
values and delegated encoding to `PlaybookCheckpointImage9310.booksText`.
That serializer retains `_outcomeFwd8085` and its `n,sum,wins` string schema;
the original `LanePlaybook7907.ensureLoaded` decoder remains in place.

Only the stale test expectation changes. It now checks the production delegation
and executes the real serializer, requiring the persisted value
`3.0,5688.0,-1.0`. Its original decoder/source assertion remains. No checkpoint,
restoration, learned-door or transaction source owner was changed for this
failure.

Validation against the current worktree passed the **303-test Cortex pure-model
runner**, including six checkpoint schema/restore/concurrency cases, and the
requested **40-test PerCoinTruth/LearnedDoor owner harness**. An additional
**three tests** compiled the revised `setupFollowUps` method and the production
checkpoint and original outcome-decoder methods verbatim. A minimal field holder
verified checkpoint → decode equality for large positive, negative and unknown
winner-count outcomes, and a legacy two-field row kept its unknown winners
through the new checkpoint and another restore. Hash receipts and outputs are in
`validation/cortex9311`, `validation/learning9311` and `validation/playbook9311`
under the current workspace. These focused runs do not claim execution of all
13 methods in `Aate8085SignedTxIdentityTest`; the full Android suite remains the
release gate for that whole class and application wiring.
