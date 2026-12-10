package com.lifecyclebot.engine

import com.lifecyclebot.network.PairedBuy9124 as P
import com.lifecyclebot.network.PumpLocalTx9117
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9400 — a curve paired with a non-pump token is sold back to SOL in one transaction; the buy door opens to paired curves. */
class Aate9400PairedCoinsBoughtAndSoldTest {
    private fun curve(vt: Long, vq: Long, complete: Boolean = false, creatorBps: Long = 30L) =
        PumpLocalTx9117.Curve9117(vt, vq, vt / 2, complete, false, false, "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v", creatorBps)

    @Test fun theSellFloor() {
        val c = curve(1_000_000_000_000L, 30_000_000_000L)
        // 1 % of the virtual tokens: gross = 30e9 * 1e10 / (1e12 + 1e10) = 297,029,702; less 1.55 % fee, less 10 % slip
        val min = P.sellMinQuote9400(c, 10_000_000_000L, 10)
        assertEquals(263_183_166L, min)
        assertEquals("a complete curve sells nothing here", 0L, P.sellMinQuote9400(curve(1L, 1L, complete = true), 10L, 10))
        assertEquals(0L, P.sellMinQuote9400(c, 0L, 10))
        assertEquals(1.0, P.sellImpactPct9400(c, 10_101_010_101L), 0.01)
    }

    @Test fun theSellInstructions() {
        val user = "BwWK17cbHxwWBKZkUYvzxLcNQ1YVyaFezduWbtm2de6s"
        val mint = "DpLhNB35HSmbNWcw8sSikw8JWWJSjnCCuTq3h8g9BYhs"
        val ixs = P.pairedSellIxs9400(user, mint, PumpLocalTx9117.TOKEN_PROGRAM_9117, "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",
            PumpLocalTx9117.TOKEN_PROGRAM_9117, 5_000L, 4_000L)
        assertEquals(3, ixs.size)
        val sell = ixs.last()
        assertEquals("the 17 accounts of the v3 trade", 17, sell.metas.size)
        assertTrue(sell.data.copyOfRange(0, 8).contentEquals(com.lifecyclebot.network.PumpRoute9118.DISC_SELL_V3_9118))
        assertEquals(24, sell.data.size)
    }

    @Test fun theFirstSellProvesTheRoute() {
        assertTrue("nothing held yet", P.buyOpen9400(0L, 0))
        assertFalse("one held, no paired sell landed yet", P.buyOpen9400(0L, 1))
        assertTrue("a paired sell has landed", P.buyOpen9400(1L, 3))
    }

    @Test fun theWiring() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("pairedRouteOpen9400(ts.mint)   // V5.0.9400"))
        assertTrue(ex.contains("localPairedSell9400(ts, wallet, raw, slipPct, priorityFeeSol, maxImpactPct)"))
        assertTrue(ex.contains("BuiltTx(unsigned, slipPct), curveKey, false, minTokens)"))
        assertTrue(ex.contains("if (b.paired9400) com.lifecyclebot.network.PairedBuy9124.noteSellLanded9400(ts.mint)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9400."))
    }
}
