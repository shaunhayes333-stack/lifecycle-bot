package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9271 — the lanes' liquidity floors start from the bot's own graded history (20 Nov - 5 Dec research rows on real paths). */
class Aate9271SeededFloorsTest {
    private fun seed(k: String) = PerCoinTruth9256.SEEDS_9271.getValue(k).let { EdgeTruth9248.Side9248(it.first, it.second, it.third) }
    private val admitted = EdgeTruth9248.Side9248().also { s -> repeat(105) { i -> s.add(-4.2 + if (i % 2 == 0) 20.0 else -20.0) } }

    @Test fun theSeedsAreTheMeasuredRecords() {
        assertEquals(16.58, seed("NATIVE_LANE_LIQ_BELOW_FLOOR@EXPRESS").mean(), 0.01)
        assertEquals(5.09, seed("NATIVE_LANE_LIQ_BELOW_FLOOR@MOONSHOT").mean(), 0.01)
        assertEquals(9.34, seed("NATIVE_LANE_LIQ_BELOW_FLOOR@SHITCOIN").mean(), 0.01)
        assertEquals(99L, seed("NATIVE_LANE_LIQ_BELOW_FLOOR@EXPRESS").n)
    }

    @Test fun theSeededFloorsStandAsideFromTheFirstRefusal() {
        for (k in listOf("NATIVE_LANE_LIQ_BELOW_FLOOR@EXPRESS", "NATIVE_LANE_LIQ_BELOW_FLOOR@MOONSHOT", "NATIVE_LANE_LIQ_BELOW_FLOOR@SHITCOIN"))
            assertTrue(k, PerCoinTruth9256.fluidAsidePure9270(seed(k), admitted, 50L))
        assertFalse("MOONSHOT's cap floor, n21: keeps its authority",
            PerCoinTruth9256.fluidAsidePure9270(seed("NATIVE_MCAP_TOO_LOW@MOONSHOT"), admitted, 50L))
    }

    @Test fun wired() {
        val t = File("src/main/kotlin/com/lifecyclebot/engine/truth/PerCoinTruth9256.kt").readText()
        // superseded by V5.0.9308: preserve historical seeds with their legacy path basis, outside current completion totals.
        assertTrue(t.contains("if (legacySides9308[k] == null) { legacySides9308[k] = EdgeTruth9248.Side9248(v.first, v.second, v.third); seeded9271.add(k) }"))
        assertTrue(t.contains("PerCoinPathStore9308.decode(text)"))
        assertFalse(t.contains("if (sides[k] == null) { sides[k] = EdgeTruth9248.Side9248(v.first, v.second, v.third); seeded9271.add(k) }"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 377. The floors start from the data we have (9271)"))
    }
}
