package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9145 — owner: a buy lands within 5 s of its decision at the same price or within 2 %. */
class Aate9145DecisionWindowTest {
    private val t0 = 1_800_000_000_000L

    @Test fun clock_and_band() {
        assertNull(DecisionWindow9145.refusal9145(t0, t0 + 4_900L, 1.019, 1.0))
        assertNull(DecisionWindow9145.refusal9145(t0, t0 + 1_000L, 0.981, 1.0))
        // superseded by V5.0.9158 — a late buy whose price held is sent up to 30 s; was: LATE at any age past 5 s
        assertNull("12.7 s late, price unchanged", DecisionWindow9145.refusal9145(t0, t0 + 12_700L, 1.0, 1.0))
        assertNull("its own 1.5 % impact is not the market moving", DecisionWindow9145.refusal9145(t0, t0 + 1_000L, 1.03, 1.0, 1.5))
        assertEquals(DecisionWindow9145.MOVED_9145, DecisionWindow9145.refusal9145(t0, t0 + 1_000L, 1.03, 1.0))
        assertEquals(DecisionWindow9145.LATE_9145, DecisionWindow9145.refusal9145(t0, t0 + DecisionWindow9145.MAX_AGE_MS_9158 + 1, 1.0, 1.0))
        assertEquals("LMSM sent 520 s late", DecisionWindow9145.LATE_9145, DecisionWindow9145.refusal9145(t0, t0 + 520_000L, 1.0, 1.0))
        assertEquals("4tE4fQb2 filled +11.65 %", DecisionWindow9145.MOVED_9145, DecisionWindow9145.refusal9145(t0, t0 + 1_000L, 1.1165, 1.0))
        assertEquals("8JDn5TSG filled -15.27 %", DecisionWindow9145.MOVED_9145, DecisionWindow9145.refusal9145(t0, t0 + 1_000L, 0.8473, 1.0))
        assertEquals("no decision price: not sent", DecisionWindow9145.MOVED_9145, DecisionWindow9145.refusal9145(t0, t0 + 1_000L, 1.0, Double.NaN))
        assertEquals(DecisionWindow9145.LATE_9145, DecisionWindow9145.refusal9145(0L, t0, 1.0, 1.0))
    }

    @Test fun normalPumpBuyUsesTheSizedRouteAtSigning() {
        // 6 Dec journal, quoted / recorded decision price. The two HZaq partials and its terminal sale belong to one entry.
        fun check(quoteRatio: Double) = DecisionWindow9145.check9145("mint", t0, t0 + 2_000, quoteRatio, 1.0)
        assertEquals(DecisionWindow9145.MOVED_9145, check(1.0638)) // 5hpH4pBq
        assertEquals(DecisionWindow9145.MOVED_9145, check(0.9277)) // 2vC5tHTu
        assertNull(check(1.0162)) // HZaqG2tQ
        assertEquals(DecisionWindow9145.MOVED_9145, check(1.0245)) // Gg3xyiEu was a winner outside the band
    }

    @Test fun slippage_capped() {
        assertEquals(DecisionWindow9145.MAX_BUY_SLIPPAGE_BPS_9145, DecisionWindow9145.buySlippageBps9145(500))
        assertEquals(150, DecisionWindow9145.buySlippageBps9145(150))
        assertEquals(listOf(200), DecisionWindow9145.buyLadder9145(300))
        assertEquals(2, DecisionWindow9145.MAX_BUY_SLIP_PCT_9145)
        assertEquals(5_000L, DecisionWindow9145.WINDOW_MS_9145)
        assertEquals(0.02, DecisionWindow9145.BAND_FRAC_9145, 0.0)
    }

    @Test fun wired_at_the_final_check_and_reported() {
        val ec = File("src/main/kotlin/com/lifecyclebot/engine/truth/EntryEconomics8329.kt").readText()
        assertTrue(ec.contains("DecisionWindow9145.check9145(ts.mint, intent.createdAt, nowMs, px, approvedPrice,"))
        assertTrue(ec.contains("impactPct, intent.admissionProof?.hunterPick)"))
        assertTrue(ec.contains("floorPx * localSpotShare9210(slippagePct)"))
        assertTrue(ec.contains("sizeSol, sizedPrice, 0.0, \"PUMP_FINAL_CURVE\""))
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("val slippageLadder = DecisionWindow9145.buyLadder9145(buyBaseSlippage)"))
        assertTrue(DecisionWindow9145.line9145().startsWith("decisionWindow9145[sent="))
        assertTrue(DecisionWindow9145.line9145().contains("lateInBand="))
        assertEquals(3.0, DecisionWindow9145.MAX_IMPACT_NETTED_PCT_9158, 0.0)
        assertNull(DecisionWindow9145.check9145("m", t0, t0 + 10L, 1.0, 1.0))
    }
}
