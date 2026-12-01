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
        assertEquals("LMSM sent 520 s late", DecisionWindow9145.LATE_9145, DecisionWindow9145.refusal9145(t0, t0 + 520_000L, 1.0, 1.0))
        assertEquals("4tE4fQb2 filled +11.65 %", DecisionWindow9145.MOVED_9145, DecisionWindow9145.refusal9145(t0, t0 + 1_000L, 1.1165, 1.0))
        assertEquals("8JDn5TSG filled -15.27 %", DecisionWindow9145.MOVED_9145, DecisionWindow9145.refusal9145(t0, t0 + 1_000L, 0.8473, 1.0))
        assertEquals("no decision price: not sent", DecisionWindow9145.MOVED_9145, DecisionWindow9145.refusal9145(t0, t0 + 1_000L, 1.0, Double.NaN))
        assertEquals(DecisionWindow9145.LATE_9145, DecisionWindow9145.refusal9145(0L, t0, 1.0, 1.0))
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
        val ec = File("src/main/kotlin/com/lifecyclebot/engine/EntryContinuity8418.kt").readText()
        assertTrue(ec.contains("DecisionWindow9145.check9145(mint, i.createdAt, System.currentTimeMillis(), priceUsd,"))
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("val slippageLadder = DecisionWindow9145.buyLadder9145(buyBaseSlippage)"))
        assertTrue(DecisionWindow9145.line9145().startsWith("decisionWindow9145[sent="))
        assertNull(DecisionWindow9145.check9145("m", t0, t0 + 10L, 1.0, 1.0))
    }
}
