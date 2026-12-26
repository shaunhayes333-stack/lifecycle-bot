package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartTurn9727
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

class AateChartTurnReservationTest {
    private val gate = ChartTurn9727
    private val t = 1_797_817_400_000L
    private val reason = "CHART_NOT_GREEN_9607_SAME_RUN_LATE_9744"
    private val mint = "waiting"
    private val green = { _: String, _: Long -> true }

    @Before fun setup() { gate.resetForTest(); gate.refused(mint, reason, t) }
    @After fun cleanup() = gate.resetForTest()

    @Test fun missingThrownAndDeclinedDispatchesKeepTheOriginalRefusalAndBudget() {
        assertFalse(gate.onTrade(mint, t + 1000L, green))
        gate.dispatchGreen = { _, _ -> error("dispatch rejected") }
        assertFalse(gate.onTrade(mint, t + 2000L, green))
        val keys = mutableSetOf<String>()
        gate.dispatchGreen = { _, w -> keys += w.key; w.retry() }
        repeat(8) { assertFalse(gate.onTrade(mint, t + 3000L + it * 500L, green)) }
        assertTrue(gate.line().contains("wokenOnGreen=0 capped=0"))
        gate.dispatchGreen = { _, w -> keys += w.key; w.taken() }
        assertFalse(gate.onTrade(mint, t + 6999L, green))
        assertTrue(gate.onTrade(mint, t + 7000L, green))
        assertEquals(1, keys.size)
        assertFalse(gate.onTrade(mint, t + 8000L, green))
        assertTrue(gate.line().contains("wokenOnGreen=1 capped=0"))
    }

    @Test fun asyncNoSlotRetriesButStaleCompletionCannotReleaseTheNextReservation() {
        val claims = mutableListOf<ChartTurn9727.Wake>()
        gate.dispatchGreen = { _, w -> claims += w }
        assertTrue(gate.onTrade(mint, t + 1000L, green))
        assertFalse(gate.onTrade(mint, t + 2000L, green))
        claims[0].retry()
        assertTrue(gate.onTrade(mint, t + 3000L, green))
        claims[0].taken()
        claims[0].retry()
        assertTrue(claims[1].current())
        claims[1].taken()
        claims[1].retry()
        assertFalse(gate.onTrade(mint, t + 4000L, green))
        assertEquals(2, claims.size)
        assertTrue(gate.line().contains("wokenOnGreen=1 capped=0"))
    }

    @Test fun aRefusalInsideThePassSurvivesButAdmissionOrExpiryNeverResurrectsAWait() {
        val claims = mutableListOf<ChartTurn9727.Wake>()
        gate.dispatchGreen = { _, w -> claims += w }
        assertTrue(gate.onTrade(mint, t + 1000L, green))
        gate.refused(mint, reason, t + 2000L)
        assertFalse(gate.onTrade(mint, t + 3000L, green))
        claims[0].taken()
        assertTrue(gate.onTrade(mint, t + 4000L, green))
        assertNotEquals(claims[0].key, claims[1].key)
        gate.admitted(mint)
        assertFalse(claims[1].current())
        claims[1].retry()
        assertFalse(gate.onTrade(mint, t + 5000L, green))
        gate.refused(mint, reason, t + 6000L)
        assertTrue(gate.onTrade(mint, t + 7000L, green))
        claims[2].retry()
        assertFalse(gate.onTrade(mint, t + 6001L + ChartTurn9727.WINDOW_MS, green))
    }

    @Test fun historyCompletionHasItsOwnKeyAndDoesNotSpendAGreenWake() {
        val history = mutableListOf<String>()
        gate.rerun = { m, key -> if (m == mint) history.add(key) }
        gate.rerun?.invoke(mint, "$mint|9746")
        assertEquals(listOf("$mint|9746"), history)
        assertFalse(gate.onTrade(mint, t + 1000L, green))
        gate.dispatchGreen = { _, wake -> wake.taken() }
        assertTrue(gate.onTrade(mint, t + 1001L, green))
        assertTrue(gate.line().contains("wokenOnGreen=1"))
        assertEquals(1, history.size)
    }

