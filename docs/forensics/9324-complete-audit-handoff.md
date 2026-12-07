# Allocation, economic restart and diagnostic continuation — 5.0.9324

Source parent: `7b8a2a430eab9afa25577add088fc6ac3dd3a87f` (published 9323). Version **5.0.9324 / code 9824**. This integrated batch retains all prior source repairs and adds two demonstrated allocation corrections, reconciliation diagnostics, exact economic restart recovery, corrected cash diagnostic basis and a required-test cleanup repair. The full audit remains open: source behavior and local measurements do not establish phone, currentness or trading results.

## Release evidence at this checkpoint

Published **9322**, commit `d86678b5469143d44cae903582083bed055a800e`, has an official successful Build and release gate, **47822133902**. Its runtime artifact **16064150847**, `runtime-logcat-7777`, reports SHA-256 `7e9a4a59de1e90aa7abb1032f3d7042d408511f9130c5088a876120b9b105005`; the runtime artifact has been independently rechecked; its accepted APK has not been independently downloaded in this continuation. The last independently downloaded and reverified APK reference remains accepted **9319**, commit `c2e2b59a8f122aab0fd114ec86c1eb6c5df5604a`. These are distinct evidence states; 9319 is not described as the last officially accepted release.

Published 9323 at `7b8a2a430eab9afa25577add088fc6ac3dd3a87f`, preserving every prior repair and audit identity. Build `47824334708` failed its required-test watchdog, although the independently verified full suite passed all 12,014 methods. Runtime `47824334805` officially passed its initial witness and all device checks, but later raw post-restart evidence exposes a current accounting failure with quantity delta 2,000,000,000. The valid closed fixture is not an intentional orphan. The separate negative 0.019382 cash diagnostic is fully explained by comparing spendable cash against cash including treasury. 9323 has no accepted clean APK. These exact failures motivate N66–N68; neither a successful initial witness nor the full suite alone closes them.

## Integrated changes and limits

| Audit ID | Existing owner change | Local evidence and remaining boundary |
| --- | --- | --- |
| N63 | `TradeHistoryStore` retains one detached, unmodifiable raw row-reference frame for each captured journal revision. Capture and reuse both take the existing journal monitor. Validation remains outside that monitor according to existing rules, and the validated result names the captured raw revision. | Seven new and 17 retained owner methods pass. Frozen 9323 reproduces the three reuse/shared-container failures while four behavior/concurrency controls pass. Same-input raw and rolling reads preserve exact outputs with 95.19–99.82% less host allocation in the measured scopes. Mutable row values and changed validation policy remain visible. |
| N64 | `ForensicReconciliation6635` records existing requested, compared and finish identities plus pass duration after the unchanged publication decision. A small helper renders changed journal/position/receipt/cash components at the existing health cadence. | Eight frozen/instrumented owner scenarios retain identical accounting results, business-source read counts and original health fields. Thirty-eight focused and retained tests pass, including five new methods. No accounting read, retry, worker, publication authority or currentness relaxation is added. N58 remains open. |
| N65 | `ForwardReturnLabeler7731.observationState8521` passes primitive path arrays directly to JSON and iterates the two recent deques under the existing owner monitor. | Seventeen retained/new actual-owner methods pass on both frozen and repaired source. Complete JSON output/failure matches for 403 cases. Unmodified AOSP API 26/30/34 implementations each pass 10,046 constructor controls and the same 403 owner cases. Populated-path host allocation improves 2.42–3.53%; the empty-path case shows a small 0.19% increase and no saving is claimed for it. |
| N66 | Atomic economic checkpoint with an explicit storage frontier and exact active prefix receipts; shared-frame canonical and quantity restore; separate unresolved legacy exposure. | Thirty-three new store/replay/restore methods pass in the documented owner harnesses. Frozen source reproduces duplicate folding and position ownership failures. Unresolved provenance cannot authorize migration, positive supersession or synthetic duplicate refunds. Exact Android restart evidence remains required. |
| N67 | Journal cash diagnostics compare cash plus treasury from one atomic ledger capture. | Five new methods pass. Treasury-only difference becomes zero while genuine cash drift and unavailable reads remain visible. |
| N68 | Required concurrency-test cleanup drains without blocking before its bounded producer join. | All four original identities and assertions remain. The prior watchdog race is reproduced and fixed; production queue and CI gates are unchanged. |

The restart repair is recorded in [atomic economic checkpoints](9324-economic-carry.md), [canonical position and lot restoration](9324-carry-consumers.md), and [canonical paper replay](9324-canonical-prefix-replay.md). Original active prefix receipts retain their full position/mint/lane/class, price units and partial ownership. The stored prefix frontier uses append ordinals rather than event timestamps. A legacy prefix with no recoverable frontier remains explicitly unresolved and its original bytes are preserved; no guessed multiplicity, invented BUY, unrelated same-mint allocation or automatic cash refund can make it appear clean.

The separate [cash diagnostic repair](9324-journal-cash-diagnostic.md) compares cash plus treasury in one atomic capture while preserving real discrepancies and unavailable reads. The [required-test cleanup repair](9324-required-queue-cleanup.md) removes only a cleanup deadlock; all original methods, production queue behavior and gate requirements remain.

