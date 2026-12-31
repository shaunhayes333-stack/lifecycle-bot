package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9981 (R514) — FUSE (MOONSHOT, 5.0.9973 live, 1 Jan 3:34 AM screen): "[SELL_OPT] Stop Loss: Stop loss triggered at -7%",
 * closed -10.1 %. That -7 % was SellOptimizationAI's one learned width (lerp -6 to -10) for every coin. A live position's stop and
 * trail there are now the coin's own lines from CoinExit9452; paper keeps its own exits (R279).
 */
class Aate9981SellOptOwnLineTest {
    private val opt = File("src/main/kotlin/com/lifecyclebot/v3/scoring/SellOptimizationAI.kt").readText()
    private val exit = File("src/main/kotlin/com/lifecyclebot/engine/CoinExit9452.kt").readText()

    @Test fun aLiveStopIsTheCoinsOwnLine() {
        assertTrue(opt.contains("val stopLossPct = if (live9981) (com.lifecyclebot.engine.CoinExit9452.ownStop9981(ts) ?: Double.NEGATIVE_INFINITY)"))
        assertTrue(opt.contains("else FluidLearningAI.lerp(-6.0, -10.0)"))   // paper only
        assertTrue(exit.contains("return synchronized(st) { st.r.takeIf { it.isFinite() && it > 0.0 }?.let { -it } }"))
    }

    @Test fun aLiveTrailIsTheCoinsOwnLine() {
        assertTrue(opt.contains("val ownTrail9981 = if (live9981) com.lifecyclebot.engine.CoinExit9452.ownTrail9974(ts) else null"))
        assertTrue(opt.contains("if (live9981 && ownTrail9981 != null && currentPnlPct <= ownTrail9981) {"))
        assertTrue(opt.contains("} else if (!live9981 && pos.peakPnlPct > 20) {"))
        // the coin's own trail line at FUSE-sized numbers: peak +20 %, own R 8 → line +10.4 %
        assertTrue(kotlin.math.abs(CoinExit9452.coinTrail9974(20.0, 8.0)!! - 10.4) < 1e-9)
        assertFalse(CoinExit9452.coinTrail9974(5.0, 8.0) != null)   // no trail before the coin has shown +R
    }
}
