package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.ChartTurn9727
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/** A native defer earns another evaluation, never a buy. Paths between exported checkpoints are synthetic. */
class AateNativePressureWakeTest {
    private val t = 1_798_266_688_000L
    private val wake = ChartTurn9727
    private val cd = ChartDirection9607
    private val tape = TradeTape8100
    private val calls = mutableListOf<String>()
    private val missing = LaneInputTruth8236.Inputs8236(true, true, false, true, true)
    private val deferred = LaneInputTruth8236.eligibleOnUnobserved8535("MOONSHOT", missing, true)!!
    private fun tick(m: String, ms: Long, px: Double, sol: Double = 1.0, buy: Boolean = true) =
        tape.note8100(m, px, sol, buy, t + ms)

    @Before fun setup() {
        wake.resetForTest()
        tape.resetForTest8100()
        wake.dispatchGreen = { m, w -> calls.add(m); w.taken() }
    }
    @After fun cleanup() { wake.resetForTest(); tape.resetForTest8100() }

    @Test fun c2mxecPressureTurnCanAskOnceWithoutOverridingTheTop() {
        val m = "C2mxec-shape"
        // The exported MOONSHOT deferral and 14s vs 30s totals. No assumption
        // about which individual historical prints the lane had received.
        wake.refused(m, deferred, t + 14_106L)
        repeat(14) { tick(m, it * 500L, 1.0, 2.89 / 14) }
        repeat(13) { tick(m, 8_000L + it * 500, 1.01, 5.28 / 13, false) }
        tick(m, 16_000L, 1.04, 5.08 / 28)
        assertTrue(cd.turnedOnTape9727(m, t + 16_000L))
        assertFalse(wake.onTrade(m, t + 16_000L))
        repeat(8) { tick(m, 17_000L + it, 1.05, 2.29 / 8, false) }
        repeat(27) { tick(m, 20_000L + it, 1.13, 5.08 / 28) }
        assertTrue(wake.onTrade(m, t + 30_000L))
        assertFalse(wake.onTrade(m, t + 31_000L))
        assertEquals(listOf(m), calls)
        val wave = tape.onTape9737(m) { cd.waveOf9735(it, t + 30_000L, cd.LAUNCH_FLOW_MS_9735, Double.NaN) }!!
        assertEquals(42, wave.buys)
        assertEquals(cd.TOP_REASON_9735, cd.waveWait9735(wave, Double.NaN))
    }

    @Test fun sixthSizedTradeReplacesMissingPressureButQuotesAndOtherCoinsDoNot() {
        val m = "deferred"
        wake.refused(m, deferred, t)
        repeat(5) { tick(m, it * 1_000L, 1.0 + it * 0.01) }
        tick(m, 4_500L, 1.05, 0.0)
        tape.notePrice8169(m, 1.07, "pumpportal", t + 5_000L)
        repeat(6) { tick("other", it * 1_000L, 1.1) }
        assertTrue(cd.turnedOnTape9727(m, t + 5_000L))
        assertFalse(wake.onTrade(m, t + 5_000L))
        tick(m, 5_001L, 1.08)
        var attempted = false
        wake.dispatchGreen = { _, w -> attempted = true; w.retry() }
        assertFalse(wake.onTrade(m, t + 5_001L))
        assertTrue(attempted)
        wake.dispatchGreen = { _, w -> calls.add(w.key); w.taken() }
        assertTrue(wake.onTrade(m, t + 5_501L))
        assertEquals(listOf("$m|9727|$t|1"), calls)
    }

    @Test fun oldOrDifferentDeferralsCannotWakeOrNarrowAnExistingChartTurn() {
        for (why in listOf("SAFETY_REFUSED_8136", "NATIVE_SCORE", "NATIVE_ELIGIBLE_ON_UNOBSERVE",
            LaneInputTruth8236.eligibleOnUnobserved8535("DIP_HUNTER", missing.copy(buyPressure = true), false)))
            assertFalse(wake.answerable(why))
        wake.refused("stale", deferred, t)
        repeat(6) { tick("stale", 295_000L + it * 1_000L, 1.0 + it * 0.02) }
        assertFalse(wake.onTrade("stale", t + 300_001L))
        wake.refused("chart", cd.RED_REASON_9607, t)
        wake.refused("chart", deferred, t + 100L)
        repeat(3) { tick("chart", it * 2_000L, 1.0 + it * 0.02) }
        assertTrue(wake.onTrade("chart", t + 4_000L))
        assertEquals(listOf("chart"), calls)
    }

    @Test fun onlyRealLiveNativeDeferralsReachTheExistingTurnDispatcher() {
        val bridge = File("src/main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt").readText()
        val loop = bridge.substringAfter("val defer8535 = LaneInputTruth8236.eligibleOnUnobserved8535").substringBefore("InputLanded9411.noteOpinions9411")
        assertTrue(loop.contains("eligible = false, reason = defer8535"))
        assertTrue(loop.contains("!paper && !shadow && !cryptoDesk8549"))
        assertTrue(loop.contains("!ts.safety.isBlocked && ts.safety.tier != SafetyTier.HARD_BLOCK"))
        assertTrue(loop.contains("!ts.position.isOpen && RuntimeModeAuthority.isLive()"))
        assertTrue(loop.contains("ChartTurn9727.refused(ts.mint, defer8535, now)"))
        assertTrue(bridge.contains("!cached9638.pressureLanded(now)"))
    }
}
