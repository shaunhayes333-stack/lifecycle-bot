# 9320 entry and sizing audit

Implementation commits: `31c37af3c9927464ae6eee7254b470d307c4aab0` and `555010fc43102f8b3538b373f3a76c57e64ee74f`. Both are local source fixes for the unified 9320 build;9319 acceptance remains separate.

The review confirmed duplicate sizing factors on Moonshot,Quality and BlueChip and unsafe mint-only reuse on the shared final gate. Explicit proposal receipts now preserve once-only common shaping and separately record whether mint contributors/probe already ran. The review also repaired future source timestamps in CYCLIC and Project Sniper. No trading thresholds,hard risk limits or profit targets were tuned.

## Evidence

19 new JUnit methods plus8 unchanged historical methods and33 actual-owner/member witnesses pass:60/60 focused controls. Frozen 9319 fails 17 of 33 behavior witnesses while16 preservation witnesses remain passing. The19 new contract methods are tested against repaired source; frozen comparisons use the actual old owners and the same 22 sizing + 11 clock witnesses.

Controlled 1 SOL proposals demonstrate SSI 0.5→0.25 before and0.5 after; lab 0.4 / inventory 0.5→0.16 before and0.4 after; paper-to-live 0.8→0.64 before and0.8 after. With blankmint upstream,common 0.5 plus first contributor 0.8 and probe 0.5 produces 0.20 after, not 0.10 or 0.50. The original mint-bearing SHITCOIN path remains 0.20. These are fixture measurements, not current phone amounts. RuntimeTune6833returns 1.0; the obsolete 0.67 Moonshot comment is not a current factor.

Current depth,wallet and risk-decision caps still bind; unknown depth and risk refusal remain refusal. Same proposal repeats retain the same amount. Different mint,lane,mode,generation,amount,stale or future clock cannot borrow a receipt. Explicit named transforms preserve the original observation clock. New independent toolkit proposals carry no inherited receipt.

## Four lanes

### CORE

No duplicate upstream common resolver on the native path; first final-gate shaping is preserved. Existing exact-current native election and immutable submitted size retained.

**Eligibility and clocks.** CoreNativeDispatch8527 requires elected CORE, same mode, unoccupied position, matching current candidate version/READY book, unchanged native fingerprint/opinions and both snapshots aged0..5,000 ms. An eligible native CORE proposal is allowed even when generic V3 says WATCH. No new market-cap floor or age wait added.

**Sizing to submission.** native.requestedSizeSol (positive finite), otherwise executor.calculateBuySize -> FDG -> authorizer.executionIntent.resolvedSize -> executor.v3Buy.

**Evidence.** `core_without_upstream_resolution_keeps_first_shaping`, `finalExecutorStillConsumesTheExactSealedAmount`.

**Source.** `engine/CoreNativeDispatch8527.kt:24`; `engine/BotService.kt:14147`.

**Operational acceptance still required.** Join full mint/source time/native READY/election/FDG/seal/submission/verified fill. Current phone entry latency, early cap and realized size distributions remain unmeasured for9320.

### CYCLIC

Repaired future mark clocks in both native candidacy and actual candidate/held mark resolver. First common sizing, funded ring allocation and final exact size remain unchanged.

**Eligibility and clocks.** Native and ring use CyclicEntryPolicy8527; score and confidence retain different units. Unknown birth stays unknown rather than confirmed mature. Actual candidate selection requires fresh source-aware price, sellability, no existing economic occupancy and native score. Tick scheduling has no 5,000 USD wallet gate; existing 90s price window retained. Future timestamps no longer become age 0.

**Sizing to submission.** funded ring allocation -> existing cold/proven-edge/calibration shaping -> live wallet 20% limit -> FDG -> fitsAllocation -> authorizer exact resolved size -> executor.treasuryBuy with CYCLIC lane.

