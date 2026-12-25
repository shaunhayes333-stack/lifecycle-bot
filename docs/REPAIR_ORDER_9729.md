# The 18 release-blocking repairs: one entry per item (5.0.9729)

Parent: 5.0.9728 at `98deb63a4`, whose phone report of 25 December showed the failures listed here.

**What VERIFIED REPAIRED means here.** The cause is fixed in source and a controlled test proves it. It does not mean a phone has shown it: 5.0.9729 has not run on one.

**What this build does not show.** No after-cost profit is claimed. An item marked BLOCKED can only be accepted on a phone running this build, or needs evidence that does not exist. The list is therefore not complete.

| Item | Status |
|---|---|
| P0-01 Excessive hot-path allocations | BLOCKED — RELEASE INCOMPLETE |
| P0-02 Garbage-collection starvation and out-of-memory crashes | BLOCKED — RELEASE INCOMPLETE |
| P0-03 Close-lease ownership and retry lifecycle | VERIFIED REPAIRED |
| P0-04 15 % hard stop | VERIFIED REPAIRED |
| P0-05 Sliding profit floor | VERIFIED REPAIRED |
| P0-06 Held-token price freshness and venue | VERIFIED REPAIRED |
| P0-07 Discovery and assessment under 10 s | BLOCKED — RELEASE INCOMPLETE |
| P0-08 Transaction build delay | VERIFIED REPAIRED |
| P0-09 Stale admission and hand-off | VERIFIED REPAIRED |
| P0-10 Spent-move contradictions | VERIFIED ALREADY CORRECT |
| P0-11 Lane-specific selection | VERIFIED REPAIRED |
| P0-12 Authority overrides | VERIFIED REPAIRED |
| P0-13 Proven opportunities that never became orders | VERIFIED REPAIRED |
| P0-14 Missing cash flows and receipts | VERIFIED REPAIRED |
| P0-15 Learning paths and missing observations | VERIFIED REPAIRED |
| P0-16 Position size against executable costs | VERIFIED REPAIRED |
| P0-17 Replay of past winners and losers | BLOCKED — RELEASE INCOMPLETE |
| P0-18 Release gates | VERIFIED REPAIRED |

## P0-01 Excessive hot-path allocations

**BLOCKED — RELEASE INCOMPLETE**

- Root cause: One coin check rebuilt the same refusal, number strings, bars and price records for the election, the final gate and the plan.
- Before: One full lane admission: 601 KB on the fixture. The live block: 249 KB.
- After: 407 KB and 129 KB. 2,545 of 2,545 steady decisions read the same as 5.0.9728.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/CandidateAdmission8136.kt`, `engine/truth/NetEdge8030.kt`, `engine/truth/TradePlan7739.kt`, `engine/truth/ConcentratedPrice8418.kt`, `engine/truth/CanonicalFinalizedTradeBus6464.kt`
- Functions: `writesVerdict9729`, `fixedSigned9729`
- Tests: `Aate9729KeptExactTest`, `Aate9729NativeMemoryTest`
- Limits: About a third less per check, not a tenth. Needs a phone report of this build.

## P0-02 Garbage-collection starvation and out-of-memory crashes

**BLOCKED — RELEASE INCOMPLETE**

- Root cause: Large long-lived tables of small objects sat in the managed heap, so every collection walked them.
- Before: Heap 480 of 512 MB, threads blocked on collection 70 % of the run, two out-of-memory exits.
- After: About 96 MB of that data is held in packed blocks outside the heap, where the collector does not go. Every store gives back exactly what it was given.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/NativeMemory9729.kt`, `engine/truth/AddressMap9729.kt`, `engine/truth/CompactIdMap9729.kt`, `engine/truth/ResearchRow9729.kt`, `engine/truth/LaunchFacts8840.kt`, `engine/truth/LaunchReplay8744.kt`, `network/PumpMints9105.kt`, `network/QuoteTruth8952.kt`, `engine/LearningPersistence.kt`
- Functions: `NativeMemory9729.holder`, `pack9729`
- Tests: `Aate9729NativeMemoryTest`, `Aate9729RowAndAddressTest`, `Aate9729KeptExactTest`
- Limits: An Android app cannot replace the system's collector; it can only give it less to do. Needs a phone report of this build.

