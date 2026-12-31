package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9678P0RepairsTest {

    private fun mainSrc(rel: String): String {
        val candidates = listOf(
            File("src/main/kotlin/com/lifecyclebot/$rel"),
            File("app/src/main/kotlin/com/lifecyclebot/$rel"),
            File("lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/$rel"),
        )
        return candidates.first { it.isFile }.readText()
    }

    @Test
    fun p0_01_learningTicksOffDefaultDispatcherWithBoundedCursorAndDirtyTracking() {
        val bot = mainSrc("engine/BotService.kt")
        assertTrue(bot.contains("learningTickDispatcher9678 = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)"))
        assertTrue(bot.contains("prefetchDispatcher9678 = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(4)"))
        assertTrue(bot.contains("prefetchInFlight9678.add(ts.mint)"))
        assertTrue(bot.contains("scope.launch(learningTickDispatcher9678 + CoroutineName(\"learning-ticks-8020\"))"))
        assertTrue(bot.contains("LEARNING_TICK_MEMORY_BACKOFF_9678"))

        val shadow = mainSrc("engine/truth/LaneShadowProof7307.kt")
        assertFalse(shadow.contains("open.entries.toList()"))

        val regret = mainSrc("engine/truth/ExitRegret7752.kt")
        assertFalse(regret.contains("pending.entries.toList()"))
        assertFalse(regret.contains("horizons8379.entries.toList()"))
        assertTrue(regret.contains("if (dirty9678) persist()"))

        val labeler = mainSrc("engine/truth/ForwardReturnLabeler7731.kt")
        assertTrue(labeler.contains("private val dirty9678"))
        assertTrue(labeler.contains("private val cellsDirty9678"))
        assertTrue(labeler.contains("private val booksDirty9678"))
        // V5.0.9728 — no second copy of every row is retained: the parts fixed at the decision are kept deflated instead
        assertFalse(labeler.contains("cachedPendingRows9678"))
        assertTrue(labeler.contains("private fun frozenMembers9728(o: Obs): String"))
        assertTrue(labeler.contains("val deadlineDue9678"))
        assertTrue(labeler.contains("val tickBudget9678 = 512"))
    }

    @Test
    fun p0_02_cheapPriceAxisFormatterIsAllocationLightAndAccurateForMicroCaps() {
        val ui = mainSrc("ui/MainActivity.kt")
        assertFalse(ui.contains("\"%.2e\".format"))
        assertTrue(ui.contains("chartEntries.add(Entry(chartIdx++, pf))"))
        assertTrue(ui.contains("if (samePrice && nowMs - lastChartRedrawAtMs9678 < 1_000L) return"))
        assertEquals("0", MainActivity.formatPriceAxisLabel9678(0f))
        assertEquals("0", MainActivity.formatPriceAxisLabel9678(-0.5f))
        assertEquals("0", MainActivity.formatPriceAxisLabel9678(Float.NaN))
        assertEquals("12.35", MainActivity.formatPriceAxisLabel9678(12.346f))
        assertEquals("0.054321", MainActivity.formatPriceAxisLabel9678(0.054321f))
        assertEquals("1.23e-05", MainActivity.formatPriceAxisLabel9678(0.00001234f))
        assertEquals("9.99e-09", MainActivity.formatPriceAxisLabel9678(0.00000000999f))
        assertEquals("1.00e-08", MainActivity.formatPriceAxisLabel9678(0.00000001f))
    }

    @Test
    fun p0_03_pairToV3TimersAndUnifiedPositionRegistryCacheWork() {
        CycleClock9238.PairToV3Timers9678.measure("toxic_cb") { 1 }
        CycleClock9238.PairToV3Timers9678.measure("can_propose") { 1 }
        CycleClock9238.PairToV3Timers9678.measure("entry_conflict_9538") { 1 }
        CycleClock9238.PairToV3Timers9678.measure("recovery_check") { 1 }
        CycleClock9238.PairToV3Timers9678.measure("ai_degraded") { 1 }
        CycleClock9238.PairToV3Timers9678.measure("prefetch") { 1 }
        CycleClock9238.PairToV3Timers9678.measure("run_v3") { 1 }
        val line = CycleClock9238.PairToV3Timers9678.snapshotLine()
        for (stage in listOf("toxic_cb", "can_propose", "entry_conflict_9538", "recovery_check", "ai_degraded", "prefetch", "run_v3")) {
            assertTrue("missing $stage in $line", line.contains("$stage["))
        }

        UnifiedPositionRegistry.invalidateCensus9678()
        val first = UnifiedPositionRegistry.cachedSnapshotAllOpen9678(10_000L)
        val second = UnifiedPositionRegistry.cachedSnapshotAllOpen9678(10_100L)
        assertTrue("cached census should reuse list within 500ms", first === second)

        val regSrc = mainSrc("engine/UnifiedPositionRegistry.kt")
        assertTrue(regSrc.contains("BotService.status.tokens[mint]?.position?.isOpen == true"))
    }

    @Test
    fun p0_04_nativeQualifiedAdmitRefusesDumpingNoSetupAndExhaustionEvenWithInactiveDoors() {
        fun baseLiveCandidate(
            mint: String,
            stage: String,
            selectedSetup: String? = null,
            nativeSetup: String = "IGNITION",
            pastPeak: String? = null,
            freshTopFading: String? = null,
            chartWait: String? = null,
        ) = CandidateAdmission8136.Candidate8136(
            mint = mint,
            lane = "MOONSHOT",
            selectedSetup = selectedSetup,
            stage = stage,
            priceAgeMs = 1_000L,
            expectedGrossPct = 25.0,
            costPct = 4.0,
            costSizeSol = 0.05,
            nativeQualified8213 = true,
            nativeSetup8213 = nativeSetup,
            live = true,
            liveEdge8114 = "CARRIED_8538",
            pastPeak9603 = pastPeak,
            freshTopFading9606 = freshTopFading,
            chartWait9607 = chartWait,
        )

        val inactiveDoors: (String) -> Boolean = { false }

        // 1. Hammy (DUMPING)
        val hammy = CandidateAdmission8136.decide8136(
            baseLiveCandidate("HammyMint9678", stage = "DUMPING"),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, hammy.terminal)

        // 2. TA (NO_SETUP without independently validated setup)
        val ta = CandidateAdmission8136.decide8136(
            baseLiveCandidate("TAMint9678", stage = "NO_SETUP"),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, ta.terminal)

        // 3. LARPCHECK (Life 0.99 / pastPeak)
        val larpcheck = CandidateAdmission8136.decide8136(
            baseLiveCandidate("LARPCHECK9678", stage = "BASE", pastPeak = "0.99@78m"),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, larpcheck.terminal)

        // 4. BTCC (60s falling -12.6% / chartWait)
        val btcc = CandidateAdmission8136.decide8136(
            baseLiveCandidate("BTCC9678", stage = "BASE", chartWait = "CHART_RED_60S_9607"),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.decide8136(baseLiveCandidate("BTCC9678", stage = "BASE"), doorBinds8393 = inactiveDoors).terminal, btcc.terminal)

        // 5. DEGENSANTA (5m falling -11% / freshTopFading)
        val degensanta = CandidateAdmission8136.decide8136(
            baseLiveCandidate("DEGENSANTA9678", stage = "BASE", freshTopFading = "FRESH_TOP_FADING_9606"),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, degensanta.terminal)

        // 6. Valid supported causal setup / early-launch must still ADMIT
        val supportedWinner = CandidateAdmission8136.decide8136(
            baseLiveCandidate("Winner9678", stage = "BASE", selectedSetup = "BASE_ACCUM", nativeSetup = "BASE_ACCUM").copy(
                firedSetups8528 = setOf("BASE_ACCUM"),
                setups = listOf(
                    CandidateAdmission8136.Evidence8136(
                        kind = "SETUP",
                        id = "BASE_ACCUM",
                        n = 30,
                        meanPct = 28.0,
                        sePct = 3.0,
                        runnerRate = 0.25,
                    )
                ),
            ),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.ADMIT, supportedWinner.terminal)

        // 7. Legitimate supported reversal setup even in DUMPING stage must remain available
        val supportedReversal = CandidateAdmission8136.decide8136(
            baseLiveCandidate("Reversal9678", stage = "DUMPING", selectedSetup = "RECLAIM_REVERSAL", nativeSetup = "RECLAIM_REVERSAL").copy(
                firedSetups8528 = setOf("RECLAIM_REVERSAL"),
                setups = listOf(
                    CandidateAdmission8136.Evidence8136(
                        kind = "SETUP",
                        id = "RECLAIM_REVERSAL",
                        n = 30,
                        meanPct = 24.0,
                        sePct = 3.0,
                        runnerRate = 0.20,
                    )
                ),
            ),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.ADMIT, supportedReversal.terminal)
    }

    @Test
    fun p0_05_btccSlidingProfitFloorArmAndRaisePreservedWithoutCappingRunners() {
        val book = ProfitFloorBook9499()
        // ARM: 38.77% peak -> 15.51% floor; RAISE: 46.10% peak -> 18.44% floor
        assertEquals(15.508, 38.77 * 0.40, 0.01)
        assertEquals(18.44, 46.10 * 0.40, 0.01)

        // Above floor (25.0% > 18.44%): does not fire; below floor (18.0% < 18.44%): fires breach timestamp.
        assertEquals(null, book.observe("btcc-lot", 1_000L, 1_000L, 25.0, 46.10, 18.44, 1_000L))
        assertEquals(2_000L, book.observe("btcc-lot", 2_000L, 2_000L, 18.0, 46.10, 18.44, 1_000L))

        // Restart recovery preserves floor for matching lot and cost basis.
        val receipt = com.lifecyclebot.data.PositionSlidingLock9565("btcc-mint", "btcc-lot", 1_000L, "MOONSHOT", true, 18.44, 2_000L, 0.0001)
        val restored = com.lifecyclebot.data.PositionSlidingLock9565.fromJson9565(org.json.JSONObject(receipt.toJson9565()!!.toString()))!!
        assertEquals(18.44, restored.floorForNewMark(2_001L, 0.0001, 46.10)!!, 0.01)

        // Large runner (+900% peak, currently +600%) above its 0.40 floor is held (not capped).
        assertTrue(RunnerDoctrine8584.holds8584("MOONSHOT", "TAKE_PROFIT", pnlPct = 600.0, peakPct = 900.0, keep = 0.40))

        // SellAmountAuthority recognizes profit-protect exit reason for executable sell authority.
        assertTrue(com.lifecyclebot.engine.sell.SellAmountAuthority.isProfitProtectExitReason("TICK_PROFIT_LOCK_peak46_floor18_now18"))

        // P0-06: Protective exits use faster stale-closing recovery and release on RESERVATION_LOT_UNVERIFIED.
        val ledgerSrc = mainSrc("engine/truth/PositionStateLedger6454.kt")
        assertTrue(ledgerSrc.contains("\"PROFIT_LOCK\", \"PROFIT_FLOOR\", \"TRAILING\", \"BREAKEVEN\", \"TAKE_PROFIT\""))
        assertTrue(ledgerSrc.contains("leaseIdle5s9682"))
        assertTrue(ledgerSrc.contains("5_000L"))
        val execSrc = mainSrc("engine/Executor.kt")
        assertTrue(execSrc.contains("abandonTerminalSell(terminalPidLive6455, \"RESERVATION_LOT_UNVERIFIED\")"))

        // P0-01/P0-02/P0-05: ToolkitSignalSheet exact fingerprint match, FastLane8962 pressure floor 6, PlaybookCheckpoint 2 MiB cap, shadow spent-move bypass.
        val sheetSrc = mainSrc("engine/ToolkitSignalSheet.kt")
        assertTrue(sheetSrc.contains("it.marketFingerprint == marketFingerprint(ts)"))
        assertEquals(6, com.lifecyclebot.engine.truth.FastLane8962.SHARED_SLOTS_UNDER_HEAP_PRESSURE_9350)
        val cpSrc = mainSrc("engine/cortex/PlaybookCheckpointImage9310.kt")
        assertTrue(cpSrc.contains("sizeHint.coerceIn(1_024, 2 * 1024 * 1024)"))
        val admissionSrc = mainSrc("engine/truth/CandidateAdmission8136.kt")
        assertTrue(admissionSrc.contains("effectiveMove9682"))
        assertTrue(admissionSrc.contains("!proof9682.binds"))
    }

    @Test
    fun p0_05_shadowSpentMoveDoesNotBlockE5qmdWAdmission() {
        fun e5qmdWCandidate(expectedGrossPct: Double) = CandidateAdmission8136.Candidate8136(
            mint = "E5qmdWMint9682",
            lane = "MOONSHOT",
            selectedSetup = "BREAKOUT_RUNNER",
            stage = "BASE",
            priceAgeMs = 1_000L,
            expectedGrossPct = expectedGrossPct,
            costPct = 4.0,
            costSizeSol = 0.05,
            nativeQualified8213 = true,
            nativeSetup8213 = "BREAKOUT_RUNNER",
            live = true,
            liveEdge8114 = "CARRIED_8538",
            firedSetups8528 = setOf("BREAKOUT_RUNNER"),
            setups = listOf(
                CandidateAdmission8136.Evidence8136(
                    kind = "SETUP",
                    id = "BREAKOUT_RUNNER",
                    n = 30,
                    meanPct = 28.0,
                    sePct = 3.0,
                    runnerRate = 0.25,
                )
            ),
        )

        val inactiveDoors: (String) -> Boolean = { false }
        val uncutAdmit = CandidateAdmission8136.decide8136(
            e5qmdWCandidate(expectedGrossPct = 25.0),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.ADMIT, uncutAdmit.terminal)

        val shadowCutRefuse = CandidateAdmission8136.decide8136(
            e5qmdWCandidate(expectedGrossPct = 3.6),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, shadowCutRefuse.terminal)
        assertTrue(
            "expected economics refusal when shadow cut applied, got: ${shadowCutRefuse.reason}",
            shadowCutRefuse.reason.contains("EXECUTION_ECONOMICS"),
        )
    }

    @Test
    fun p0_05_netEdgeUnshadowProtectsAllDownstreamConsumersAndMultiTokenCohort() {
        val cutRead = com.lifecyclebot.engine.truth.StrategyMove8153.Move8153(
            expectedGrossPct = 3.6,
            basis = "MANDATE",
            deferForHistory = false,
            uncutGrossPct = 25.0,
        )
        val unshadowed = com.lifecyclebot.engine.truth.NetEdge8030.unshadowMandateMove9683(
            mint = "E5qmdWMint9683",
            lane = "MOONSHOT",
            setup = "BREAKOUT_RUNNER",
            m = cutRead,
            nowMs = 1_000L,
            proofOverride9685 = com.lifecyclebot.engine.truth.SpentMove9526.Proof9527.LIVE_UNGRADED,
        )
        assertEquals(25.0, unshadowed.expectedGrossPct, 0.0)

        // V5.0.9956 (R151 amended): a lane mandate is never cut by the coin's own run, certified or not; own-chart RANGE/H1
        //    cuts stay untouched.
        assertEquals(
            25.0,
            com.lifecyclebot.engine.truth.NetEdge8030.unshadowMandateMove9683(
                mint = "E5qmdWMint9683",
                lane = "MOONSHOT",
                setup = "BREAKOUT_RUNNER",
                m = cutRead,
                nowMs = 1_000L,
                proofOverride9685 = com.lifecyclebot.engine.truth.SpentMove9526.Proof9527.CERTIFIED,
            ).expectedGrossPct,
            0.0,
        )
        val rangeRead = cutRead.copy(basis = "RANGE")
        assertEquals(
            3.6,
            com.lifecyclebot.engine.truth.NetEdge8030.unshadowMandateMove9683(
                mint = "E5qmdWMint9683",
                lane = "MOONSHOT",
                setup = "BREAKOUT_RUNNER",
                m = rangeRead,
                nowMs = 1_000L,
                proofOverride9685 = com.lifecyclebot.engine.truth.SpentMove9526.Proof9527.LIVE_UNGRADED,
            ).expectedGrossPct,
            0.0,
        )

        // Replay cohort with causal setup evidence vs adverse controls.
        val inactiveDoors: (String) -> Boolean = { false }
        for (mint in listOf("E5qmdW9683", "ARTBLOOM9683", "SILK9683", "PARCEL9683", "KRLY9683")) {
            val supported = CandidateAdmission8136.decide8136(
                CandidateAdmission8136.Candidate8136(
                    mint = mint,
                    lane = "MOONSHOT",
                    selectedSetup = "BREAKOUT_RUNNER",
                    stage = "BASE",
                    priceAgeMs = 1_000L,
                    expectedGrossPct = unshadowed.expectedGrossPct,
                    costPct = 4.0,
                    costSizeSol = 0.05,
                    nativeQualified8213 = true,
                    nativeSetup8213 = "BREAKOUT_RUNNER",
                    live = true,
                    liveEdge8114 = "CARRIED_8538",
                    firedSetups8528 = setOf("BREAKOUT_RUNNER"),
                    setups = listOf(
                        CandidateAdmission8136.Evidence8136(
                            kind = "SETUP",
                            id = "BREAKOUT_RUNNER",
                            n = 30,
                            meanPct = 28.0,
                            sePct = 3.0,
                            runnerRate = 0.25,
                        )
                    ),
                ),
                doorBinds8393 = inactiveDoors,
            )
            assertEquals("$mint with causal setup should ADMIT", CandidateAdmission8136.Terminal8136.ADMIT, supported.terminal)

            // Same uncut gross without causal setup (NO_SETUP) must still REFUSE.
            val noSetup = CandidateAdmission8136.decide8136(
                CandidateAdmission8136.Candidate8136(
                    mint = mint,
                    lane = "MOONSHOT",
                    selectedSetup = null,
                    stage = "NO_SETUP",
                    priceAgeMs = 1_000L,
                    expectedGrossPct = unshadowed.expectedGrossPct,
                    costPct = 4.0,
                    costSizeSol = 0.05,
                    nativeQualified8213 = true,
                    nativeSetup8213 = "BREAKOUT_RUNNER",
                    live = true,
                    liveEdge8114 = "CARRIED_8538",
                ),
                doorBinds8393 = inactiveDoors,
            )
            assertEquals("$mint without setup must REFUSE", CandidateAdmission8136.Terminal8136.REFUSE, noSetup.terminal)
        }

        val retrySrc = mainSrc("engine/truth/FastLaneRetry9054.kt")
        assertTrue(retrySrc.contains("waitStep9683 = minOf(250L, waitStep9683 * 2L)"))
        val birthSrc = mainSrc("engine/truth/TokenBirthHydrator7441.kt")
        assertTrue(birthSrc.contains("if (anyRpcAnswered) RETRY_COOLDOWN_MS else NO_RPC_COOLDOWN_MS"))
        val cpSrc = mainSrc("engine/cortex/PlaybookCheckpointImage9310.kt")
        assertTrue(cpSrc.contains("buildString(pending.size * 96 + 16)"))

        val lpSrc = mainSrc("engine/cortex/LanePlaybook7907.kt")
        assertTrue(lpSrc.contains("LearningPersistence.saveTogetherLazy9669"))
        assertTrue(lpSrc.contains("if (dropLaneJsonCache)"))
        val orchSrc = mainSrc("engine/DataOrchestrator.kt")
        assertTrue(orchSrc.contains("tapeResearchDispatcher9684"))
        assertTrue(orchSrc.contains("tapeEvidenceState9685"))
        assertTrue(orchSrc.contains("whaleFanoutPermits9685"))

        // V5.0.9686: NO_APP must remain conservative (binds == true), birth hydrator fails over mid-attempt, and sheet shares ModeRouter classification.
        assertTrue(com.lifecyclebot.engine.truth.SpentMove9526.Proof9527.NO_APP.binds)
        assertTrue(birthSrc.contains("exhaustedCursor9686"))
        assertTrue(birthSrc.contains("for (fallbackRpc in rpcCandidates)"))
        val bridgeSrc = mainSrc("engine/SpecialistBrainBridge7542.kt")
        assertTrue(bridgeSrc.contains("classification9686: ModeRouter.Classification? = null"))
        val sheetSrc2 = mainSrc("engine/ToolkitSignalSheet.kt")
        assertTrue(sheetSrc2.contains("SpecialistBrainBridge7542.evaluate(ts, resolvedCls9686)"))

        // V5.0.9687 / V5.0.9688 / V5.0.9689: bounded LRU passMemo9688 with generation/mode key, HARD/CRITICAL-only eviction, CRITICAL 180s max deferral, and O(1) paper exit sweep census.
        assertTrue(lpSrc.contains("fun trimCachedJson9687()"))
        assertTrue(lpSrc.contains("passMemo9688[ts.mint]?.read(ts, ts.mint, nowMs, key)"))
        assertTrue(lpSrc.contains("PASS_MEMO_CAP_9688"))
        assertTrue(lpSrc.contains("private fun passKey9689("))
        assertTrue(lpSrc.contains("p9688 == \"HARD\" || p9688 == \"CRITICAL\""))
        val mgSrc = mainSrc("engine/MemoryGuard7977.kt")
        assertTrue(mgSrc.contains("LanePlaybook7907.trimCachedJson9687()"))
        assertTrue(orchSrc.contains("tapeEvidenceState9685.entries.removeIf"))
        assertTrue(orchSrc.contains("catch (ce: kotlinx.coroutines.CancellationException)"))
        assertTrue(orchSrc.contains("val hadPendingDirty9690 = if (!completedNormal) state9685.getAndSet(0) == 2 else false"))
        assertTrue(orchSrc.contains("if (hadPendingDirty9690 && targetScope.coroutineContext[kotlinx.coroutines.Job]?.isActive == true)"))
        val labelerSrc2 = mainSrc("engine/truth/ForwardReturnLabeler7731.kt")
        assertTrue(labelerSrc2.contains("private const val OBS_PREFIX_9689 = \"obs_9689|\""))
        assertTrue(labelerSrc2.contains("if (!force && isCritical9690) {\n            persistDirtyIncremental9689(limit = 256)"))
        assertTrue(labelerSrc2.contains("!pendingDirtyKeys9678.contains(it.removePrefix(OBS_PREFIX_9689))"))
        val botSrc2 = mainSrc("engine/BotService.kt")
        assertTrue(botSrc2.contains("UnifiedPositionRegistry.cachedSnapshotAllOpen9678(System.currentTimeMillis()).size"))
        assertTrue(lpSrc.contains("if (saveBooks9690) add(BOOKS_KEY_7947)"))
        assertTrue(lpSrc.contains("if (saveEpisodes9690) add(EPISODES_KEY_8372)"))
        assertTrue(bridgeSrc.contains("BotRuntimeController.currentGeneration()"))
    }

    @Test
    fun passMemoLruAndIsolation9689() {
        val now = System.currentTimeMillis()
        val mint = "MINT_PASS_MEMO_9689"
        val ts = com.lifecyclebot.data.TokenState(mint = mint, symbol = "PM9689").apply {
            lastPrice = 0.001
            lastLiquidityUsd = 15_000.0
            lastMcap = 45_000.0
        }
        val f1 = com.lifecyclebot.engine.cortex.LanePlaybook7907.features(ts, now)
        val f2 = com.lifecyclebot.engine.cortex.LanePlaybook7907.features(ts, now)
        assertTrue("forLane9499() must isolate callers from shared cached F instance", f1 !== f2)
        assertEquals(f1.liq, f2.liq, 1e-9)

        // Material input change must invalidate passMemo9688 immediately.
        ts.lastLiquidityUsd = 35_000.0
        val f3 = com.lifecyclebot.engine.cortex.LanePlaybook7907.features(ts, now)
        assertTrue("Material liquidity change must recompute features", f3.liq > f1.liq)

        // Bounded LRU eviction above PASS_MEMO_CAP_9688 (256) must succeed without unbounded retention.
        for (i in 0..270) {
            val m = com.lifecyclebot.data.TokenState(mint = "MINT_LRU_${i}_9689", symbol = "L$i").apply {
                lastPrice = 0.001
                lastLiquidityUsd = 10_000.0 + i
            }
            com.lifecyclebot.engine.cortex.LanePlaybook7907.features(m, now)
        }
        com.lifecyclebot.engine.cortex.LanePlaybook7907.trimCachedJson9687()
    }

    @Test
    fun positionLedgerAmbiguousTxAndClose9692() {
        com.lifecyclebot.engine.truth.PositionStateLedger6454.resetForTest()
        val pid = "pos_wow_9692"
        com.lifecyclebot.engine.truth.PositionStateLedger6454.onEntry(pid)
        assertEquals(
            com.lifecyclebot.engine.truth.PositionStateLedger6454.ReserveResult.RESERVED,
            com.lifecyclebot.engine.truth.PositionStateLedger6454.reserveTerminalSell(pid, "PROFIT_LOCK_GREEN_FLOOR"),
        )
        assertEquals(
            com.lifecyclebot.engine.truth.PositionStateLedger6454.ReserveResult.REJECTED_ALREADY_CLOSING,
            com.lifecyclebot.engine.truth.PositionStateLedger6454.reserveTerminalSell(pid, "DUPLICATE_SELL"),
        )
        // Ambiguous in-flight signature must keep CLOSING reservation (never release prematurely).
        assertEquals(
            "KEPT_TX_IN_FLIGHT",
            com.lifecyclebot.engine.truth.PositionStateLedger6454.settleLiveAttempt7317(pid, txMayLand = true, "SIG_IN_FLIGHT"),
        )
        // Confirmed failed attempt releases CLOSING -> OPEN for immediate retry.
        assertEquals(
            "RELEASED",
            com.lifecyclebot.engine.truth.PositionStateLedger6454.settleLiveAttempt7317(pid, txMayLand = false, "TX_FAILED"),
        )
        assertEquals(
            com.lifecyclebot.engine.truth.PositionStateLedger6454.ReserveResult.RESERVED,
            com.lifecyclebot.engine.truth.PositionStateLedger6454.reserveTerminalSell(pid, "PROFIT_LOCK_GREEN_FLOOR"),
        )
        assertEquals(
            com.lifecyclebot.engine.truth.PositionStateLedger6454.ConfirmResult.CONFIRMED,
            com.lifecyclebot.engine.truth.PositionStateLedger6454.confirmTerminalSell(pid),
        )
        assertEquals(
            com.lifecyclebot.engine.truth.PositionStateLedger6454.ReserveResult.REJECTED_ALREADY_CLOSED,
            com.lifecyclebot.engine.truth.PositionStateLedger6454.reserveTerminalSell(pid, "POST_CLOSE_SELL"),
        )
        com.lifecyclebot.engine.truth.PositionStateLedger6454.resetForTest()
    }

    @Test
    fun modeRouterCacheAndInvalidation9695() {
        ModeRouter.trimCache9695()
        val ts = com.lifecyclebot.data.TokenState(mint = "MINT_MODE_9695", symbol = "M9695").apply {
            lastPrice = 0.002
            lastLiquidityUsd = 12_000.0
            lastMcap = 30_000.0
        }
        val c1 = ModeRouter.classify(ts)
        val c2 = ModeRouter.classify(ts)
        assertTrue("Identical inputs within 1s must hit ModeRouter.classifyMemo9695", c1 === c2)

        ts.lastLiquidityUsd = 120_000.0
        val c3 = ModeRouter.classify(ts)
        assertTrue("Material liquidity change must invalidate ModeRouter.classifyMemo9695", c1 !== c3)
        ModeRouter.trimCache9695()
    }

    @Test
    fun dumpingMomentumAndAggregateNoSetup9697() {
        val inactiveDoors: (String) -> Boolean = { false }
        // 1. DUMPING with a momentum/breakout setup must refuse even if setup record is present (only reclaim/reversal allowed).
        val dumpingBreakout = CandidateAdmission8136.decide8136(
            CandidateAdmission8136.Candidate8136(
                mint = "MINT_DUMP_MOMENTUM_9697",
                lane = "MOONSHOT",
                selectedSetup = "BREAKOUT_RUNNER",
                stage = "DUMPING",
                priceAgeMs = 1_000L,
                expectedGrossPct = 25.0,
                costPct = 4.0,
                costSizeSol = 0.05,
                nativeQualified8213 = true,
                nativeSetup8213 = "BREAKOUT_RUNNER",
                live = true,
                liveEdge8114 = "CARRIED_8538",
                setups = listOf(
                    CandidateAdmission8136.Evidence8136("SETUP", "BREAKOUT_RUNNER", 30, 28.0, 3.0, 0.25)
                ),
            ),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, dumpingBreakout.terminal)
        assertEquals("LIVE_DUMPING_UNPROVEN_9678", dumpingBreakout.reason)

        // 2. NO_SETUP with aggregate cell support only (no individual setup fired) must refuse.
        val aggregateOnlyNoSetup = CandidateAdmission8136.decide8136(
            CandidateAdmission8136.Candidate8136(
                mint = "MINT_NO_SETUP_CELL_9697",
                lane = "MOONSHOT",
                selectedSetup = null,
                stage = "NO_SETUP",
                priceAgeMs = 1_000L,
                expectedGrossPct = 25.0,
                costPct = 4.0,
                costSizeSol = 0.05,
                nativeQualified8213 = true,
                nativeSetup8213 = "MOMENTUM_PUSH",
                live = true,
                liveEdge8114 = "CARRIED_8538",
                cell = CandidateAdmission8136.Evidence8136("CELL", "MOONSHOT|MICRO", 40, 18.0, 2.0, 0.2),
            ),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, aggregateOnlyNoSetup.terminal)
        assertEquals("LIVE_NO_SETUP_UNPROVEN_9678", aggregateOnlyNoSetup.reason)

        // 3. DUMPING with a non-null reversal setup but INSUFFICIENT/UNSUPPORTED evidence (n=3) must still refuse.
        val unsupportedReversal = CandidateAdmission8136.decide8136(
            CandidateAdmission8136.Candidate8136(
                mint = "MINT_DUMP_THIN_REVERSAL_9697",
                lane = "MOONSHOT",
                selectedSetup = "RECLAIM_AFTER_WEAKNESS",
                stage = "DUMPING",
                priceAgeMs = 1_000L,
                expectedGrossPct = 25.0,
                costPct = 4.0,
                costSizeSol = 0.05,
                nativeQualified8213 = true,
                nativeSetup8213 = "RECLAIM_AFTER_WEAKNESS",
                live = true,
                liveEdge8114 = "CARRIED_8538",
                setups = listOf(
                    CandidateAdmission8136.Evidence8136("SETUP", "RECLAIM_AFTER_WEAKNESS", 3, 28.0, 3.0, 0.25)
                ),
            ),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, unsupportedReversal.terminal)
        assertEquals("LIVE_DUMPING_UNPROVEN_9678", unsupportedReversal.reason)

        // 4. NO_SETUP with a live fired early-launch setup is NOT suppressed by LIVE_NO_SETUP_UNPROVEN_9678.
        val firedEarlyLaunch = CandidateAdmission8136.decide8136(
            CandidateAdmission8136.Candidate8136(
                mint = "MINT_EARLY_LAUNCH_9697",
                lane = "MOONSHOT",
                selectedSetup = "EARLY_SUSTAINED_DEMAND",
                stage = "NO_SETUP",
                priceAgeMs = 1_000L,
                expectedGrossPct = 25.0,
                costPct = 4.0,
                costSizeSol = 0.05,
                genericScore = 80.0,   // V5.0.9698 — a lane opinion admits only over the V3 floor (8279); a missing score never clears it
                genericFloor = 15.0,
                nativeQualified8213 = true,
                nativeSetup8213 = "EARLY_SUSTAINED_DEMAND",
                live = true,
                liveEdge8114 = "CARRIED_8538",
                firedSetups8528 = setOf("EARLY_SUSTAINED_DEMAND"),
            ),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.ADMIT, firedEarlyLaunch.terminal)

        // 5. Generic-prior NO_SETUP (TINFOIL pattern: nativeQualified=false, genericScore >= genericFloor) must also refuse.
        val tinfoilNoSetup = CandidateAdmission8136.decide8136(
            CandidateAdmission8136.Candidate8136(
                mint = "TINFOIL_NO_SETUP_9697",
                lane = "MOONSHOT",
                selectedSetup = null,
                stage = "NO_SETUP",
                priceAgeMs = 1_000L,
                expectedGrossPct = 25.0,
                costPct = 4.0,
                costSizeSol = 0.05,
                genericScore = 80.0,
                genericFloor = 15.0,
                nativeQualified8213 = false,
                nativeSetup8213 = null,
                live = true,
                liveEdge8114 = "CARRIED_8538",
            ),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, tinfoilNoSetup.terminal)
        assertEquals("LIVE_NO_SETUP_UNPROVEN_9678", tinfoilNoSetup.reason)

        // 6. superseded by V5.0.9698 — R151: a cut read on the coin's own hour (RANGE / RANGE_SPARSE) always binds; only the lane
        // mandate's cut waits for its own graded record. 9697 lifted both, so a coin at its hour high was costed on the run it had made.
        val cutRange = com.lifecyclebot.engine.truth.StrategyMove8153.Move8153(
            expectedGrossPct = 3.6,
            uncutGrossPct = 25.0,
            basis = "RANGE",
            deferForHistory = false,
        )
        val unshadowedRange = com.lifecyclebot.engine.truth.NetEdge8030.unshadowMandateMove9683(
            mint = "RANGE_UNSHADOW_9697",
            lane = "MOONSHOT",
            setup = "BREAKOUT_RUNNER",
            m = cutRange,
            proofOverride9685 = com.lifecyclebot.engine.truth.SpentMove9526.Proof9527.LIVE_UNGRADED,
        )
        assertEquals(3.6, unshadowedRange.expectedGrossPct, 1e-6)
        assertEquals(3.6, com.lifecyclebot.engine.truth.NetEdge8030.unshadowMandateMove9683(
            mint = "RANGE_SPARSE_9698", lane = "MOONSHOT", setup = "BREAKOUT_RUNNER", m = cutRange.copy(basis = "RANGE_SPARSE"),
            proofOverride9685 = com.lifecyclebot.engine.truth.SpentMove9526.Proof9527.LIVE_UNGRADED,
        ).expectedGrossPct, 1e-6)

        // 7. Actual production sliding profit-floor breach reasons must get urgent retry cadence in CloseLease.
        assertTrue(com.lifecyclebot.engine.sell.CloseLease.urgentProfitCapture7965("PROFIT_LOCK_GREEN_FLOOR"))
        assertTrue(com.lifecyclebot.engine.sell.CloseLease.urgentProfitCapture7965("LIFECYCLE_GREEN_FLOOR_8363"))
        assertTrue(com.lifecyclebot.engine.sell.CloseLease.urgentProfitCapture7965("COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_1797837083668_4"))
    }
}