**Evidence.** `cyclic_without_upstream_resolution_keeps_first_shaping`, `future_cyclic_native_deferred`, `future_cyclic_ring_entry_deferred`, `future_cyclic_held_exit_deferred`, `all7unchangedAate8527CyclicEntryParityTestmethods`.

**Source.** `engine/CyclicEntryPolicy8527.kt:7`; `engine/CyclicTradeEngine.kt:208`; `engine/CyclicTradeEngine.kt:339`; `engine/CyclicTradeEngine.kt:1063`; `engine/CyclicTradeEngine.kt:1106`; `engine/BotService.kt:9899`.

**Operational acceptance still required.** Exact funded ring/cash reservation, early candidate timing and final fill amount must be joined on the9320process. This patch does not enlarge proven-risk budgets or label a future mark as current.

### MOONSHOT

Confirmed duplicate common factors repaired using actual resolver-output receipt. Blank-mint upstream resolution still leaves first mint contributor/probe to final gate. Entry-context reconstruction belongs to accounting follow-through.

**Eligibility and clocks.** Actual source floor is LaneHunter7297.floorFor(MOONSHOT,1500USD), actual ceiling 500,000 USD, observed liquidity floor 500 USD in both learning branches. Old 5M and 0.67 comments are historical. Native scoreToken still enforces this lane band and near-high/flow/score rules; outer runner/unknown-cap routing does not fabricate a cap or bypass final safety.

**Sizing to submission.** native base/behavior/expectancy/pattern/score/edge sizing -> unchanged blank-mint TraderSizingBridge resolve -> immutable receipt in MoonshotScore -> named MemeEdge/style/door transformations retaining original clock -> FDG applies each already-consumed common factor once, first mint factors still apply -> exact authorizer size -> executor.moonshotBuy.

**Evidence.** `actual_SSI_factor_once`, `actual_lab_and_inventory_deepest_factor_once`, `actual_paper_live_factor_once`, `blank_mint_resolution_keeps_first_mint_contributor_and_probe`, `same_proposal_repeated_does_not_erode`.

**Source.** `v3/scoring/MoonshotTraderAI.kt:74`; `v3/scoring/MoonshotTraderAI.kt:87`; `v3/scoring/MoonshotTraderAI.kt:983`; `engine/BotService.kt:30177`.

**Operational acceptance still required.** Exact proposal/receipt/FDG/fill amounts on real early eligible candidates; current wallet/depth/loss limits still bind. No measured phone increase or profit claim.

### PROJECT_SNIPER

Repaired future-only launch history masquerading as observed first-price basis. Kept earliest real sorted-by-source-time basis,0..180s launch window and existing native+final sizing. Exact native context/fill projection belongs to accounting follow-through.

**Eligibility and clocks.** Canonical birth or documented AdmissionBirth evidence; no watchlist-age birth substitute.0..180s, LaneHunter floor 2,000 USD, maximum 500,000 USD, observed liquidity500..250000USD, pre-ignition/proven-ignition route, actual early buying evidence (3 distinct buyers, rising acceleration, 60% buy share). Native price change stays -5..35%; future/synthetic/undated/nonpositive basis now UNKNOWN.

**Sizing to submission.** native assessment (base 0.08 SOL / max 0.25 SOL with existing native shaping) -> existing low-score shaper -> FDG first common shaping -> authorizer exact resolvedSize -> executor.shitCoinBuy(executionLane=PROJECT_SNIPER). Native registration now separately repaired from verified fill, not a mutable tick.

**Evidence.** `sniper_without_upstream_resolution_keeps_first_shaping`, `future_sniper_basis_unknown`, `future_sniper_change_unknown`, `the_sniper_price_basis_is_the_earliest_real_print_or_unknown_by_name`.

**Source.** `v3/scoring/ProjectSniperAI.kt:260`; `v3/scoring/SniperPriceBasis8535.kt:18`; `engine/BotService.kt:31676`.

**Operational acceptance still required.** Per-mint first feed/birth proof/native decision/intent/submission/fill before actual launch window expiry, with correct source basis; no early-entry/profit guarantee from local fixtures.

