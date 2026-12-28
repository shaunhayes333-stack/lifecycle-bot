package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9831 (R288, amends R100) — a green LIVE coin is sold by paper's profit exits (peak lock, peak capture, take-profit and
 * spike slices, green floor) exactly as a paper coin; its loss side stays the per-coin exit's. Without the verified net return
 * the 500 ms monitor and the sweep read the mark and peak paper reads instead of NaN.
 */
class Aate9831LiveSellsWithPapersProfitExitsTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/engine/$rel").readText()

    @Test fun profitExitsPassWhileGreenAndTheLossSideStaysHeld() {
        assertTrue(CoinExit9452.greenPass9829("PEAK_CAPTURE_TRAIL_6394_peak40_now30", 30.0))
        assertTrue(CoinExit9452.greenPass9829("SPIKE_CAPTURE_7943_T1_105PCT", 105.0))
        assertFalse("never while red", CoinExit9452.greenPass9829("PEAK_CAPTURE_TRAIL_6394_peak40_now30", -1.0))
        assertFalse("other stops stay held", CoinExit9452.greenPass9829("STRICT_SL_HARD_STOP", 5.0))
        assertFalse("time exits stay held", CoinExit9452.greenPass9829("TIME_EXIT", 5.0))
        assertFalse(CoinExit9452.greenPass9829("PEAK_CAPTURE_TRAIL_6394", Double.NaN))
    }

    @Test fun wired() {
        val ce = src("CoinExit9452.kt")
        assertTrue(ce.contains("if (greenPasses9829(ts, reason)) return null   // V5.0.9831 (R288)"))
        assertTrue(ce.contains("if (greenPasses9829(ts, reason)) return false   // V5.0.9831 (R288)"))
        val bot = src("BotService.kt")
        assertTrue(bot.contains("val profitNow9465 = profit9465?.pnlPct ?: pnlPct"))
        assertTrue(bot.contains("val peakPnlPct = profit9465?.peakPct ?: ts.position.peakGainPct"))
        assertTrue(src("SpikeCapture7943.kt").contains("try { com.lifecyclebot.engine.truth.ScalpExit8351.offer8351(ts, px, nowMs, sell) } catch (_: Throwable) {}\n                if (rungMarkAuthoritative8331(ts))"))
    }
}
