package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9998 (R516) — owner, 1 Jan 2027 04:39: "its all meant to be per coin and fluid as the hold developes". A held coin off
 * its curve gives back to its own line on its own 15 m bars (peak less its own R from those closes), not half its peak gain.
 */
class Aate9998HeldCoinOwnGivebackTest {
    private fun bar(o: Double, h: Double, l: Double, c: Double) = doubleArrayOf(0.0, o, h, l, c)

    @Test fun underThreeClosedBarsThereIsNoOwnLine() {
        assertNull(LifecycleHold8065.holdTrail9998(listOf(bar(1.0, 1.5, 1.0, 1.4), bar(1.4, 2.0, 1.3, 1.9)), 1.0, Double.NaN))
    }

    @Test fun theLineIsThePeakLessTheCoinsOwnSwingOnItsOwnBars() {
        // closes +40 %, +90 %, +150 %, +200 % on a 1.0 entry, high of +210 %: its moves read as shares of its own price
        val wide = listOf(bar(1.0, 1.5, 1.0, 1.4), bar(1.4, 2.0, 1.3, 1.9), bar(1.9, 2.6, 1.8, 2.5), bar(2.5, 3.1, 2.4, 3.0))
        val line = LifecycleHold8065.holdTrail9998(wide, 1.0, Double.NaN)!!
        val r = CoinExit9452.risk9832(listOf(1.4, 1.9, 2.5, 3.0).map { kotlin.math.ln(it) * 100.0 }, 0.0)
        assertEquals(CoinExit9452.coinTrail9974(210.0, r)!!, line, 1e-9)
        // the old unbanked rule would sell at +105 % (half of +210 %); the coin's own line sits where its own swing puts it
        assertTrue(line.isFinite())
        // a quiet coin moving 5 points a bar gets a line close under its peak
        val quiet = listOf(bar(1.0, 1.06, 1.0, 1.05), bar(1.05, 1.11, 1.04, 1.10), bar(1.10, 1.16, 1.09, 1.15), bar(1.15, 1.21, 1.14, 1.20))
        val q = LifecycleHold8065.holdTrail9998(quiet, 1.0, Double.NaN)!!
        assertTrue(q > 0.0 && q < 21.0)
    }

    @Test fun theShareRulesOnlyGuardACoinWithoutItsOwnLine() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/LifecycleHold8065.kt").readText()
        assertTrue(src.contains("own9998 == null && st.taken == 0 && givebackDue8080(profitPeak9465, profitNow9465, st.taken) ->"))
        assertTrue(src.contains("(own9998 == null && peakGiveback8065(profitPeak9465, profitNow9465))"))
        assertTrue(src.contains("own9998 != null && !onCurve9974(ts.mint, nowMs) && coinTrailDue9974(g, own9998) ->"))
        val bs = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val tp = bs.substringAfter("val tpPct = when {")
        assertTrue(tp.indexOf("!ts.position.isPaperPosition ->") in 0 until tp.indexOf("ts.position.isShitCoinPosition && ts.position.shitCoinTakeProfit > 0.0"))
    }
}