## Shared consumers

| Consumer | Disposition | Source-backed handling |
|---|---|---|
| QualityTraderAI -> BotService QUALITY FDG | REPAIRED | Blank-mint producer now carries common-factor receipt; original min(bridge,native request) preserved by explicit transform. Independent toolkit replacement drops receipt. |
| BlueChipTraderAI -> BotService BLUECHIP FDG | REPAIRED | Blank-mint producer now carries common-factor receipt; canonical BLUE_CHIP alias remains BLUECHIP. Independent toolkit replacement drops receipt. |
| ShitCoinTraderAI -> BotService SHITCOIN FDG | PRESERVED_WITH_SCOPED_RECEIPT | Existing mint-bearing resolver already applies common+mint factors; actual immutable receipt preserves once-only output without mint-global reuse. |
| SolanaArbAI.executeArb | NO_SECOND_RESOLVER_FOUND | Calls sizeForLane(TREASURY), min(bridged,actualSize), stores internal ArbPosition. Whole-source search found no executeArb caller; BotService init/mode/sync only and report_only=true. No unsupported receipt authority added. |
| PerpsExecutionEngine -> CanonicalAssetEntryAuthority6551 | ROOT_IMPLEMENTATION_STREAM | Actual trace found two resolves under different lane names and omitted LIVE wallet evidence. Root owns single canonical resolution preserving actual risk/quantity contract; no forged cross-lane receipt. |
| TokenizedStockTrader -> CanonicalAssetEntryAuthority6551 | ROOT_IMPLEMENTATION_STREAM | Actual trace found two resolves under same STOCK_SPOT/LEV lane. Root owns eliminating duplicate resolution while retaining pre-existing physical cap/floor and actual final output. |
| CanonicalAssetEntryContract6551 direct producers | ROOT_REVIEW_STREAM | Global mint cache was never read by this contract, so retirement does not change its existing behavior. Root retains single canonical entry authority. |

## Actual final quantity

The four named execution paths take authorizer.executionIntent.resolvedSize into their executor call. SealedExecutionSize7835requires exact mint,mode,canonical lane,BUY decision, positive finite size and requested/sealed equality within 1e-9. Changed affordability or current capacity can refuse the sealed order; the helper never silently substitutes a smaller quantity. Actual LIVE fill truth remains asynchronous and can differ from submission costs; accounting owns the separate exact-position native projection repair.

## Scope and remaining gates

- Sizing witness compiles complete OrderSizeResolver,CanonicalSizingBridge,TraderSizingBridge,ResolvedSizingProposal,RuntimeTune and SealedExecutionSize; exact whole FDG sizing method. Upstream factor/current capital/LiveRiskPolicy provider decisions are controlled ports, not a full device-risk acceptance.
- Clock witness compiles complete SniperPriceBasis,CyclicEntryPolicy,NativeOpportunityPolicy and actual Candle DTO; exact complete Cyclic native and price-resolution methods. External quote/occupancy/mark/policy inputs are declared ports.
- Whole Android compilation,required/fullJUnitXML,ART/device startup,runtime economics and phone performance remain final integrated release gates.
- RuntimeTune lane capacity factor is1.0;0.5/0.4/0.8 fixture outputs are controlled observations, not measurements of current phone amounts.
- Proposal generation is only matching evidence for repeated-factor handling; it is not final intent,promotion or Specialist capital authority. No provisional producer borrows active/latest intent for up-sizing.

The current complete runtime/discovery matrix and all 47 historical identities remain retained. This review supplements D01 / D07 / D09 / P02 and historical P0-09/P1-08 with actual four-lane trace and focused clock/sizing evidence. It does not close same-process GC,phone responsiveness,per-mint early discovery delivery or economic outcome requirements.

Detailed machine-readable source references,hashes,exact witness values and evidence paths: `four-lane-entry-audit9320.json`.
