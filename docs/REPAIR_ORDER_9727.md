# AATE repair order of 24 December 2026: one entry per item (5.0.9727)

Parent: 5.0.9726 at `bc0a0c3ad`. Compared against its compiled classes. Status words are the order's own.

**What VERIFIED REPAIRED means here.** The cause is fixed in source and controlled tests prove it. None of it has run on a phone yet.

**What this build does not show.** No after-cost profit is claimed. Both items marked BLOCKED need a phone running this build; that is the only place their acceptance can be measured, so this APK is a test release and the order is not complete.

| Item | Status |
|---|---|
| P0-01 Discovery and evaluation latency | BLOCKED — RELEASE INCOMPLETE |
| P0-02 CPU, heap and allocation | BLOCKED — RELEASE INCOMPLETE |
| P0-03 Independent held-position protection | VERIFIED REPAIRED |
| P0-04 Protective SELL execution | VERIFIED REPAIRED |
| P0-05 Dynamic stops and sliding profit locks | VERIFIED REPAIRED |
| P0-06 BUY receipt recovery | VERIFIED REPAIRED |
| P0-07 Position sizing authority | VERIFIED ALREADY CORRECT |
| P0-08 Data hydration and provider reliability | VERIFIED REPAIRED |
| P0-09 Entry-zone wake lifecycle | VERIFIED REPAIRED |
| P0-10 Lane-to-FDG handoff | VERIFIED REPAIRED |
| P1-01 Missed runners, one by one | VERIFIED REPAIRED |
| P1-02 Spent-move classification | VERIFIED REPAIRED |
| P1-03 Chart-state interpretation | VERIFIED REPAIRED |
| P1-04 Early opportunity and base recognition | VERIFIED REPAIRED |
| P1-05 Runner hunters | VERIFIED REPAIRED |
| P1-06 Learning-data integrity | VERIFIED REPAIRED |
| P1-07 Buyer-flow interpretation | VERIFIED REPAIRED |
| P1-08 Native lane qualification | VERIFIED REPAIRED |
| P1-09 Cortex authority | VERIFIED REPAIRED |
| P1-10 Cross-contamination | VERIFIED REPAIRED |
| P1-11 Missing cumulative repairs | VERIFIED ALREADY CORRECT |
| P1-12 Account growth and economic reconciliation | VERIFIED REPAIRED |

## P0-01 Discovery and evaluation latency

**BLOCKED — RELEASE INCOMPLETE**

- Root cause: Every pass held one app-wide token lock, waited for DexScreener even for a coin whose whole history the bot had watched, and asked the same coin the same questions hundreds of times.
- Before: One coin being written stopped every other coin. A decision asked 224,883 repeated questions in the counted sample.
- After: Each coin has its own lock. A coin watched from birth does not wait for an outside price site. The same sample repeats 62,569 questions, and 2,544 of 2,544 steady decisions give the same verdict.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/RowLock9727.kt`, `engine/OwnTape9727.kt`, `network/DexscreenerApi.kt`, `engine/DecisionAnswers9727.kt`, `engine/BotService.kt`, `engine/CycleClock9238.kt`
- Functions: `RowLock9727.of`, `OwnTape9727.fromBirth`, `DexscreenerApi.knownPairElseAsk9727`, `DecisionAnswers9727.of`
- Tests: `Aate9727LatencyRepairsTest`, `Aate9727OneAnswerTest`
- Left outside this build: The acceptance is a time on a phone: BUY decision to confirmed fill under 10 s with every late, failed and expired attempt counted. Only a phone run of this build can show it.

## P0-02 CPU, heap and allocation

**BLOCKED — RELEASE INCOMPLETE**

- Root cause: Tapes, candles, stage reads and holder owners were rebuilt on every ask; each stored candle carried a map entry that every collection had to walk; refused background work ran on the caller.
- Before: One decision pass on the test fixture allocated 1,180 KB and took 8.1 ms.
- After: The same pass allocates 460 KB and takes 4.1 ms on the test machine. An answer is rebuilt only when its input changed. Refused provider reads no longer run on the thread that is selling.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/TradeTape8100.kt`, `engine/truth/CandleCoverage8284.kt`, `data/Models.kt`, `engine/TokenMetricStageRouter.kt`, `engine/cortex/LanePlaybook7907.kt`, `engine/truth/HolderMemory9727.kt`, `network/SolanaWallet.kt`, `engine/sell/StopLatencyCore8153.kt`, `engine/market/BuyerFlow8666.kt`
- Functions: `TradeTape8100.state9727`, `HolderMemory9727.empty`, `BuyerFlow8666.freshPrint9727`, `DecisionAnswers9727.of`
- Tests: `Aate9727SharedReadTest`, `Aate9727HolderMemoryTest`, `Aate9727OneAnswerTest`
- Left outside this build: The soak has to run on Android: heap, blocked seconds and memory kills over hours. The kept-data floor in the last report was 317 MB and this build does not claim a new figure for it.