Detailed owners, source hashes, fixtures and measurement boundaries are recorded in [raw journal frame](9324-journal-raw-frame.md), [reconciliation diagnostics](9324-reconciliation-diagnostics.md), and [pending-path serialization](9324-observation-path-serialization.md), with JSON companions beside each document.

The raw journal frame is structurally immutable: its container cannot change, but it retains the same `Trade` references as the old shallow snapshots. It does not cache new eligibility decisions or freeze mutable P&L. All nine journal mutation/revision sites remain under their original monitor. Changed policy, changed row data, concurrent writers and an in-progress multi-step mutation have explicit controls.

The serialization change removes intermediate boxed lists and container copies; JSON still boxes numbers into its own storage. All four path fields, point shapes, order, clocks, finite/nonfinite outcomes, checkpoint budgets, compressed transport and restore rules remain. Android's compact serializer still returns null for the nonfinite path fixtures, while the Maven host implementation throws; frozen and repaired owners retain each implementation's original behavior.

The runtime evidence motivating these owners comes from rejected 9321 run `47805180002`, not a measurement of this new source. Its sampled raw-journal copy and pending-serialization stacks identify work to inspect, but do not assign all GC or elapsed time to the changed methods. All reported allocation reductions above are equal-input host measurements. No whole-phone GC, five-second latency or trade profitability improvement is claimed.

## Reconciliation remains an operational requirement

N58 retains its original failure and closure condition verbatim: the 9321 bounded witness completed with a stale forensic proof even though old displayed deltas were zero. The completed sample represented an earlier journal state while newer replay and canonical positions advanced. The earlier N62 repair preserves row/revision provenance. N63 removes demonstrated repeated row-container work. N64 explains future component/pass movement. None of those facts proves that a completed proof now catches current state within the original bounded witness.

Keep the original currentness, complete-receipt, conservation and publication predicates. A completed or published diagnostic pass can become stale; diagnostic fields cannot certify it as current. A genuine current accounting discrepancy remains a failed verdict. No additional dropped-wake source defect was established from the retained 9321 evidence.

## Complete audit and historical contracts retained

The [full audit ledger](9310-full-audit-ledger.md) preserves **all 196 published predecessor rows verbatim and in order**, then adds N63–N68: **155 current IDs plus 47 historical IDs, 202 total**. The [complete disposition](9324-audit-disposition.json) retains every prior description, owner, original status, source mapping and closure requirement; it refreshes integrated source hashes and appends the new follow-up links. All **30 locked rules** and the original runtime, device, signing and ART observers remain unchanged.

Every original owner target remains active, including CORE, CYCLIC, MOONSHOT and PROJECT_SNIPER source-time/cap provenance, candidate-specific approved and submitted size, actual canonical fill basis, and position-specific holding/partial/exit ownership. The same full mint, entry episode and position must remain traceable across migration and re-entry. Authentic large winners and losses remain intact. No learning episode, pricing obligation, risk limit or strategy rule is removed by this batch.

Earlier source-preparation rows and counts remain historical records. The new continuation adds evidence without renumbering N56–N58 from concurrent 9322 or any older current/historical item. All 202 items remain operationally unclosed in this disposition until their own required evidence supports closure.

## Exact test and delivery requirements

The frozen source inventory expects **12,068 full methods and 5,234 required methods**, retaining all 12,014/5,167 predecessor identities. There are **54 new methods** and **13 retained historical methods newly required**. Every prior selector occurrence remains in its original order, including existing duplicate occurrences; no method is ignored or removed. Exact class/method identities and workflow hashes are recorded in the disposition. These are expected identities, not Android execution claims.

Retained test adjustments preserve method identities and the original validation, lock, row/revision and accounting requirements. Fixtures save/reset/restore the new raw memo when they temporarily rewind the journal. Source assertions now follow the same row/revision capture and outside-lock validation through its actual owner; the forensic assertion additionally preserves the existing count of state-key reads. The historical comparator and acceptance tolerances are unchanged.

The exact published 9324 candidate must pass Android compilation; actual required/full XML with zero failure, error, skip, duplicate or missing identity; historical-method preservation; signing, security and version checks; API35 in-place upgrade; the original runtime observer and background/doze/screens/restart checks; and accepted-byte publication. Independently downloaded accepted APK bytes must match the verifier SHA-256 before claiming that delivery verified. A source inventory and host witnesses are not executed Android results.

After publication, append the exact commit/tree, run and artifact IDs, XML totals, original runtime verdicts and accepted APK hash. Keep primary and restarted processes separate. Seeded PAPER activity, an emulator install and the owner's funded LIVE phone each require their own evidence.

## Continuing work

The rolling target remains open for owner-phone GC and responsiveness, complete waiting-population timing against the five-second goals, actual-money reconciliation, retained historical input coverage, every lane/trader's attributable entry/hold/partial/exit path, and after-cost realized outcomes. Preserve all original closure requirements rather than substituting another green build for those results.

The platform-paused monitor and prior browser handoff remain untouched. Authorized foreground repair and exact release verification continue without a new generic permission request.
