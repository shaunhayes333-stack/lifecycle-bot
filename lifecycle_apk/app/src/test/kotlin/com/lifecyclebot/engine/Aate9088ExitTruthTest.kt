package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AfterExit9088
import com.lifecyclebot.engine.truth.LaneGrade9077
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9088 — a lane-tagged position the fallback meets is put back under its lane's own exit; every live sell row carries
 * the coin's hour after the sell; each lane's launches are kept by cap band on its own exit.
 */
class Aate9088ExitTruthTest {
    private val t0 = 1_800_000_000_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theHourAfterTheSell() {
        val pts = listOf(t0 - 60_000L to 9.0, t0 + 60_000L to 1.2, t0 + 600_000L to 1.8, t0 + 1_800_000L to 0.5, t0 + 3_500_000L to 1.1)
        // sold at 1.0: it went to +80 %, down to -50 %, and stood +10 % at the hour
        assertEquals(listOf("80.0", "-50.0", "10.0", "4"), AfterExit9088.columns9088(pts, t0, 1.0, t0 + 3_700_000L))
        assertEquals("the hour is not over yet", "", AfterExit9088.columns9088(pts, t0, 1.0, t0 + 1_000_000L)[2])
        assertEquals(List(4) { "" }, AfterExit9088.columns9088(null, t0, 1.0, t0))
        assertEquals("no point after the sell", List(4) { "" }, AfterExit9088.columns9088(listOf(t0 - 1L to 1.0), t0, 1.0, t0))
    }

    @Test fun capBandsOnTheLanesOwnExit() {
        val g = LaneGrade9077
        assertEquals("<10k", g.capBand9088(3_061.0)); assertEquals("10-30k", g.capBand9088(16_002.0))
        assertEquals("30-100k", g.capBand9088(50_336.0)); assertEquals("100k+", g.capBand9088(287_456.0))
        assertFalse("19 is too few", g.bandLoses9088(List(19) { -10.0 }))
        assertTrue(g.bandLoses9088(List(20) { -10.0 }))
        g.resetForTest9077()
        try {
            fun row(i: Int, mcap: Double) = "{\"t\":${t0 + i},\"horizonMs\":3600000,\"mint\":\"Cap$i${"x".repeat(30)}pump\",\"lane\":\"SHITCOIN\"," +
                "\"admitted\":true,\"cost\":3,\"net\":1,\"mcap\":$mcap,\"reason\":\"NATIVE_READY\"}"
            val stop = listOf(t0 to 1.0, t0 + 30_000L to 0.85)
            val target = listOf(t0 to 1.0, t0 + 30_000L to 1.3)
            for (i in 0 until 20) g.stamp9077(row(i, 4_000.0)) { stop.map { (t, p) -> t + i to p } }
            for (i in 20 until 32) g.stamp9077(row(i, 16_000.0)) { target.map { (t, p) -> t + i to p } }
            assertTrue(g.statusLine9077(), g.statusLine9077().contains("| cap<10k n20 -18.0") && g.statusLine9077().contains("| cap10-30k n12 +22.0"))
            val fixes = ArrayList<DiagnosisBrief8438.Fix8438>()
            g.fixes9080(fixes)
            assertTrue(fixes.any { it.text.startsWith("SHITCOIN's launches bought at cap <10k lose") })
        } finally { g.resetForTest9077() }
        assertEquals(0.0, JSONObject("{}").optDouble("x", 0.0), 0.0)
    }

    @Test fun wired() {
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("private fun adoptMoonshot9088(ts: TokenState, cfg: BotConfig) {"))
        assertTrue(bot.contains("private fun adoptShitCoin9088(ts: TokenState) {"))
        assertTrue("the lane branches still recover", bot.contains("            adoptMoonshot9088(ts, cfg)   // V5.0.9088") && bot.contains("            adoptShitCoin9088(ts)   // V5.0.9088"))
        val fb = bot.substringAfter("private fun runFallbackSafetyExit(").substringBefore("// ── Last-resort hard-floor")
        assertTrue(fb.contains("if (laneTag9088.startsWith(\"MOONSHOT\")) try { adoptMoonshot9088(ts, cfg) } catch (_: Throwable) {}"))
        assertTrue(fb.indexOf("adoptMoonshot9088") < fb.indexOf("MoonshotTraderAI.hasPosition(ts.mint)) {"))
        val j = src("engine/TradeJournal.kt")
        assertTrue(j.contains(".plus(com.lifecyclebot.engine.truth.AfterExit9088.COLUMNS_9088).joinToString(\",\")"))
        assertTrue(j.contains(".plus(exec9087(e)).plus(afterExit9088(e)).joinToString(\",\")"))
    }
}
