package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9633ProfitLockFallbackTest {
    @Test fun aPositionThatPeakedAt93IsLockedWithoutTheVerifiedView() {
        // Frdrpr: peak +93 %, banked -51 %. The floor arms at 65 % of the peak gain (V5.0.9742; was 40 %) = +60.45 %.
        val c = GreenFloor8363.fallbackComparison9633(1.0, 1.30, 2_000L, 93.0, 6.0)!!
        assertEquals(60.45, c.floorPct, 1e-9)
        assertEquals(30.0, c.currentPct, 1e-9)
        assertTrue("at +30 % it sells, it does not ride to -51 %", c.currentPct <= c.floorPct)
    }

    @Test fun noFreshMarkOrNoPeakArmsNothing() {
        assertNull(GreenFloor8363.fallbackComparison9633(1.0, 1.3, 20_000L, 93.0, 6.0))
        assertNull(GreenFloor8363.fallbackComparison9633(0.0, 1.3, 1_000L, 93.0, 6.0))
        assertNull(GreenFloor8363.fallbackComparison9633(1.0, 1.3, 1_000L, Double.NaN, 6.0))
        assertNull(GreenFloor8363.fallbackComparison9633(1.0, 1.3, 1_000L, 0.0, 6.0))
    }

    @Test fun theSellCheckFallsBackAndHoldLayersStillRelease() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/Exits8363.kt").readText()
        assertTrue(s.contains("val c = comparisonFor9465(ts) ?: priceFallback9633(ts) ?: return false"))
        assertTrue("hold layers keep 9465's unknown-releases rule", s.contains("PositionDisplayTruth8078.profitReturn9465(ts) ?: return null"))
    }
}
