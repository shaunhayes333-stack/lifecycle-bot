# AATE repair order and nine additions: one entry per item (5.0.9728)

Parent: 5.0.9727 at `d5ce70edf`, which ran on the owner's phone on 24 and 25 December. This release keeps its repairs and adds to them.

**What VERIFIED REPAIRED means here.** The cause is fixed in source and controlled tests prove it. Where 5.0.9727 already showed a result on the phone, the entry says so. 5.0.9728 itself has not run on a phone.

**What this build does not show.** No after-cost profit is claimed. An item marked BLOCKED either needs a phone running this build, the only place its acceptance can be measured, or holds past records nothing on file can prove. The order is therefore not complete.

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
| A-1 Tape processing | VERIFIED REPAIRED |
| A-2 Allocation hotspots | BLOCKED — RELEASE INCOMPLETE |
| A-3 Labeler | VERIFIED REPAIRED |
| A-4 Thread ownership | VERIFIED REPAIRED |
| A-5 Network amplification | VERIFIED REPAIRED |
| A-6 Retry amplification | VERIFIED REPAIRED |
| A-7 Decision freshness | BLOCKED — RELEASE INCOMPLETE |
| A-8 Accounting | BLOCKED — RELEASE INCOMPLETE |
| A-9 Preservation | VERIFIED REPAIRED |

## P0-01 Discovery and evaluation latency

**BLOCKED — RELEASE INCOMPLETE**

- Root cause: Every pass held one app-wide token lock, waited for DexScreener even for a coin whose whole history the bot had watched, and asked the same coin the same questions hundreds of times.
- Before: One coin being written stopped every other coin. A decision asked 224,883 repeated questions in the counted sample.
- After: Each coin has its own lock. A coin watched from birth does not wait for an outside price site. The same sample repeats 62,569 questions, and 2,544 of 2,544 steady decisions give the same verdict.
- Since then: Phone, 5.0.9727: the session's live buys filled 2.7 to 7.0 s after the ticket, but first hearing to first decision had a median of 128.1 s and 22 % were under 10 s. 5.0.9728: tape work leaves the socket thread; six reads that were refused for version 1 transactions are answered; a launch's opening is read in one page; a second look with nothing new is skipped.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/RowLock9727.kt`, `engine/OwnTape9727.kt`, `network/DexscreenerApi.kt`, `engine/DecisionAnswers9727.kt`, `engine/BotService.kt`, `engine/CycleClock9238.kt`
- Functions: `RowLock9727.of`, `OwnTape9727.fromBirth`, `DexscreenerApi.knownPairElseAsk9727`, `DecisionAnswers9727.of`
- Tests: `Aate9727LatencyRepairsTest`, `Aate9727OneAnswerTest`
- Remaining: The acceptance is a time on a phone: BUY decision to confirmed fill under 10 s with every late, failed and expired attempt counted. Only a phone run of this build can show it.

## P0-02 CPU, heap and allocation

**BLOCKED — RELEASE INCOMPLETE**

- Root cause: Tapes, candles, stage reads and holder owners were rebuilt on every ask; each stored candle carried a map entry that every collection had to walk; refused background work ran on the caller.
- Before: One decision pass on the test fixture allocated 1,180 KB and took 8.1 ms.
- After: The same pass allocates 460 KB and takes 4.1 ms on the test machine. An answer is rebuilt only when its input changed. Refused provider reads no longer run on the thread that is selling.
- Since then: Phone, 5.0.9727: worse. Blocking collection 67 % of the time, 437 threads. 5.0.9728: a coin check 463 KB to 365 KB, a label save 275 MB to 87 MB, idle pools end their threads.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/TradeTape8100.kt`, `engine/truth/CandleCoverage8284.kt`, `data/Models.kt`, `engine/TokenMetricStageRouter.kt`, `engine/cortex/LanePlaybook7907.kt`, `engine/truth/HolderMemory9727.kt`, `network/SolanaWallet.kt`, `engine/sell/StopLatencyCore8153.kt`, `engine/market/BuyerFlow8666.kt`
- Functions: `TradeTape8100.state9727`, `HolderMemory9727.empty`, `BuyerFlow8666.freshPrint9727`, `DecisionAnswers9727.of`
- Tests: `Aate9727SharedReadTest`, `Aate9727HolderMemoryTest`, `Aate9727OneAnswerTest`
- Remaining: The soak has to run on Android: heap, blocked seconds and memory kills over hours. The kept-data floor in the last report was 317 MB and this build does not claim a new figure for it.

