package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607 as chart
import com.lifecyclebot.engine.truth.ChartTurn9727 as turns
import com.lifecyclebot.engine.truth.TradeTape8100 as tape
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AateProbationReturnTest {
    private val t = 1_798_345_000_000L
    private val m = "ProbationReturn" + "x".repeat(24) + "pump"
    private val claims = mutableListOf<turns.Wake>()

    @Before fun start() {
        reset()
        turns.dispatchGreen = { _, w -> claims += w }
        tape.note8100(m, 1.0, 10.0, true, t - 10_000L)
        turns.refused(m, chart.EARLY_REASON_9751, t - 2_000L)
        tape.note8100(m, 1.05, 1.75, true, t - 1_000L)
    }
    @After fun reset() {
        tape.resetForTest8100()
        turns.resetForTest()
        turns.moneyCame = chart::moneyCame9751
    }
    private fun print(ms: Long): Boolean {
        tape.note8100(m, 1.1, 0.25, true, t + ms)
        return turns.onTrade(m, t + ms)
    }

    @Test fun aCancelledReturnCanRetryButAnUnrelatedWaitCannotUseItsSeat() {
        assertTrue(print(0))
        val first = claims.single()
        assertFalse(first.claimProbation(false))
        assertTrue(first.claimProbation(true))
        assertFalse(print(500))
        first.retry()
        assertTrue(print(501))
        val next = claims.last()
        assertEquals(first.key, next.key)
        assertTrue(next.claimProbation(false))
        first.unseated(t + 502)
        assertTrue(next.current())
        next.taken()
        assertFalse(print(1500))
        turns.refused(m, chart.EARLY_REASON_9751, t + 2000)
        assertTrue(print(3100))
        assertFalse(claims.last().claimProbation(false))
    }

    @Test fun aRejectedPromotionCannotUseAnAbsentRegistryRow() {
        assertTrue(print(0))
        val rejected = claims.single()
        assertTrue(rejected.claimProbation(true))
        rejected.rejectedByProbation()
        assertTrue(print(500))
        val next = claims.last()
        assertFalse(next.claimProbation(false))
        assertTrue(next.claimProbation(true))
        rejected.rejectedByProbation()
        assertTrue(next.current())
        next.taken()
        assertFalse(print(1000))
    }

    @Test fun unseatedIntakeCanRecheckARealTradeWithinTheOriginalSixAttempts() {
        repeat(turns.MAX_WAKES) { n ->
            val ms = n * 1_100L
            assertTrue(print(ms))
            val wake = claims.last()
            assertTrue(wake.claimProbation(n == 0))
            wake.unseated(t + ms)
            wake.unseated(t + ms)
            assertTrue(turns.line().contains("ofWhichUnseated=${n + 1}"))
            assertFalse(print(ms + 999))
        }
        assertFalse(print(8_000))
        assertEquals(turns.MAX_WAKES, claims.map { it.key }.distinct().size)
    }

    @Test fun staleReturnCannotRearmAfterAdmissionOrReplaceAnotherRefusal() {
        assertTrue(print(0))
        val first = claims.single()
        assertTrue(first.claimProbation(true))
        turns.admitted(m)
        first.unseated(t + 1)
        first.retry()
        assertFalse(print(1500))
        turns.refused(m, chart.EARLY_REASON_9751, t + 2_000)
        assertTrue(print(3500))
        val pending = claims.last()
        assertTrue(pending.claimProbation(true))
        turns.refused(m, chart.RED_REASON_9607, t + 4_000)
        pending.unseated(t + 4_001)
        assertFalse(turns.onTrade(m, t + 6_000) { _, _ -> false })
    }

    @Test fun aDisplacedLaunchCanRequestAnotherSeatOnlyWithItsOwnCurrentReturn() {
        assertTrue(print(0))
        val wake = claims.single()
        fun eligible(mint: String, hasRow: Boolean = false) =
            IntakeFirstSight8317.needsRuntimeHydration(false, false, false, hasRow, wake.ownsReturn(mint))
        assertFalse(eligible(m))
        assertTrue(wake.claimProbation(true))
        assertTrue(eligible(m))
        assertFalse(eligible(m + "other"))
        assertFalse(eligible(m, true))
        wake.retry()
        assertFalse(eligible(m))
        assertTrue(print(500))
        val second = claims.last()
        assertTrue(second.claimProbation(false))
        assertFalse(eligible(m))
        assertTrue(second.ownsReturn(m))
        second.rejectedByProbation()
        assertFalse(second.ownsReturn(m))
    }

    @Test fun offListReturnUsesTheExistingGuardedWorker() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val callback = source.substringAfter("ChartTurn9727.dispatchGreen =").substringBefore("// V5.0.8957")
        assertFalse(callback.contains("wake.taken()"))
        assertTrue(callback.contains("wake.claimProbation("))
        assertTrue(callback.contains("onceKey8945 = wake.key, chartWake = wake"))
        assertTrue(callback.contains("invokeOnCompletion { if (!handedToPromotion.get()) wake.retry() }"))
        val intake = source.substringAfter("private fun promoteHotLaunchNow7921(").substringBefore("private fun catastrophicConfirmed7927(")
        assertTrue(intake.contains("RuntimeModeAuthority.isLive() && chartWake.current()"))
        assertTrue(intake.contains("chartWake.unseated("))
        assertTrue(intake.substringAfter("fastLaneEvaluate7277(mint, cfg, source8945").contains("chartWake = chartWake"))
        assertTrue(intake.substringAfter("if (!handedToFastLane9321)").contains("chartWake?.retry()"))
    }
}