## P0-03 Close-lease ownership and retry lifecycle

**VERIFIED REPAIRED**

- Root cause: A sale whose transaction had expired still counted as landing, and a lot whose wallet row was closed was treated as sold.
- Before: A stop waited on a dead transaction, or was dropped for a coin still held.
- After: A sale proven expired frees the lease at once; a lot the position book still holds stays sellable.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `network/SignedTxLedger8085.kt`, `engine/sell/ExitLotProof9645.kt`, `engine/HostWalletTokenTracker.kt`, `engine/truth/PositionStateLedger6454.kt`, `engine/Executor.kt`
- Functions: `SignedTxLedger8085.sellDead9729`, `ExitLotProof9645.lotHeld9729`, `HostWalletTokenTracker.signatureOnlyClose9729`
- Tests: `Aate9729ExitTruthTest`
- Limits: Needs a phone report of this build.

## P0-04 15 % hard stop

**VERIFIED REPAIRED**

- Root cause: The stop's price check waited on a pool read, or read silence on a quiet coin as a missing price.
- Before: Stops asked for a new price for a coin whose account had not changed, and an unanswered direct build held that route for a minute.
- After: An account the chain reports as unchanged keeps its price; an unanswered build is asked again after 2 s. The 15 % rule itself is unchanged.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `network/AccountQuiet9729.kt`, `network/CurveTicks7968.kt`, `network/GradTicks8018.kt`, `engine/truth/CurveReserves7951.kt`, `engine/truth/OnChainDepth8038.kt`, `network/PumpLocalTx9117.kt`, `engine/Executor.kt`
- Functions: `CurveTicks7968.unchangedSince9729`, `GradTicks8018.unchangedSince9729`, `PumpLocalProof9117.noteSellUnanswered9729`
- Tests: `Aate9729PriceClockTest`, `Aate9729ExitTruthTest`, `Aate9729KeptExactTest`
- Limits: A pool emptied in one transaction cannot be sold at -15 %: 98 % of one coin went inside a minute. Needs a phone report of this build.

## P0-05 Sliding profit floor

**VERIFIED REPAIRED**

- Root cause: A new high that more than doubled between two reads was believed only when two outside feeds agreed. No such feed prices a coin that is minutes old, so its lock did not arm.
- Before: A fast coin could keep an old peak, and its floor stayed at the old level.
- After: Two of the coin's own executed trades, one of them decoded from the chain, prove the high. One tick, one feed alone or a unit error still proves nothing.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/PositionDisplayTruth8078.kt`
- Functions: `PositionDisplayTruth8078.tapeAgrees9729`
- Tests: `Aate9729PriceClockTest`, `Aate8094ClosedPositionAndPretradeTest`
- Limits: Needs a phone report of this build.

## P0-06 Held-token price freshness and venue

**VERIFIED REPAIRED**

- Root cause: A trade's price was stamped with the time it was handled, and a held coin's pool was looked up on the wrong side of its graduation.
- Before: Late trades looked fresh; a graduated coin could be read from its finished curve.
- After: Prices carry the trade's own time, and a held coin is read from its own pool.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `network/PumpFunWS.kt`, `network/GradTicks8018.kt`, `engine/truth/OnChainDepth8038.kt`, `engine/truth/CurveReserves7951.kt`, `network/HeldTape9726.kt`, `network/PumpSwapTape8307.kt`, `engine/BotService.kt`
- Functions: `CurveReserves7951.tradeTime9729`, `GradTicks8018.lookup9729`, `GradTicks8018.ownPool9729`, `HeldTape9726.poolProven9729`
- Tests: `Aate9729PriceClockTest`
- Limits: Needs a phone report of this build.

## P0-07 Discovery and assessment under 10 s

**BLOCKED — RELEASE INCOMPLETE**