## P0-03 Independent held-position protection

**VERIFIED REPAIRED**

- Root cause: Reads of a held position waited on the lock that candidate evaluation holds, and a stop with no fresh read waited for the next sweep.
- Before: A busy scan could hold up the price read of an open position.
- After: Held reads take no shared lock. A stop waiting for its pool asks again by itself, a bounded number of times, for that lot only.
- Since then: Phone, 5.0.9727: four stops held for a pool read, four asked again and answered. 5.0.9728: no change; held reads keep their own pools and threads.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/HeldHotMarkAuthority7419.kt`, `engine/PositionProof8189.kt`, `engine/HeldPositionSupervisor7246.kt`, `engine/sell/HeldStopReask9727.kt`, `engine/RowLock9727.kt`
- Functions: `HeldStopReask9727`, `RowLock9727.of`
- Tests: `Aate9727LatencyRepairsTest`, `Aate9727HeldValueAndReceiptTest`
- Remaining: Android can still suspend the whole process.

## P0-04 Protective SELL execution

**VERIFIED REPAIRED**

- Root cause: Stops that carry no emergency slippage were treated as ordinary sales and waited for a balance proof; a sale that never landed was not sent again until the lease lapsed.
- Before: 5.0.9724: 3wKcXU took 122.5 s and 5mvYp9 82.7 s, most of it waiting between attempts; ESDSyW took 71.4 s.
- After: Every stop and profit lock sells on the recorded amount. The same signed transaction is re-sent until it lands or its blockhash dies, so it cannot sell twice.
- Since then: Phone, 5.0.9727: every sale it made landed in 2.0 to 5.8 s with one send. The 71.4 s p90 comes from sales of earlier builds still in the record. 5.0.9728: no change to the sale.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/sell/SellProof9727.kt`, `engine/Executor.kt`, `engine/Exits8363.kt`, `engine/sell/SellRouteFinality8144.kt`, `network/UnlandedSend9727.kt`, `network/SolanaWallet.kt`, `engine/truth/ExecTrace9087.kt`
- Functions: `SellProof9727.sellsWithoutProofWait9727`, `SolanaWallet.awaitConfirmation`, `UnlandedSend9727`
- Tests: `Aate9727ProtectiveSellTest`, `Aate9727LatencyRepairsTest`
- Remaining: A venue with no route or a pulled pool still refuses. 3AT3rY, OSIRIS, QUOTA and moonkey were slow on 17–18 December builds; their paths are the same two faults, with the rest spent waiting for chain confirmation.

## P0-05 Dynamic stops and sliding profit locks

**VERIFIED REPAIRED**

- Root cause: With the listed price stale the exit read nothing; a restart set the high to the restart price; a falling coin widened its own stop.
- Before: A lot could forget its high and every floor but the sliding one after a restart, and could price from a pool read older than its live curve.
- After: The newest read of the coin's own venue prices the bag at once. The saved high and every floor survive a restart. A stop under entry never moves further away.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/CoinExit9452.kt`, `engine/LiveProfitLock9499.kt`, `engine/truth/HeldExitQuote8189.kt`, `engine/truth/HeldHotMarkAuthority7419.kt`
- Functions: `CoinExit9452.keepStop9727`, `CoinExit9452.savedPeak9727`
- Tests: `Aate9727HeldValueAndReceiptTest`
- Remaining: A price that gaps through a floor or an emptied pool is not something a lock can sell into.

## P0-06 BUY receipt recovery

**VERIFIED REPAIRED**

