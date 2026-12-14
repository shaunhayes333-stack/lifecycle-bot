package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeardClock9075
import com.lifecyclebot.engine.truth.LaunchPrints8942
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9079 — discovery on activity: a launch is read at its 3rd live print inside 30 s (an unwatched one through the
 * protected intake), the program tape's CreateEvent is a witnessed birth, and a coin still undecided 5 s after it was
 * heard is run through the pipeline once more.
 */
class Aate9079DiscoveryTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val pump = "9079EarLyLaunch111111111111111111111111pump"

    @Test fun theThirdPrintInsideThirtySecondsIsRead() {
        LaunchPrints8942.resetForTest8942()
        try {
            val calls = ArrayList<Int>()
            LaunchPrints8942.listener8942 = { _, n -> calls += n }
            for (i in 0 until 3) LaunchPrints8942.onPrint8942(pump, 1_000_000L + i * 10_000L)
            assertEquals(listOf(3), calls)
            assertTrue(LaunchPrints8942.early9079(3, 0L, 30_000L))
            assertFalse("past 30 s it waits for the 20th", LaunchPrints8942.early9079(3, 0L, 30_001L))
            assertFalse(LaunchPrints8942.early9079(4, 0L, 1_000L))
            // the budget: at most EARLY_PER_MIN_9079 a minute
            calls.clear()
            for (k in 0 until LaunchPrints8942.EARLY_PER_MIN_9079 + 5)
                for (i in 0 until 3) LaunchPrints8942.onPrint8942("B${k.toString().padStart(38, '0')}pump", 2_000_000L + i)
            assertEquals(LaunchPrints8942.EARLY_PER_MIN_9079 - 1, calls.size)
            assertTrue(LaunchPrints8942.statusLine8942().contains("overBudget=6"))
        } finally { LaunchPrints8942.resetForTest8942() }
    }

    @Test fun anUndecidedCoinIsNudgedOnce() {
        val c = HeardClock9075
        c.resetForTest9075()
        try {
            val nudged = ArrayList<String>()
            val t0 = 1_800_000_000_000L
            c.nudge9079 = {
                nudged += it.mint
                c.decided9075(it.mint, t0 + 1_000L, t0)
                it.finish9321(true)
            }
            val m = "Nudge${"0".repeat(34)}"
            c.heard9075(m, t0, "CREATE")
            c.sweep9075(t0 + 999L, force = true)
            assertTrue("one second of grace", nudged.isEmpty())
            c.sweep9075(t0 + 1_000L, force = true)
            assertEquals("retry starts inside the 5 s deadline", listOf(m), nudged)
            c.sweep9075(t0 + 12_000L, force = true)
            assertEquals("once", listOf(m), nudged)
            assertTrue(c.nudgeDue9079(5_000L) && !c.nudgeDue9079(31_000L))
        } finally { c.resetForTest9075() }
    }

    @Test fun wired() {
        // Superseded by V5.0.9465: the two-argument pin lost the decoded source clock at delivery.
        // Keep the original test identity and require both receipt time and the real event timestamp.
        assertTrue(src("network/HeliusCurveTape8354.kt").contains("AdmissionBirth8144.noteCreateFrame8144(ev.mint, nowMs, ev.timestampSec)"))
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("HeardClock9075.nudge9079 = { claim -> dispatchHeardNudge9321(claim, cfg, streamGeneration) }"))
        assertTrue(bot.contains("fastLaneEvaluate7277(mint, cfg, \"HEARD_NUDGE_9079\", onceKey = \"\$mint|9079\","))
        assertTrue(bot.contains("HeardNudgeDispatch9321(claim, generation, RuntimeModeAuthority.isPaper())"))
        assertTrue(bot.contains("heardNudge9321 = dispatch"))
        assertTrue(bot.contains("onFinished = { heardNudge9321?.finish9321(it); curveAnswer9327?.finish(it) }"))
        assertFalse("a data-deferred launch must retain its 40th/80th-print intake retry",
            bot.contains("if (n != 20 && n != com.lifecyclebot.engine.truth.LaunchPrints8942.EARLY_N_9079) return@listener8942"))
    }
}
