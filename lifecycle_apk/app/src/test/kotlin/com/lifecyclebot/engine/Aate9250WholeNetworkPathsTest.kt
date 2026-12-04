package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.VenueTruth9250
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9250 — owner, 4 Dec 18:06: "its meant to be the entire solana network". Coins outside a launch hour had only sampled
 * marks; their first decision is noted and the pool's own 5-minute candles for the next 24 h are filed and exported, so the
 * winners study runs over every venue and market cap.
 */
class Aate9250WholeNetworkPathsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val mint = "So11111111111111111111111111111111111111112"

    @Test fun theFiledRowIsTheCoinsOwnCandles() {
        val at = 1_800_000_000_000L
        val p = VenueTruth9250.Pending9250(mint, "MOONSHOT", false, at, 0.001, 250_000.0, 40_000.0, 3.0, "pool")
        val candles = (-10..20).map { i -> doubleArrayOf((at + i * 300_000L).toDouble(), 1.0, 1.5 + i, 0.9, 1.2, 1234.4) } +
            listOf(doubleArrayOf((at + 25 * 3_600_000L).toDouble(), 1.0, 9.0, 1.0, 1.0, 1.0))   // past 24 h: left out
        val row = VenueTruth9250.pathRow9250(p, candles)!!
        assertEquals("VENUE_PATH_9250", row.getString("kind"))
        assertEquals(3.0, row.getDouble("venue"), 0.0)
        val bars = row.getJSONArray("bars")
        assertEquals("30 min before to 24 h after", 6 + 21, bars.length())
        assertEquals(-1800L, bars.getJSONArray(0).getLong(0))
        assertEquals(1.5 + 20, bars.getJSONArray(bars.length() - 1).getDouble(2), 1e-9)
        assertNull("too few bars after the decision: not filed", VenueTruth9250.pathRow9250(p, candles.take(15)))
        val back = VenueTruth9250.pendingOf9250(VenueTruth9250.pendingJson9250(p))!!
        assertEquals(at, back.atMs); assertEquals("MOONSHOT", back.lane)
    }

    @Test fun theDecisionIsNotedAndTheExportCarriesIt() {
        val lh = src("engine/truth/LaunchHour8628.kt")
        assertTrue(lh.contains("try { VenueTruth9250.observe9250(ts, lane, admit, at) } catch (_: Throwable) {}"))
        assertTrue(lh.contains("try { VenueTruth9250.appendTo9250(w) } catch (_: Exception) {}"))
        assertTrue(VenueTruth9250.statusLine9250().startsWith("venueTruth9250[noted=0"))
        assertTrue(src("engine/TradePath9074.kt").contains("VenueTruth9250.statusLine9250()"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 355. The whole network's real paths (9250)"))
    }
}