- Root cause: Only some routes that open a live lot wrote its buy event, and the wallet recovery could replace a receipt's exact cost or give a restored lot a new id.
- Before: 19 closed lots in the 5.0.9724 report carry two buy costs; 9 of them differ by exactly 0.00097235 SOL.
- After: Every route that opens a live lot owes a buy event, written at its own fill time. A receipt's cost is never overwritten and a restart keeps the lot id.
- Since then: 5.0.9728: a buy still owed when the process dies is asked again after the restart; a lot takes its one signed buy's cost before its first sale.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/AccountingIntegrity7948.kt`, `engine/truth/CanonicalPositionAuthority6441.kt`, `engine/LiveCanonicalRecovery6686.kt`, `engine/truth/EconomicEventSchema6464.kt`, `engine/truth/ProtectiveBasisProof8308.kt`
- Functions: `AccountingIntegrity7948.writeMissingReceipt9727`, `AccountingIntegrity7948.sweepMissingReceipts9727`, `LiveCanonicalRecovery6686.savedLotId9727`
- Tests: `Aate9727HeldValueAndReceiptTest`, `Aate7948AccountingTest`
- Remaining: A buy with no confirmed signature stays unresolved.

## P0-07 Position sizing authority

**VERIFIED ALREADY CORRECT**

- Root cause: The 17 % is the owner's own choice of 24 December. It is one function on the readable balance, less open reservations, capped by depth and by the 25 % limit. No loss-recovery sizing reaches it.
- Before: As described.
- After: No change.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/LiveRiskPolicy7807.kt`
- Functions: `LiveRiskPolicy7807.decide`
- Tests: `Aate9725BalanceStakeTest`
- Remaining: On 124 past lots replayed at 17 % the balance ends at 16 % of its start; at 5 % it ends at 59 %. The size is the owner's decision and he has been told.

## P0-08 Data hydration and provider reliability

**VERIFIED REPAIRED**

- Root cause: A page nobody answered was filed as "no trades"; a credit check passed what the wire then refused; the decision reserve was never spent (0 of 425k); a busy coin's launch block was read from its newest 80 trades; a coin's birth cost a walk through thousands of trades.
- Before: 211 of 7,082 chain chart asks were read and 344 of 1,565 birth walks resolved. An unanswered read locked a coin out for 15 to 30 minutes.
- After: An unanswered read is unknown and is asked again in 60 s. A waiting decision may use its reserve. A birth is one row. A launch block is read only from a page that reaches the launch.
- Since then: 5.0.9728: every transaction read asks with version 1; a safety report asks for its three deepest pools, not all of them.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/HeliusSwapCandles7819.kt`, `engine/truth/HeliusCreditEconomy7881.kt`, `engine/BundleDetector.kt`, `engine/truth/TokenBirthHydrator7441.kt`, `engine/truth/HolderMemory9727.kt`, `engine/truth/OnChainHolderConcentration7379.kt`, `engine/truth/PoolLock8895.kt`, `engine/truth/EvidenceWait8948.kt`
- Functions: `HeliusCreditEconomy7881.wireWouldRefuse9727`, `HeliusCreditEconomy7881.reserveStage9727`, `BundleDetector.reachesLaunch9727`, `TokenBirthHydrator7441.createOnlyBirth9727`
- Tests: `Aate9727UnansweredReadTest`, `Aate9727BirthInOneReadTest`, `Aate9727HolderMemoryTest`, `Aate8452HeliusBudgetTest`
- Remaining: Provider outages and the daily credit limit.

## P0-09 Entry-zone wake lifecycle

**VERIFIED REPAIRED**

- Root cause: A wake took the coin off the waiting list before its pass ran; a pass that was dropped or threw never put it back and nothing recorded the end.
- Before: 76 wakes started and none reported an end.
- After: Every wake ends once, under a name. An unfinished pass puts the coin back unless a newer refusal stands.
- Since then: Phone, 5.0.9727: 32 wakes started, 29 passed, 3 joined, none lost. Preserved unchanged.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/EntryZone9627.kt`, `engine/BotService.kt`
- Functions: `EntryZone9627.begin`
- Tests: `Aate9727LatencyRepairsTest`
- Remaining: None.

## P0-10 Lane-to-FDG handoff

**VERIFIED REPAIRED**

- Root cause: A generic pre-check, a lane's losing streak or the receiving lane's past record could drop a coin its own lane had qualified, and an ended hand-off left no reason.
- Before: 339 hand-offs without a full pass and no reason kept.
- After: The coin's own admission is asked first, on the score its lane gave it. Safety and a measured present negative still refuse. Every hand-off ends under a reason.
- Since then: 5.0.9728: the wait for a launch's first buyers, about 1,700 lane decisions in the last report, now has a read behind it that works.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/OwnAdmissionFirst9727.kt`, `engine/HandoffThroughput8190.kt`, `engine/SpecialistOwnership7951.kt`, `engine/truth/HeardClock9075.kt`, `engine/truth/CandidateAdmission8136.kt`, `engine/truth/StrategyElection8243.kt`, `engine/LaneExecutionCoordinator.kt`
- Functions: `CandidateAdmission8136.assessOnLaneScore9727`, `CandidateAdmission8136.ownScore9727`
- Tests: `Aate9727OwnAdmissionFirstTest`, `Aate9727LaneScoreTest`, `Aate9727LatencyRepairsTest`, `Aate8190HandoffThroughputTest`
- Remaining: None.

