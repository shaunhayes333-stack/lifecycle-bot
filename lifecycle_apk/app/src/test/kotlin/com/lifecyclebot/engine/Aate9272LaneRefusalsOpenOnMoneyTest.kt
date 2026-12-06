package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9272 — owner, 5 Dec 13:10: "bluechip quality and manipulated never see coins to grade neither are multiple other lanes".
 * Every adaptable lane refusal follows its own per-coin record, seeded from 20 Nov - 5 Dec, and opens only on money.
 */
class Aate9272LaneRefusalsOpenOnMoneyTest {
    private fun seed(k: String) = PerCoinTruth9256.SEEDS_9272.getValue(k).let { EdgeTruth9248.Side9248(it.first, it.second, it.third) }
    private val admitted = EdgeTruth9248.Side9248().also { s -> repeat(105) { i -> s.add(-4.2 + if (i % 2 == 0) 20.0 else -20.0) } }

    @Test fun onlyTheRefusalsWhoseCoinsMadeMoneyOpen() {
        for (k in listOf("NATIVE_LANE_LIQ_BELOW_FLOOR@EXPRESS", "NATIVE_LANE_LIQ_BELOW_FLOOR@MOONSHOT", "NATIVE_LANE_LIQ_BELOW_FLOOR@SHITCOIN",
                "NATIVE_LANE_LIQ_BELOW_FLOOR@MANIPULATED", "NATIVE_MCAP_TOO_LOW@MANIPULATED", "NATIVE_NATIVE_AGE_BELOW_MIN@CYCLIC",
                "NATIVE_NO_CONTINUATION@EXPRESS"))
            assertTrue(k, PerCoinTruth9256.moneyAsidePure9272(seed(k), admitted, 50L))
        for (k in listOf("NATIVE_MCAP_TOO_LOW@BLUECHIP", "NATIVE_MCAP_TOO_LOW@QUALITY", "NATIVE_LANE_LIQ_BAND_PROVEN@QUALITY",
                "NATIVE_CORE_OWN_ENSEMBLE_BELOW@CORE", "NATIVE_NEAR_HIGH@MOONSHOT", "NATIVE_SCORE@MOONSHOT", "NATIVE_TREASURY_LIQ_FLOOR@CASHGEN"))
            assertFalse("$k: its refused coins lost money", PerCoinTruth9256.moneyAsidePure9272(seed(k), admitted, 50L))
    }

    @Test fun onlyAdaptableRefusalsAreGraded() {
        assertEquals("NATIVE_MCAP_TOO_LOW@BLUECHIP", PerCoinTruth9256.nativeKey9272("MCAP_TOO_LOW", "bluechip"))
        assertEquals("NATIVE_NO_CONTINUATION@EXPRESS", PerCoinTruth9256.nativeKey9272("NO_CONTINUATION", "EXPRESS"))
        assertNull("lane scope", PerCoinTruth9256.nativeKey9272("NO_KNOWN_MANIPULATION_EVIDENCE", "MANIPULATED"))
        assertNull("safety", PerCoinTruth9256.nativeKey9272("SELLABILITY_REJECT", "CYCLIC"))
        assertNull("data", PerCoinTruth9256.nativeKey9272("LANE_LIQ_UNHYDRATED_DEFER", "MOONSHOT"))
        assertNull(PerCoinTruth9256.nativeKey9272(null, "MOONSHOT"))
    }

    @Test fun wired() {
        val t = File("src/main/kotlin/com/lifecyclebot/engine/truth/PerCoinTruth9256.kt").readText()
        assertTrue(t.contains("return holderBindsForMint9286(band, mint, nowMs)"))
        // 9308 preserves the historical lane-design seeds as legacy evidence;
        // corrected completed-path authority is loaded from its separate basis.
        assertTrue(t.contains("SEEDS_9274.forEach { (k, v) ->"))
        assertTrue(t.contains("legacySides9308[k] = EdgeTruth9248.Side9248(v.first, v.second, v.third)"))
        assertTrue(t.contains("PerCoinPathStore9308.decode(text)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 378. Every lane refusal follows its record and opens only on money (9272)"))
    }
}
