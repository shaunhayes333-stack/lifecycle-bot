package com.lifecyclebot.engine

import com.lifecyclebot.v3.scoring.FluidLearningAI
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9175 — a runner-lane position admitted on an edge forecast under +16 % exits by the sliding lock (the bank, 2 Dec:
 * +5.6 to +7.5 per trade over the doctrine on every meme lane, both halves, at the lock's lower bound); at or over it the
 * doctrine keeps the tail.
 */
class Aate9175ExitStyleTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val low = "LowForecastMint9175aaaaaaaaaaaaaaaaaaaaaaapump"
    private val high = "HighForecastMint9175aaaaaaaaaaaaaaaaaaaaaapump"

    @Before fun reset() { ExitStyle9175.resetForTests9175() }
    @After fun clean() { ExitStyle9175.resetForTests9175() }

    @Test fun theStyleFollowsTheEntryForecast() {
        assertEquals("SLIDE", ExitStyle9175.styleOf9175("MOONSHOT", 8.0))
        assertEquals("RUNNER", ExitStyle9175.styleOf9175("MOONSHOT", 16.0))
        assertEquals("RUNNER", ExitStyle9175.styleOf9175("EXPRESS", Double.NaN))
        assertEquals("LANE", ExitStyle9175.styleOf9175("QUALITY", 3.0))
        ExitStyle9175.noteAdmit9175(low, "SHITCOIN", 4.0, 1_000L)
        ExitStyle9175.noteAdmit9175(high, "SHITCOIN", 31.0, 1_000L)
        assertTrue(ExitStyle9175.slides9175(low))
        assertFalse(ExitStyle9175.slides9175(high))
        assertFalse("never admitted: today's contract", ExitStyle9175.slides9175("unknown"))
        // the buy freezes the style: a later admission on a higher forecast does not change the open position
        ExitStyle9175.lockAtBuy9175(low, 2_000L)
        ExitStyle9175.noteAdmit9175(low, "SHITCOIN", 40.0, 3_000L)
        assertTrue(ExitStyle9175.slides9175(low))
        assertTrue(ExitStyle9175.statusLine9175().contains("SLIDE=1"))
    }

    @Test fun aSlidingPositionKeepsTheFluidFloorItself() {
        // +40 % peak on a runner lane: the runner floor is +26 % (V5.0.9742; was +16 %); the sliding lock keeps ~+32 %
        val clamped = FluidLearningAI.fluidProfitFloor(40.0, holdSeconds = 600.0, lane = "MOONSHOT")
        val own = FluidLearningAI.fluidProfitFloor(40.0, 50.0, 600.0, "MOONSHOT", unclamped9175 = true)
        assertEquals(26.0, clamped, 0.5)
        assertTrue("sliding lock: $own", own > 28.0)
        assertEquals(clamped, ExitStyle9175.floor9175(high, clamped, 40.0, 600.0, "MOONSHOT"), 1e-9)
        ExitStyle9175.noteAdmit9175(low, "MOONSHOT", 3.0, 1_000L)
        assertEquals(own, ExitStyle9175.floor9175(low, clamped, 40.0, 600.0, "MOONSHOT"), 1e-9)
    }

    @Test fun everyRunnerOnlyExitReadAsksTheStyle() {
        assertTrue(src("engine/RunnerTrail8419.kt").contains("!ExitStyle9175.slides9175(ts.mint)   // V5.0.9175"))
        assertFalse(src("engine/RunnerTrail8419.kt").contains("LaneExitGrade8888.provenSliding9169"))
        assertTrue(src("engine/RunnerTrail8419.kt").contains("val floor = exitLevelPct8419(peakPct, Double.NaN)"))
        assertTrue(src("engine/LiveProfitLock9499.kt").contains("val sliding = newPositiveMark && ExitStyle9175.slidesLive9499("))
        assertTrue(src("engine/RunnerDoctrine8584.kt").contains("if (ExitStyle9175.slides9175(ts.mint)) \"\" else entryLane8630(ts)"))
        val ex = src("engine/Executor.kt"); val bs = src("engine/BotService.kt")
        assertEquals(3, Regex("profitTakingOwned8630\\(RunnerDoctrine8584\\.doctrineLane9175\\(ts\\)\\)").findAll(ex).count())
        assertFalse(ex.contains("profitTakingOwned8630(RunnerDoctrine8584.entryLane8630(ts))"))
        assertFalse(bs.contains("profitTakingOwned8630(RunnerDoctrine8584.entryLane8630(ts))"))
        assertEquals(3, Regex("deferGiveBackLock\\([^)]*\\) && !ExitStyle9175\\.slides9175\\(ts\\.mint\\)").findAll(bs).count())
        assertTrue(ex.contains("deferGiveBackLock(ts.position.tradingMode, peakPnlPct) && !ExitStyle9175.slides9175(ts.mint)"))
        assertTrue(ex.contains("!ExitStyle9175.slides9175(ts.mint) &&   // V5.0.9175 — a sliding position keeps no moonbag"))
        assertTrue(bs.contains("ExitStyle9175.floor9175(ts.mint, com.lifecyclebot.v3.scoring.FluidLearningAI.fluidProfitFloor("))
        assertTrue(src("engine/LifecycleStrategy.kt").contains("ExitStyle9175.floor9175(ts.mint, com.lifecyclebot.v3.scoring.FluidLearningAI.fluidProfitFloor("))
        for ((f, lane) in listOf("MoonshotTraderAI" to "MOONSHOT", "ShitCoinTraderAI" to "SHITCOIN", "ShitCoinExpress" to "EXPRESS", "ManipulatedTraderAI" to "MANIPULATED"))
            assertTrue(f, src("v3/scoring/$f.kt").contains("ExitStyle9175.floor9175(mint, ") && src("v3/scoring/$f.kt").contains("lane = \"$lane\"), "))
        assertTrue(src("engine/truth/CandidateAdmission8136.kt").contains("ExitStyle9175.noteAdmit9175(ts.mint, candidate.lane, candidate.edge8537?.predPct ?: Double.NaN, nowMs)"))
        assertTrue(src("engine/truth/EntryReceipt8500.kt").contains("ExitStyle9175.lockAtBuy9175(ts.mint, System.currentTimeMillis())"))
        assertTrue(src("engine/truth/LaneExitGrade8888.kt").contains("lane, unclamped9175 = true)"))
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("ExitStyle9175.statusLine9175()"))
    }
}