## P1-01 Missed runners, one by one

**VERIFIED REPAIRED**

- Root cause: 388 different missed runners across seven phone reports, each with its own gate, reads and trades.
- Before: 147 were Mayhem coins (banned), 92 ordinary; 42 of the ordinary ones were stopped by one fixed score of 50 and 28 by an unread age.
- After: The fixed 50 and the unread age are repaired. Checked and kept: 14 stopped by the empty-curve check had under half a SOL in the curve when they were read, and the trade count beside it covers every stream; 8 stopped on holders had one wallet at 10.3–25.7 % on a curve or 5.9 % on a pool; the low-liquidity and low-cap rows were pools of a few dollars.
- Since then: 5.0.9728: 351 heard coins parked on their source's record and 421 on their pathway's are now listed on their own facts.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/CandidateAdmission8136.kt`, `engine/truth/CanonicalEntryFloor7266.kt`, `engine/truth/TokenBirthHydrator7441.kt`
- Functions: `CanonicalEntryFloor7266`
- Tests: `Aate9727LaneScoreTest`, `Aate9727BirthInOneReadTest`
- Remaining: A coin no source priced cannot be replayed. Being let through a gate does not prove the trade would have paid.

## P1-02 Spent-move classification

**VERIFIED REPAIRED**

- Root cause: The run into a base was taken off the base's own move for ever.
- Before: A coin that had run and then based for a quarter of an hour still read as spent.
- After: Fifteen minutes traded inside its own range starts a new move. A coin still at its high is spent as before.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/TokenBase9727.kt`, `engine/truth/NetEdge8030.kt`, `engine/truth/ChartTurn9727.kt`
- Functions: `TokenBase9727.basedOnBars9727`, `ChartTurn9727.onTrade`
- Tests: `Aate9727BaseAndPickTest`, `Aate9526SpentMoveWiringTest`
- Remaining: None.

## P1-03 Chart-state interpretation

**VERIFIED REPAIRED**

- Root cause: A refusal for a red chart was not asked again when the coin turned, and a tape kept out of order was re-sorted by every reader.
- Before: The coin waited for its next turn in the queue.
- After: The trade that turns a refused coin green runs its full pipeline again, capped per coin. The gate stands, and a falling chart now also binds on launch fires.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/ChartTurn9727.kt`, `engine/truth/ChartDirection9607.kt`, `engine/truth/TradePlan7739.kt`
- Functions: `ChartTurn9727.onTrade`
- Tests: `Aate9727ChartTurnTest`, `Aate9607GreenChartAndSavedRowsTest`
- Remaining: None.

## P1-04 Early opportunity and base recognition

**VERIFIED REPAIRED**

- Root cause: A coin once 20 % under its high was called faded for good, and a coin with fewer than five stored price rows had no stage at all.
- Before: 92,732 stage reads ended unknown in the 5.0.9724 report.
- After: A base ends the faded state. A base or an early breakout is named from the coin's own trades. A shape that is neither stays unknown.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/LaunchPhaseAuthority7401.kt`, `engine/truth/LaunchLifecycle8136.kt`, `engine/truth/TapeStage8316.kt`, `engine/TokenMetricStageRouter.kt`
- Functions: `TapeStage8316.shape9727`
- Tests: `Aate9727NewLifeTest`, `Aate9727TapeShapeTest`
- Remaining: None.

## P1-05 Runner hunters

**VERIFIED REPAIRED**