- Root cause: New pump coins with no depth figure yet were parked until a second source named them, and the queue put new launches last because of what other launches had done.
- Before: 2,424 of 3,228 coins missed 10 s; 1,776 never had a lane decision.
- After: A pump launch heard from its own feed goes to a decision at once, and a coin's place in the queue comes from its own age and facts.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/FreshLaunchIntake8303.kt`, `engine/BotService.kt`
- Functions: `FreshLaunchIntake8303.calledForDecision9729`
- Tests: `Aate9729HedgedAskTest`, `Aate8855TrajectoryVerdictTest`
- Limits: The 10 s target can only be measured on the phone and is not claimed. Needs a phone report of this build.

## P0-08 Transaction build delay

**VERIFIED REPAIRED**

- Root cause: The safety read before a buy asked its sources one after another, each waiting out the last one's time limit.
- Before: One slow source delayed the whole buy.
- After: The next source starts while a slow one is still working and the first proven answer is used. The same facts are required.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/HedgedAsk9729.kt`, `engine/TokenSafetyChecker.kt`, `engine/truth/OnChainMintAuthorityProof7248.kt`
- Functions: `HedgedAsk9729.first`
- Tests: `Aate9729HedgedAskTest`
- Limits: Needs a phone report of this build.

## P0-09 Stale admission and hand-off

**VERIFIED REPAIRED**

- Root cause: The same refusal was rebuilt at three steps of one pass, and a buy approved on one read waited for another.
- Before: One pass asked the same admission up to three times.
- After: A refusal on the same facts stands for one second; an approval or a wait is always read again.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/CandidateAdmission8136.kt`, `engine/truth/LiveRiskPolicy7807.kt`
- Functions: `writesVerdict9729`
- Tests: `Aate9729KeptExactTest`, `Aate9628OneCheckPerCoinTest`
- Limits: Needs a phone report of this build.

## P0-10 Spent-move contradictions

**VERIFIED ALREADY CORRECT**

- Root cause: The approval and the refusals were hours apart. The coin was 33 minutes old at a $27,000 cap when approved, and at $199,000 when refused.
- Before: Two verdicts for one coin in one report.
- After: No change. The approved ticket was stopped by its own liquidity-lock check.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/CandidateAdmission8136.kt`
- Functions: `writesVerdict9729`
- Tests: `Aate9628OneCheckPerCoinTest`
- Limits: None.

## P0-11 Lane-specific selection

**VERIFIED REPAIRED**

- Root cause: The election already chose by the coin's own result. One group record still steered it: the order in which coins were looked at.
- Before: A launch could lose 1,020 places for what other launches had done.
- After: The coin's own age and facts order it.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/BotService.kt`, `engine/cortex/LanePlaybook7907.kt`
- Functions: `inputStamp9729`
- Tests: `Aate8855TrajectoryVerdictTest`
- Limits: No live result yet.

## P0-12 Authority overrides

**VERIFIED REPAIRED**

- Root cause: One override judged a coin by its door's losses on other coins.
- Before: 388 overrides in the report.
- After: That one is gone (P0-13). CURVE_NOBODY_BOUGHT stays: 17 of its 19 coins lost. COIN_TOO_SLOW stays advisory: 5 of 13 won. LIVE_UNPROVEN_EDGE has no authority.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/LiveDiscipline8985.kt`
- Functions: `stoodAside9729`
- Tests: `Aate8985LiveDisciplineTest`
- Limits: STAGE_LANE_MISFIT and SWING_LANE_ALREADY_RAN have no graded coin in the exports, so they are not changed.

## P0-13 Proven opportunities that never became orders

**VERIFIED REPAIRED**

- Root cause: A coin that had passed was refused because its door had lost on other coins, and a buy was refused when costs exceeded its target.
- Before: 2,503 refusals by the door record; cost refusals at the ticket.
- After: No door's record on other coins refuses a coin. A costly quote halves the size and is asked again; it no longer ends the trade.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/LiveDiscipline8985.kt`, `engine/truth/LiveRiskPolicy7807.kt`, `engine/SizingQuoteRecheck8153.kt`
- Functions: `LiveRiskPolicy7807.costVetoes9729`
- Tests: `Aate8985LiveDisciplineTest`, `Aate9729CostIsNotAVetoTest`
- Limits: Downside: more coins from doors that have lost will be bought, and some will lose. The coins refused on cost cannot be replayed. Three reservation refusals are double-buy protection and stand.

