# A22 — CASHGEN moving pools comparison: evidence gap
Exact source baseline `b2ec0a0`. Original A22 remains **open** in
[the audit index](aate-audit-closure-index.md). No strategy, target, sizing
or execution behavior changed.

## Exact current contract

`SpecialistBrainBridge7542` emits CASHGEN's `CASHFLOW_SCALP` /
`cashgen_native_quick_bank` (with liquidity-depth, order-flow and turnover
tags). But `LaneHolds8418` defines a 45-minute MARKET_MAKER contract for
both CASHGEN and TREASURY, and `DeskMandate9336.CASH_TARGET` is +15%.
`CashGenerationAI` also has its own exit checks and contextual target;
45 minutes is a contract/backstop, not every trade's observed hold.
`LaneHunter7297` treats continuation and liquidity expansion as eligible
for both desks and shares a treasury-feed path. None of those labels proves
execution in a distinct moving-pool policy. A21's separate claimant-owner
audit is not assumed corrected, so same-mint current hunter labels cannot
retroactively establish the owner of a historical decision.

## Existing samples

1. The available `aate_edge_dataset_8537_1797161002710.jsonl.gz`
   (SHA-256 `f75f530e33f00c1e3e9a254da6074eea18297918a965919ef5c409b4aa83d304`)
   contains **49,184** candidate-label rows; **1,176** CASHGEN rows,
   representing **1,153** mint+decision-time keys and **721** mints,
   11 Dec 13:14 to 13 Dec 10:59 UTC. All CASHGEN forward target rows
   have the same **5-minute** horizon. Twenty keys repeat, five disagree
   on the exported net label. The 986 fillability and 23 witness flags
   aren't a signed order or cost ledger. The 499 side tape addenda
   include 79 STOP_OR_TRAIL, 227 OPEN, 184 AMBIGUOUS_TIME and 9
   STALE_HORIZON. Neither the modeled cost fields nor these addenda
   identify a matched incumbent/alternative pair with exact pool,
   position, build-policy, executable fees, failures and settled fills.
2. A private 5.0.9561 handset checkpoint contained one continuity expiry
   and three later chase refusals for a single market. These were recorded
   buy refusals, not confirmed trades or failed signed swaps. The deployment
   snapshot does not show a comparable alternative entry and exit; it is
   not policy or wallet-equity evidence.

## Required next evidence
Freeze two policies before replay (unchanged baseline versus short-window
moving-pool research arm), with identical mint, exact pool, decision clock,
depth, size and quote availability. Pair by the immutable decision/position
and transaction identity, not symbol, lane label or rounded time. Use the
same as-of tape/availability for both; log skipped/no-route, refused,
pending, expired and confirmed attempts separately, including actual fees
of failed sends and incomplete exits. Simulate only timestamped executable
quotes with independent observed failure/latency evidence, and mark
counterfactual/unresolved inventory separately. Compare each coin and the
time its capital was tied up; no realized or modeled net SOL/hour is
claimed here.

Run the no-network coverage checker:
`python lifecycle_apk/ci/cashgen_replay_coverage_a22.py <edge-8537.jsonl.gz>`.
Three focused tests passed. The checker counts evidence and explicitly
leaves the economic comparison unset until an independent execution join
exists. No orders, Android build, or push.