- Root cause: Every pick was treated as a proven launch fire on the strength of a replay table.
- Before: Unproven picks skipped the chart and holder reads other coins face.
- After: A pick earns those waivers only from its own forward record. It still puts the coin in front of the lanes.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/RunnerHunter9230.kt`, `engine/PreTradeHardGate.kt`, `engine/truth/FreshLaunchSelector7737.kt`
- Functions: `RunnerHunter9230.earnedFire9727`
- Tests: `Aate9727BaseAndPickTest`, `Aate9236RunnerPickHolderReadTest`
- Remaining: The models have not been retrained. No earning edge is claimed for them.

## P1-06 Learning-data integrity

**VERIFIED REPAIRED**

- Root cause: The owner's own trades were taught to the bot as its own.
- Before: A manual win or loss moved lane records.
- After: Manual trades are settled and counted and never teach. Identity, paper/live separation, timestamps and costs were checked and were already right.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/ManualTrade9727.kt`, `engine/truth/CanonicalFinalizedTradeBus6464.kt`, `engine/truth/EntryStrategySnapshot6450.kt`
- Functions: `ManualTrade9727.sourceFor9727`
- Tests: `Aate9727ManualTradeTest`
- Remaining: Records written before this build keep the label they were given.

## P1-07 Buyer-flow interpretation

**VERIFIED REPAIRED**

- Root cause: EXPRESS scored the buy share twice and refused on it.
- Before: One statistic could overrule everything else about a coin.
- After: It is scored once and never vetoes. Signed direction, wallets and duplicate trades were already right.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `v3/scoring/ShitCoinExpress.kt`, `engine/market/BuyerFlow8666.kt`
- Functions: `BuyerFlow8666.freshPrint9727`
- Tests: `Aate9727ExpressFlowTest`
- Remaining: None.

## P1-08 Native lane qualification

**VERIFIED REPAIRED**

- Root cause: Past results of a lane or a name group raised a new coin's bar, and a fixed 50 overrode each lane's own score.
- Before: A coin could be refused for what other coins did.
- After: Each lane judges on its own score and its own bar. A record may lower a bar and never raise it. The roles, zones and floors of the lanes are unchanged.
- Since then: BLUECHIP had 0 final allows: 74 of its 81 stops are the single-wallet holder check on wallets the report names. That is a safety standard on the coin's own holders and stands.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/CanonicalEntryFloor7266.kt`, `engine/truth/NativeScoreFloor8528.kt`, `engine/truth/LearntBars9515.kt`, `v3/scoring/ShitCoinTraderAI.kt`, `v3/scoring/MoonshotTraderAI.kt`, `engine/FinalDecisionGate.kt`, `engine/LaneAutoPauseGuard.kt`
- Functions: `LearntBars9515.groupNudge9727`
- Tests: `Aate9727OwnBarTest`, `Aate9727LaneScoreTest`, `Aate7936EntryBarsTest`
- Remaining: After-cost profit by lane needs live lots on this build.

## P1-09 Cortex authority

**VERIFIED REPAIRED**

- Root cause: Learned doors could bind again on the average of a group.
- Before: A group mean could veto a coin.
- After: Group records advise and are counted; they do not refuse. A fact about the coin itself can still earn authority.
- Since then: Phone, 5.0.9727: 200 assessments, 1 graded. No authority is given to it.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/PerCoinTruth9256.kt`, `engine/truth/LiveEdgeGate7877.kt`, `engine/truth/LaneAuthority8577.kt`, `engine/truth/LaunchEdge9275.kt`
- Functions: `PerCoinTruth9256.groupVerdict9727`
- Tests: `Aate9727GroupVerdictTest`
- Remaining: Cortex has not shown an after-cost gain, so its authority is not widened.

## P1-10 Cross-contamination

**VERIFIED REPAIRED**

- Root cause: Manual trades, a lane's closes, the bot's own losing spell and an old life stage all reached coins they did not belong to.
- Before: The regime tightened on the bot's own closes and read as the market.
- After: None of the four reaches another coin's decision.
- Since then: 5.0.9728: the records of a coin's source, phase and look-alikes no longer reach its score or size (R214).
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/ManualTrade9727.kt`, `engine/RegimeDetector.kt`, `engine/LaneExpectancyDamper.kt`, `engine/truth/LaunchLifecycle8136.kt`
- Functions: `ManualTrade9727.sourceFor9727`
- Tests: `Aate9727ManualTradeTest`, `Aate9727OwnBarTest`, `Aate9727NewLifeTest`
- Remaining: None.