## P0-03 Independent held-position protection

**VERIFIED REPAIRED**

- Root cause: Reads of a held position waited on the lock that candidate evaluation holds, and a stop with no fresh read waited for the next sweep.
- Before: A busy scan could hold up the price read of an open position.
- After: Held reads take no shared lock. A stop waiting for its pool asks again by itself, a bounded number of times, for that lot only.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/HeldHotMarkAuthority7419.kt`, `engine/PositionProof8189.kt`, `engine/HeldPositionSupervisor7246.kt`, `engine/sell/HeldStopReask9727.kt`, `engine/RowLock9727.kt`
- Functions: `HeldStopReask9727`, `RowLock9727.of`
- Tests: `Aate9727LatencyRepairsTest`, `Aate9727HeldValueAndReceiptTest`
- Left outside this build: Android can still suspend the whole process.

## P0-04 Protective SELL execution

**VERIFIED REPAIRED**

- Root cause: Stops that carry no emergency slippage were treated as ordinary sales and waited for a balance proof; a sale that never landed was not sent again until the lease lapsed.
- Before: 5.0.9724: 3wKcXU took 122.5 s and 5mvYp9 82.7 s, most of it waiting between attempts; ESDSyW took 71.4 s.
- After: Every stop and profit lock sells on the recorded amount. The same signed transaction is re-sent until it lands or its blockhash dies, so it cannot sell twice.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/sell/SellProof9727.kt`, `engine/Executor.kt`, `engine/Exits8363.kt`, `engine/sell/SellRouteFinality8144.kt`, `network/UnlandedSend9727.kt`, `network/SolanaWallet.kt`, `engine/truth/ExecTrace9087.kt`
- Functions: `SellProof9727.sellsWithoutProofWait9727`, `SolanaWallet.awaitConfirmation`, `UnlandedSend9727`
- Tests: `Aate9727ProtectiveSellTest`, `Aate9727LatencyRepairsTest`
- Left outside this build: A venue with no route or a pulled pool still refuses. 3AT3rY, OSIRIS, QUOTA and moonkey were slow on 17–18 December builds; their paths are the same two faults, with the rest spent waiting for chain confirmation.

## P0-05 Dynamic stops and sliding profit locks

**VERIFIED REPAIRED**

- Root cause: With the listed price stale the exit read nothing; a restart set the high to the restart price; a falling coin widened its own stop.
- Before: A lot could forget its high and every floor but the sliding one after a restart, and could price from a pool read older than its live curve.
- After: The newest read of the coin's own venue prices the bag at once. The saved high and every floor survive a restart. A stop under entry never moves further away.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/CoinExit9452.kt`, `engine/LiveProfitLock9499.kt`, `engine/truth/HeldExitQuote8189.kt`, `engine/truth/HeldHotMarkAuthority7419.kt`
- Functions: `CoinExit9452.keepStop9727`, `CoinExit9452.savedPeak9727`
- Tests: `Aate9727HeldValueAndReceiptTest`
- Left outside this build: A price that gaps through a floor or an emptied pool is not something a lock can sell into.

## P0-06 BUY receipt recovery

**VERIFIED REPAIRED**

- Root cause: Only some routes that open a live lot wrote its buy event, and the wallet recovery could replace a receipt's exact cost or give a restored lot a new id.
- Before: 19 closed lots in the 5.0.9724 report carry two buy costs; 9 of them differ by exactly 0.00097235 SOL.
- After: Every route that opens a live lot owes a buy event, written at its own fill time. A receipt's cost is never overwritten and a restart keeps the lot id.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/AccountingIntegrity7948.kt`, `engine/truth/CanonicalPositionAuthority6441.kt`, `engine/LiveCanonicalRecovery6686.kt`, `engine/truth/EconomicEventSchema6464.kt`, `engine/truth/ProtectiveBasisProof8308.kt`
- Functions: `AccountingIntegrity7948.writeMissingReceipt9727`, `AccountingIntegrity7948.sweepMissingReceipts9727`, `LiveCanonicalRecovery6686.savedLotId9727`
- Tests: `Aate9727HeldValueAndReceiptTest`, `Aate7948AccountingTest`
- Left outside this build: A buy with no confirmed signature stays unresolved.

