package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartTurn9727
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
