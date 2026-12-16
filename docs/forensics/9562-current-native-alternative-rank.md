# An unexecutable setup cannot displace a current LIVE setup

Source parent: `423897fb97bdbde9c82c2bc210b9984d7e9b00e6`. This is an isolated source repair, not a build or a handset result.

`LanePlaybook7907.strategyPick8153` includes a bounded timing adjustment. The second ranking in
`CandidateAdmission8136.bestSetup8153` does not. That second ranking originally selected the largest historical setup score
before checking each setup's executable move for the current mint. It could replace a good current setup with a bad
alternative and then reject the mint for the alternative's lack of net room even while the good current setup held.

A paired host fixture exercises the actual extracted first ranker, second ranker and strategy/economics handoff.
The candidate's mint, size, cost, fired setups and modeled moves do not change. FIRST_PULLBACK has 12% current gross,
BREAKOUT_RUNNER has 1%, and the sized round-trip cost is 3%. Only the latter setup's historical mean moves from 24% to
26%, with standard error 2 pp. The first ranking stays FIRST_PULLBACK in both rows. The parent admission rank changes
to BREAKOUT_RUNNER at 26% and fails the existing economics guard. The candidate keeps FIRST_PULLBACK in both rows.
The synthetic replay uses a stable mint identifier; it does not claim these staged facts were observed for that mint.

The restriction applies to alternative selection only when the current LIVE selected setup is also the native
qualified setup, has the current fire, carries a positive finite cost size, and clears existing candidate-local economics
and critical-data/price/safety predicates. Alternates then need their own current fired identity and exact existing
size-matched economics before the historical ranking may propose them. PAPER and unqualified inputs are unchanged.
When both alternatives are executable, the independently active native setup retains ownership while its named
setup/timing evidence is supported. Swapping positive historical scores alone cannot move it. A certified native loss
can still refuse or fall through to a viable alternative under the original policy. Historical evidence still qualifies
setup/timing support and can rank alternatives where no supported current native is protected. The actual
record-door, typed safety, structure, data, quote,
route, and live wallet gates remain in charge. No change to certified per-coin doors or realized P&L.

Focused host witness: 3/3 with a controlled adapter for price and label store, real production ranking and cost predicates.
Full production admission unit fixtures are added for Android CI; they are not run on the host witness. Separate upstream
selection, stage/origin doors, quote/receipt replay, installed behavior and trading outcomes remain open.