## P0-07 Position sizing authority

**VERIFIED ALREADY CORRECT**

- Root cause: The 17 % is the owner's own choice of 24 December. It is one function on the readable balance, less open reservations, capped by depth and by the 25 % limit. No loss-recovery sizing reaches it.
- Before: As described.
- After: No change.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/LiveRiskPolicy7807.kt`
- Functions: `LiveRiskPolicy7807.decide`
- Tests: `Aate9725BalanceStakeTest`
- Left outside this build: On 124 past lots replayed at 17 % the balance ends at 16 % of its start; at 5 % it ends at 59 %. The size is the owner's decision and he has been told.

## P0-08 Data hydration and provider reliability

**VERIFIED REPAIRED**

- Root cause: A page nobody answered was filed as "no trades"; a credit check passed what the wire then refused; the decision reserve was never spent (0 of 425k); a busy coin's launch block was read from its newest 80 trades; a coin's birth cost a walk through thousands of trades.
- Before: 211 of 7,082 chain chart asks were read and 344 of 1,565 birth walks resolved. An unanswered read locked a coin out for 15 to 30 minutes.
- After: An unanswered read is unknown and is asked again in 60 s. A waiting decision may use its reserve. A birth is one row. A launch block is read only from a page that reaches the launch.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/HeliusSwapCandles7819.kt`, `engine/truth/HeliusCreditEconomy7881.kt`, `engine/BundleDetector.kt`, `engine/truth/TokenBirthHydrator7441.kt`, `engine/truth/HolderMemory9727.kt`, `engine/truth/OnChainHolderConcentration7379.kt`, `engine/truth/PoolLock8895.kt`, `engine/truth/EvidenceWait8948.kt`
- Functions: `HeliusCreditEconomy7881.wireWouldRefuse9727`, `HeliusCreditEconomy7881.reserveStage9727`, `BundleDetector.reachesLaunch9727`, `TokenBirthHydrator7441.createOnlyBirth9727`
- Tests: `Aate9727UnansweredReadTest`, `Aate9727BirthInOneReadTest`, `Aate9727HolderMemoryTest`, `Aate8452HeliusBudgetTest`
- Left outside this build: Provider outages and the daily credit limit.

## P0-09 Entry-zone wake lifecycle

**VERIFIED REPAIRED**

- Root cause: A wake took the coin off the waiting list before its pass ran; a pass that was dropped or threw never put it back and nothing recorded the end.
- Before: 76 wakes started and none reported an end.
- After: Every wake ends once, under a name. An unfinished pass puts the coin back unless a newer refusal stands.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/EntryZone9627.kt`, `engine/BotService.kt`
- Functions: `EntryZone9627.begin`
- Tests: `Aate9727LatencyRepairsTest`
- Left outside this build: None.

## P0-10 Lane-to-FDG handoff

**VERIFIED REPAIRED**

- Root cause: A generic pre-check, a lane's losing streak or the receiving lane's past record could drop a coin its own lane had qualified, and an ended hand-off left no reason.
- Before: 339 hand-offs without a full pass and no reason kept.
- After: The coin's own admission is asked first, on the score its lane gave it. Safety and a measured present negative still refuse. Every hand-off ends under a reason.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/OwnAdmissionFirst9727.kt`, `engine/HandoffThroughput8190.kt`, `engine/SpecialistOwnership7951.kt`, `engine/truth/HeardClock9075.kt`, `engine/truth/CandidateAdmission8136.kt`, `engine/truth/StrategyElection8243.kt`, `engine/LaneExecutionCoordinator.kt`
- Functions: `CandidateAdmission8136.assessOnLaneScore9727`, `CandidateAdmission8136.ownScore9727`
- Tests: `Aate9727OwnAdmissionFirstTest`, `Aate9727LaneScoreTest`, `Aate9727LatencyRepairsTest`, `Aate8190HandoffThroughputTest`
- Left outside this build: None.

## P1-01 Missed runners, one by one

**VERIFIED REPAIRED**