## P0-14 Missing cash flows and receipts

**VERIFIED REPAIRED**

- Root cause: A rug whose fees took it a little past -100 % was filed as corrupt, so it was neither settled nor learned from.
- Before: One of the latest lots stayed unresolved at -100.043 %.
- After: A confirmed sale whose loss is explained by its fees is settled and learned. One that is not explained is still refused.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/CanonicalTradeFinalizedBus6450.kt`, `engine/truth/ReturnMagnitude8419.kt`, `engine/truth/FinalizedBusConsumerBridge6465.kt`, `engine/truth/NativeScoreFloor8528.kt`
- Functions: `ReturnMagnitude8419.provenCloseForPctBook9729`
- Tests: `Aate8419ReturnMagnitudeTest`
- Limits: Older lots with no buy on file stay unresolved. They are not guessed.

## P0-15 Learning paths and missing observations

**VERIFIED REPAIRED**

- Root cause: Open picks were re-priced only every five minutes when memory was short (49 runs, 1,161 held), then written off as having no price. Live buys were bound to an opinion that finished after the fill.
- Before: 2,310 picks lost their price, so every lane read too thin to judge. 9 of 14 closed trades taught no voter.
- After: An open pick is priced at least every 30 s, and time in which nobody looked is not a lost price. A buy is bound to the opinion its lane was acting on. An opinion from after the fill still teaches nothing.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/BotService.kt`, `engine/truth/ExploreShadow8347.kt`, `engine/truth/ShadowPersist8355.kt`, `engine/cortex/Cortex7885.kt`
- Functions: `ShadowPersist8355.unwatched9729`, `Cortex7885.hotRead9729`
- Tests: `Aate9729KeptExactTest`, `Aate8418StateFreshnessTest`
- Limits: The lanes stay thin until new results arrive. Needs a phone report of this build.

## P0-16 Position size against executable costs

**VERIFIED REPAIRED**

- Root cause: The size step treated a high cost as a reason to stop.
- Before: A costly quote ended the trade.
- After: The size is halved once and quoted again. The owner's 17 % share and every exposure limit are unchanged.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/LiveRiskPolicy7807.kt`, `engine/SizingQuoteRecheck8153.kt`
- Functions: `LiveRiskPolicy7807.costVetoes9729`
- Tests: `Aate9729CostIsNotAVetoTest`
- Limits: A small balance pays a larger share in fixed fees. No size rule changes that.

## P0-17 Replay of past winners and losers

**BLOCKED — RELEASE INCOMPLETE**

- Root cause: Past trades have no stored tick-by-tick account state, so a full replay of a live trade is not possible.
- Before: No replay existed for the changed rules.
- After: Three things that can be replayed were. The comparison coins went through both builds: 2,545 of 2,545 steady decisions are the same (95 vary from run to run in 5.0.9728 itself). The coins each kept door refused were graded one by one over hours, winners and losers both shown: chart not green, 67 of 75 ended below cost and 3 peaked at +100 % or more; repeat creators, 19 of 22 lost and 3 peaked at +100 % or more; snipers, 13 of 13 lost; dumping and unproven, 11 of 12 lost; nobody bought, 17 of 19 lost. Each changed rule has a test with the case it must now pass and the cases it must still refuse.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): none
- Functions: none
- Tests: none
- Limits: A replay cannot prove a fill, a price or a profit.

## P0-18 Release gates

**VERIFIED REPAIRED**

- Root cause: A release could be accepted on a green build alone.
- Before: The 5.0.9728 checks did not cover what its phone run then showed.
- After: The release checks compile, all unit tests, the learning-core suite, the mandatory-repair, locked-rule and evidence checks on the exact commit, and the phone acceptance is listed as open.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): none
- Functions: none
- Tests: none
- Limits: The financial gate stays open: no profit is claimed.

## Regression result

Full compile; 14,247 unit and integration tests, 0 failures. The Android build, install, start-up and upgrade run in the GitHub workflow for this commit; its result is on the run, not here.