    @Test fun alreadyGreenButStillRefusedDoesNotExhaustTheWakeForReturningBuyers() {
        val cd = ChartDirection9607
        // 9frRyB's buy/sell totals and a two-buy tape, each followed by synthetic
        // green prints. The seventh print is the first to clear demand.
        try {
            for (thin in listOf(false, true)) {
                val m = if (thin) "thin" else "sellers"
                val blocked = if (thin) cd.NO_BUYERS_REASON_9735 else cd.SELLERS_REASON_9735
                TradeTape8100.note8100(m, 3.4, 8.0, true, t - 50_000L)
                TradeTape8100.note8100(m, 3.5, 7.6, true, t - 40_000L)
                if (!thin) TradeTape8100.note8100(m, 3.6, 7.0, true, t - 30_000L)
                TradeTape8100.note8100(m, 3.65, if (thin) 0.01 else 23.8, false, t - 20_000L)
                gate.refused(m, "CANDIDATE_ADMISSION_8136_$blocked", t)
                val keys = mutableListOf<String>()
                var at = t
                gate.dispatchGreen = { token, wake ->
                    keys += wake.key
                    val reasonNow = TradeTape8100.onTape9737(token) {
                        cd.demandWait(cd.waveOf9735(it, at, cd.LAUNCH_FLOW_MS_9735, Double.NaN))
                    }
                    if (reasonNow != null) gate.refused(token, reasonNow, at)
                    wake.taken()
                }
                repeat(6) { i ->
                    at += 1_000L
                    TradeTape8100.note8100(m, 3.70 + i * 0.01, 0.10, !thin, at)
                    assertTrue(cd.turnedOnTape9727(m, at))
                    gate.onTrade(m, at)
                }
                at += 1_000L
                TradeTape8100.note8100(m, 3.76, 2.0, true, at)
                assertTrue("the genuine recovery must still dispatch", gate.onTrade(m, at))
                assertEquals(listOf("$m|9727|$t|1"), keys)
                assertFalse(gate.onTrade(m, at + 1_000L))
            }
        } finally { TradeTape8100.resetForTest8100() }
    }

    @Test fun eitherAgeWindowCanWakeAndUnrelatedRefusalsStillOnlyNeedGreen() {
        try {
            gate.dispatchGreen = { _, wake -> wake.taken() }
            for (launch in listOf(true, false)) {
                val m = if (launch) "launch" else "older"
                gate.refused(m, ChartDirection9607.SELLERS_REASON_9735, t)
                TradeTape8100.note8100(m, 1.0, 10.0, !launch, t - 100_000L)
                repeat(3) { TradeTape8100.note8100(m, 1.05, 1.0, true, t - 5_000L + it) }
                TradeTape8100.note8100(m, 1.1, if (launch) 1.0 else 4.0, false, t + 1_000L)
                assertTrue(m, gate.onTrade(m, t + 1_000L))
            }
            gate.refused(mint, ChartDirection9607.NO_BUYERS_REASON_9735, t)
            assertFalse(gate.onTrade(mint, t + 1_000L, green))
            gate.refused(mint, ChartDirection9607.RED_REASON_9607, t + 1_500L)
            assertTrue(gate.onTrade(mint, t + 2_500L, green))
        } finally { TradeTape8100.resetForTest8100() }
    }

    @Test fun dispatcherReleasesOnCancellationAndConsumesARetainedReplayOnlyOnce() {
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val fast = bot.substringAfter("private fun fastLaneEvaluate7277(").substringBefore("private fun sealedEntryScore7688(")
        assertTrue(bot.contains("chartWake = wake, evidenceCurrent9645 = { BotRuntimeController.isLiveGeneration(streamGeneration) && RuntimeModeAuthority.isLive() }"))
        assertTrue(fast.substringAfter("fun abandoned9645()").substringBefore("}").contains("chartWake?.retry()"))
        assertTrue(fast.contains("chartWake != null) ::abandoned9645"))
        assertTrue(fast.contains("chartWake?.current() == false"))
        val seed = fast.indexOf("seedPriceFromTape9217(mint)")
        val config = fast.indexOf("val liveCfg = cycleCfg8779(cfg)")
        val check = fast.indexOf("liveCfg.paperMode || !kotlinx.coroutines.currentCoroutineContext().isActive || !valid9054()")
        val pass = fast.indexOf("processTokenCycleTraced8869(mint, liveCfg, wallet")
        assertTrue(seed >= 0 && seed < config && config < check && check < pass)
        val taken = fast.indexOf("chartWake?.taken()")
        assertTrue(pass >= 0 && taken > pass && taken < fast.indexOf("if (!completed9302) return@launch"))
        assertTrue(fast.indexOf("chartWake?.retry()", taken) > taken)
    }
}