- Root cause: 388 different missed runners across seven phone reports, each with its own gate, reads and trades.
- Before: 147 were Mayhem coins (banned), 92 ordinary; 42 of the ordinary ones were stopped by one fixed score of 50 and 28 by an unread age.
- After: The fixed 50 and the unread age are repaired. Checked and kept: 14 stopped by the empty-curve check had under half a SOL in the curve when they were read, and the trade count beside it covers every stream; 8 stopped on holders had one wallet at 10.3–25.7 % on a curve or 5.9 % on a pool; the low-liquidity and low-cap rows were pools of a few dollars.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/CandidateAdmission8136.kt`, `engine/truth/CanonicalEntryFloor7266.kt`, `engine/truth/TokenBirthHydrator7441.kt`
- Functions: `CanonicalEntryFloor7266`
- Tests: `Aate9727LaneScoreTest`, `Aate9727BirthInOneReadTest`
- Left outside this build: A coin no source priced cannot be replayed. Being let through a gate does not prove the trade would have paid.

## P1-02 Spent-move classification

**VERIFIED REPAIRED**

- Root cause: The run into a base was taken off the base's own move for ever.
- Before: A coin that had run and then based for a quarter of an hour still read as spent.
- After: Fifteen minutes traded inside its own range starts a new move. A coin still at its high is spent as before.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/TokenBase9727.kt`, `engine/truth/NetEdge8030.kt`, `engine/truth/ChartTurn9727.kt`
- Functions: `TokenBase9727.basedOnBars9727`, `ChartTurn9727.onTrade`
- Tests: `Aate9727BaseAndPickTest`, `Aate9526SpentMoveWiringTest`
- Left outside this build: None.

## P1-03 Chart-state interpretation

**VERIFIED REPAIRED**

- Root cause: A refusal for a red chart was not asked again when the coin turned, and a tape kept out of order was re-sorted by every reader.
- Before: The coin waited for its next turn in the queue.
- After: The trade that turns a refused coin green runs its full pipeline again, capped per coin. The gate stands, and a falling chart now also binds on launch fires.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/ChartTurn9727.kt`, `engine/truth/ChartDirection9607.kt`, `engine/truth/TradePlan7739.kt`
- Functions: `ChartTurn9727.onTrade`
- Tests: `Aate9727ChartTurnTest`, `Aate9607GreenChartAndSavedRowsTest`
- Left outside this build: None.

## P1-04 Early opportunity and base recognition

**VERIFIED REPAIRED**

- Root cause: A coin once 20 % under its high was called faded for good, and a coin with fewer than five stored price rows had no stage at all.
- Before: 92,732 stage reads ended unknown in the 5.0.9724 report.
- After: A base ends the faded state. A base or an early breakout is named from the coin's own trades. A shape that is neither stays unknown.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/LaunchPhaseAuthority7401.kt`, `engine/truth/LaunchLifecycle8136.kt`, `engine/truth/TapeStage8316.kt`, `engine/TokenMetricStageRouter.kt`
- Functions: `TapeStage8316.shape9727`
- Tests: `Aate9727NewLifeTest`, `Aate9727TapeShapeTest`
- Left outside this build: None.

## P1-05 Runner hunters

**VERIFIED REPAIRED**

- Root cause: Every pick was treated as a proven launch fire on the strength of a replay table.
- Before: Unproven picks skipped the chart and holder reads other coins face.
- After: A pick earns those waivers only from its own forward record. It still puts the coin in front of the lanes.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/RunnerHunter9230.kt`, `engine/PreTradeHardGate.kt`, `engine/truth/FreshLaunchSelector7737.kt`
- Functions: `RunnerHunter9230.earnedFire9727`
- Tests: `Aate9727BaseAndPickTest`, `Aate9236RunnerPickHolderReadTest`
- Left outside this build: The models have not been retrained. No earning edge is claimed for them.

## P1-06 Learning-data integrity

**VERIFIED REPAIRED**

- Root cause: The owner's own trades were taught to the bot as its own.
- Before: A manual win or loss moved lane records.
- After: Manual trades are settled and counted and never teach. Identity, paper/live separation, timestamps and costs were checked and were already right.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/ManualTrade9727.kt`, `engine/truth/CanonicalFinalizedTradeBus6464.kt`, `engine/truth/EntryStrategySnapshot6450.kt`
- Functions: `ManualTrade9727.sourceFor9727`
- Tests: `Aate9727ManualTradeTest`
- Left outside this build: Records written before this build keep the label they were given.