## P1-11 Missing cumulative repairs

**VERIFIED ALREADY CORRECT**

- Root cause: Every repair in docs/RECOVERY_LEDGER.md was traced to compiled source on main at 5.0.9726.
- Before: As described.
- After: No change needed.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/PipelineHealthCollector.kt`
- Functions: `PipelineHealthCollector`
- Tests: `Aate9727ProtectiveSellTest`
- Remaining: None.

## P1-12 Account growth and economic reconciliation

**VERIFIED REPAIRED**

- Root cause: The same two causes as P0-06 left closed lots with two costs or no buy.
- Before: 67 of 454 lots of the last seven days unresolved.
- After: New lots keep one cost. The arithmetic of the growth book was checked and is right.
- Since then: Phone, 5.0.9727: 387 of 455 lots matched, 68 unresolved.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/AccountingIntegrity7948.kt`, `engine/truth/CanonicalPositionAuthority6441.kt`
- Functions: `AccountingIntegrity7948.sweepMissingReceipts9727`
- Tests: `Aate9727HeldValueAndReceiptTest`, `Aate7948AccountingTest`
- Remaining: Old lots whose receipts disagree stay marked unresolved, as the order asks. How many the sweep closes shows in the first phone report.

## A-1 Tape processing

**VERIFIED REPAIRED**

- Root cause: Every program frame was decoded and booked to its end on the thread that reads the socket, so one slow coin delayed all.
- Before: 17,892 frames waited 30 s or more; nine disconnects on a missed ping.
- After: The socket thread only hands a frame over. Three lanes book it, one coin always in the same lane, so its order is kept.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `network/HeliusCurveTape8354.kt`, `network/HeliusWebSocket.kt`, `network/PumpLogEvents9728.kt`, `network/PumpSwapTape8307.kt`, `engine/DataOrchestrator.kt`
- Functions: `HeliusCurveTape8354`, `PumpTx9728`
- Tests: `Aate9728TapeHandoffTest`
- Remaining: How long frames wait on the phone is not yet known.

## A-2 Allocation hotspots

**BLOCKED — RELEASE INCOMPLETE**

- Root cause: The same prints, strings and patterns were rebuilt for the sheet, the lane choice and the tail gates.
- Before: 463 KB for one coin check on the fixture.
- After: 365 KB, and 2,535 of 2,535 steady decisions unchanged. No one place holds more than 3 % of what is left.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/TradeTape8100.kt`, `engine/truth/CoinGrades9286.kt`, `engine/PassInputs9414.kt`, `engine/BotService.kt`
- Functions: `PassInputs9414.nothingNew9728`
- Tests: `Aate9728OneLotOneCostTest`, `Aate9414PassInputsTest`
- Remaining: The three named stages have to be measured again on the phone.

## A-3 Labeler

**VERIFIED REPAIRED**

- Root cause: Every save wrote every open label again, decision-time facts included.
- Before: 275 MB for a save of 1,600 labels on the fixture (about 85 MB on the phone's smaller book).
- After: 87 MB for the same save; the facts fixed at the decision are kept packed and written as they are.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/ForwardReturnLabeler7731.kt`, `engine/truth/ObservationCheckpointWriter9325.kt`
- Functions: `ForwardReturnLabeler7731.frozenMembers9728`, `JsonRows9728`
- Tests: `Aate9728LabelRowTest`, `Aate9678P0RepairsTest`
- Remaining: The save still allocates; it is a third of what it was, not nothing.

## A-4 Thread ownership

**VERIFIED REPAIRED**

- Root cause: Fixed pools never let an idle thread go.
- Before: 437 live threads.
- After: An idle pool ends its threads after 20 s and starts them again on the next task, same size and order. Sell, stop, close and shutdown pools are not touched.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `util/IdleThreads9728.kt`, `util/AppDispatchers.kt`, `network/CachedDns9157.kt`, `engine/truth/MaintenanceWorker6448.kt`
- Functions: `IdleThreads9728.fixed`, `IdleThreads9728.single`
- Tests: `Aate9728OneLotOneCostTest`, `Aate8665RegimeAnrRegressionTest`
- Remaining: The count on the phone is not yet known.

