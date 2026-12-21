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
        assertTrue(labeler.contains("private val cachedPendingRows9678"))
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
        assertEquals("1.00e-08", MainActivity.formatPriceAxisLabel9678(0.00000000999f))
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
            nativeSetup: String = "IGNITION",
            pastPeak: String? = null,
            freshTopFading: String? = null,
            chartWait: String? = null,
        ) = CandidateAdmission8136.Candidate8136(
            mint = mint,
            lane = "MOONSHOT",
            stage = stage,
            timingBand = "EARLY",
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
        val hammy = CandidateAdmission8136.decide(
            baseLiveCandidate("HammyMint9678", stage = "DUMPING"),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, hammy.terminal)

        // 2. TA (NO_SETUP without independently validated setup)
        val ta = CandidateAdmission8136.decide(
            baseLiveCandidate("TAMint9678", stage = "NO_SETUP"),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, ta.terminal)

        // 3. LARPCHECK (Life 0.99 / pastPeak)
        val larpcheck = CandidateAdmission8136.decide(
            baseLiveCandidate("LARPCHECK9678", stage = "BASE", pastPeak = "0.99@78m"),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, larpcheck.terminal)

        // 4. BTCC (60s falling -12.6% / chartWait)
        val btcc = CandidateAdmission8136.decide(
            baseLiveCandidate("BTCC9678", stage = "BASE", chartWait = "CHART_RED_60S_9607"),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, btcc.terminal)

        // 5. DEGENSANTA (5m falling -11% / freshTopFading)
        val degensanta = CandidateAdmission8136.decide(
            baseLiveCandidate("DEGENSANTA9678", stage = "BASE", freshTopFading = "FRESH_TOP_FADING_9606"),
            doorBinds8393 = inactiveDoors,
        )
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, degensanta.terminal)

        // 6. Valid supported causal setup / early-launch must still ADMIT
        val supportedWinner = CandidateAdmission8136.decide(
            baseLiveCandidate("Winner9678", stage = "BASE", nativeSetup = "BASE_ACCUM").copy(
                selectedSetup = "BASE_ACCUM",
                firedSetups8528 = setOf("BASE_ACCUM"),
                setups = listOf(
                    CandidateAdmission8136.Evidence8136(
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
        val supportedReversal = CandidateAdmission8136.decide(
            baseLiveCandidate("Reversal9678", stage = "DUMPING", nativeSetup = "RECLAIM_REVERSAL").copy(
                selectedSetup = "RECLAIM_REVERSAL",
                firedSetups8528 = setOf("RECLAIM_REVERSAL"),
                setups = listOf(
                    CandidateAdmission8136.Evidence8136(
                        id = "RECLAIM_REVERSAL",
                        n = 25,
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
        val armLine = RunnerDoctrine8584.line8584(1.3877, keep = 0.40)
        assertEquals(15.508, (armLine - 1.0) * 100.0, 0.01)

        val raiseLine = RunnerDoctrine8584.line8584(1.4610, keep = 0.40)
        assertEquals(18.44, (raiseLine - 1.0) * 100.0, 0.01)

        // Breach below 18.44% floor (e.g. 1.18x) triggers trail exit; holding above (e.g. 1.25x) does not.
        assertTrue(RunnerDoctrine8584.trail8584(peakMult = 1.4610, nowMult = 1.1800, heldMs = 60_000L, keep = 0.40))
        assertFalse(RunnerDoctrine8584.trail8584(peakMult = 1.4610, nowMult = 1.2500, heldMs = 60_000L, keep = 0.40))

        // Large runner (+900% = 10.0x) still above its 0.40 floor (4.60x) is not capped.
        assertFalse(RunnerDoctrine8584.trail8584(peakMult = 10.0, nowMult = 6.0, heldMs = 60_000L, keep = 0.40))

        // SellAmountAuthority recognizes profit-protect exit reason for executable sell authority.
        assertTrue(com.lifecyclebot.engine.sell.SellAmountAuthority.isProfitProtectExitReason("TICK_PROFIT_LOCK_peak46_floor18_now18"))
    }
}