## P1-07 Buyer-flow interpretation

**VERIFIED REPAIRED**

- Root cause: EXPRESS scored the buy share twice and refused on it.
- Before: One statistic could overrule everything else about a coin.
- After: It is scored once and never vetoes. Signed direction, wallets and duplicate trades were already right.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `v3/scoring/ShitCoinExpress.kt`, `engine/market/BuyerFlow8666.kt`
- Functions: `BuyerFlow8666.freshPrint9727`
- Tests: `Aate9727ExpressFlowTest`
- Left outside this build: None.

## P1-08 Native lane qualification

**VERIFIED REPAIRED**

- Root cause: Past results of a lane or a name group raised a new coin's bar, and a fixed 50 overrode each lane's own score.
- Before: A coin could be refused for what other coins did.
- After: Each lane judges on its own score and its own bar. A record may lower a bar and never raise it. The roles, zones and floors of the lanes are unchanged.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/CanonicalEntryFloor7266.kt`, `engine/truth/NativeScoreFloor8528.kt`, `engine/truth/LearntBars9515.kt`, `v3/scoring/ShitCoinTraderAI.kt`, `v3/scoring/MoonshotTraderAI.kt`, `engine/FinalDecisionGate.kt`, `engine/LaneAutoPauseGuard.kt`
- Functions: `LearntBars9515.groupNudge9727`
- Tests: `Aate9727OwnBarTest`, `Aate9727LaneScoreTest`, `Aate7936EntryBarsTest`
- Left outside this build: After-cost profit by lane needs live lots on this build.

## P1-09 Cortex authority

**VERIFIED REPAIRED**

- Root cause: Learned doors could bind again on the average of a group.
- Before: A group mean could veto a coin.
- After: Group records advise and are counted; they do not refuse. A fact about the coin itself can still earn authority.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/PerCoinTruth9256.kt`, `engine/truth/LiveEdgeGate7877.kt`, `engine/truth/LaneAuthority8577.kt`, `engine/truth/LaunchEdge9275.kt`
- Functions: `PerCoinTruth9256.groupVerdict9727`
- Tests: `Aate9727GroupVerdictTest`
- Left outside this build: Cortex has not shown an after-cost gain, so its authority is not widened.

## P1-10 Cross-contamination

**VERIFIED REPAIRED**

- Root cause: Manual trades, a lane's closes, the bot's own losing spell and an old life stage all reached coins they did not belong to.
- Before: The regime tightened on the bot's own closes and read as the market.
- After: None of the four reaches another coin's decision.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/ManualTrade9727.kt`, `engine/RegimeDetector.kt`, `engine/LaneExpectancyDamper.kt`, `engine/truth/LaunchLifecycle8136.kt`
- Functions: `ManualTrade9727.sourceFor9727`
- Tests: `Aate9727ManualTradeTest`, `Aate9727OwnBarTest`, `Aate9727NewLifeTest`
- Left outside this build: None.

## P1-11 Missing cumulative repairs

**VERIFIED ALREADY CORRECT**

- Root cause: Every repair in docs/RECOVERY_LEDGER.md was traced to compiled source on main at 5.0.9726.
- Before: As described.
- After: No change needed.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/PipelineHealthCollector.kt`
- Functions: `PipelineHealthCollector`
- Tests: `Aate9727ProtectiveSellTest`
- Left outside this build: None.

## P1-12 Account growth and economic reconciliation

**VERIFIED REPAIRED**

- Root cause: The same two causes as P0-06 left closed lots with two costs or no buy.
- Before: 67 of 454 lots of the last seven days unresolved.
- After: New lots keep one cost. The arithmetic of the growth book was checked and is right.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/AccountingIntegrity7948.kt`, `engine/truth/CanonicalPositionAuthority6441.kt`
- Functions: `AccountingIntegrity7948.sweepMissingReceipts9727`
- Tests: `Aate9727HeldValueAndReceiptTest`, `Aate7948AccountingTest`
- Left outside this build: Old lots whose receipts disagree stay marked unresolved, as the order asks. How many the sweep closes shows in the first phone report.

## Regression result and proof of inclusion

Full compile; 14,172 unit and integration tests, 0 failures; the 424-test release gate and every static check of the build workflow pass. 2,544 of 2,544 steady decisions keep their verdict when each answer is read once. Not run here: the Android build, install and startup (GitHub does these), the memory soak and live fills (a phone does these).