## A-5 Network amplification

**VERIFIED REPAIRED**

- Root cause: Reads that could only be refused were repeated, and a safety report asked for every pool of a coin at once.
- Before: One opening read succeeded for 97 that did not, at up to 880 KB each; 7,579 pool reads were pushed out of a queue of 32 in 16 minutes.
- After: An opening costs 34 to 105 KB on 14 live launches; a report asks for three pools at a time.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/LaunchWindow9292.kt`, `engine/truth/PoolLock8895.kt`, `engine/truth/LaunchFacts8840.kt`, `engine/truth/OnChainDepth8038.kt`, `network/ChainLaunchFeed8179.kt`
- Functions: `LaunchWindow9292.anchor9728`, `PoolLock8895.requestForReport9728`
- Tests: `Aate9292LaunchWindowTest`
- Remaining: The paid and the free streams both stay on, as the owner asked, so the received volume is not cut there.

## A-6 Retry amplification

**VERIFIED REPAIRED**

- Root cause: A request held by a full heap was counted and tried at every look, and a coin with nothing new was judged again.
- Before: 6,089 heap-held evaluations counted.
- After: One hold counts once; a second look needs new facts; an opening that can never be read is not asked again.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/FastLaneRetry9054.kt`, `engine/truth/FastLane8962.kt`, `engine/PassInputs9414.kt`
- Functions: `PassInputs9414.nothingNew9728`
- Tests: `Aate9728OneLotOneCostTest`, `Aate9302ReplaySlotsTest`, `Aate9292LaunchWindowTest`
- Remaining: None.

## A-7 Decision freshness

**BLOCKED — RELEASE INCOMPLETE**

- Root cause: The gap between a ready lane and its sealed ticket was time the process stood still for memory, with trades arriving late behind it.
- Before: Median 44.5 s on five live fills.
- After: Its two causes are reduced (A-1, A-2) and a judged coin is no longer dropped from a busy fact queue.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `network/HeliusCurveTape8354.kt`, `engine/truth/LaunchFacts8840.kt`, `engine/BotService.kt`
- Functions: `LaunchFacts8840.preAsk9436`
- Tests: `Aate9728TapeHandoffTest`, `Aate9292LaunchWindowTest`
- Remaining: Only fills on the phone can show the gap.

## A-8 Accounting

**BLOCKED — RELEASE INCOMPLETE**

- Root cause: A lot's cost had two writers, and a buy still owed was forgotten when the process died.
- Before: 68 lots of seven days unresolved; two sales with no buy on record.
- After: New lots keep one cost and one buy through a restart.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/CanonicalPositionAuthority6441.kt`, `engine/truth/AccountingIntegrity7948.kt`, `engine/truth/LiveTruth8064.kt`, `engine/sell/SellFinalizationCoordinator.kt`
- Functions: `CanonicalPositionAuthority6441.settleCostToReceipt9728`, `AccountingIntegrity7948.owedAfterRestart9728`
- Tests: `Aate9728OneLotOneCostTest`, `Aate9728CloseFiledOnceTest`
- Remaining: The 68 lots and the two orphan sales stay unresolved: their buys were never written and nothing on file proves them. They are not guessed.

## A-9 Preservation

**VERIFIED REPAIRED**

- Root cause: The buy route, the sell route and the entry-zone wakes of 5.0.9727 work.
- Before: Fills 2.7 to 7.0 s, sales 2.0 to 5.8 s, 32 wakes with 32 ends.
- After: None of the three is changed. 2,535 of 2,535 steady decisions on the comparison coins read the same.
- Files (under `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/`): `engine/truth/EntryZone9627.kt`, `engine/truth/LiveRiskPolicy7807.kt`
- Functions: `EntryZone9627.begin`
- Tests: `Aate9727LatencyRepairsTest`, `Aate9727ProtectiveSellTest`, `Aate9725BalanceStakeTest`
- Remaining: None.

## Regression result

Full compile; 14,197 unit and integration tests, 0 failures; every static check of the build workflow and the release gate pass. The Android build, install, start-up and upgrade run in the GitHub workflow for this commit; its result is on the run, not here. No memory or battery soak on a phone has been done.
