package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RefusalAnchor9131
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9131 — the two measured loss cells of the 1 Dec session: a pump.fun coin liquid in its first half hour (Crack,
 * -97.6 %), and a coin bought higher after its own entry was refused as too late (fuck, MUTTS, INFINITE).
 */
class Aate9131TradeLossCellsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Before fun reset() { RefusalAnchor9131.resetForTests9131() }
    @After fun clean() { RefusalAnchor9131.resetForTests9131() }

    @Test fun aPumpCoinLiquidInItsFirstHalfHourIsRefused() {
        // Crack: pump.fun, about 7 min old, $13.7k
        assertNotNull(PreTradeHardGate.youngPumpGraduate9131(true, 7L * 60_000L, 13_700.0))
        assertNotNull("the liquidity line is inclusive", PreTradeHardGate.youngPumpGraduate9131(true, 60_000L, 8_700.0))
        assertNull("under a minute is not this cell", PreTradeHardGate.youngPumpGraduate9131(true, 59_000L, 13_700.0))
        assertNull("from 30 minutes on is not this cell", PreTradeHardGate.youngPumpGraduate9131(true, 30L * 60_000L, 13_700.0))
        assertNull("a curve coin under the line is not this cell", PreTradeHardGate.youngPumpGraduate9131(true, 7L * 60_000L, 8_699.0))
        assertNull("off pump.fun the same cell pays", PreTradeHardGate.youngPumpGraduate9131(false, 7L * 60_000L, 13_700.0))
        assertNull("an unknown age is not judged", PreTradeHardGate.youngPumpGraduate9131(true, null, 13_700.0))
        assertNull("an unread depth is not judged", PreTradeHardGate.youngPumpGraduate9131(true, 7L * 60_000L, Double.NaN))
        val gate = src("engine/PreTradeHardGate.kt")
        assertTrue(gate.contains("?.let { return block(ts, YOUNG_PUMP_GRADUATE_9131, it) }"))
        assertTrue("after the off-pump line", gate.indexOf("YOUNG_PUMP_GRADUATE_9131, it)") > gate.indexOf("OFF_PUMP_THIN_LIQ_9127, it)"))
    }

    @Test fun aRefusedEntryIsBoughtOnlyBackBelowItsPrice() {
        assertTrue(RefusalAnchor9131.anchors9131("BUY_TERMINAL_ENTRY_CHASE_CONSUMED_8329_EXPRESS"))
        assertTrue(RefusalAnchor9131.anchors9131("BUY_TERMINAL_PRE_BROADCAST_ECONOMICS:PRE_BROADCAST_NET_EV_NONPOSITIVE_8153"))
        assertTrue("a route failure says nothing about the price", !RefusalAnchor9131.anchors9131("BUY_TERMINAL_ROUTE_FAIL:NO_QUOTE"))
        val m = "4tE4fQb2C4pFRG4H3SrfjKY3kUkEWUqN5GETbrrLpump"
        // fuck: refused at three rising prices; the lowest is kept, the window runs from the latest
        RefusalAnchor9131.note9131(m, "BUY_TERMINAL_ENTRY_CHASE_CONSUMED_8329_EXPRESS", 2.80e-4, 1_000L)
        RefusalAnchor9131.note9131(m, "BUY_TERMINAL_ENTRY_CHASE_CONSUMED_8329_EXPRESS", 2.88e-4, 37_000L)
        RefusalAnchor9131.note9131(m, "BUY_TERMINAL_ENTRY_CHASE_CONSUMED_8329_EXPRESS", 2.95e-4, 56_000L)
        assertNotNull("bought higher 1 min later: refused", RefusalAnchor9131.refusal9131(m, 2.94e-4, 114_000L))
        assertNotNull("at the refused price: refused", RefusalAnchor9131.refusal9131(m, 2.80e-4, 114_000L))
        assertNull("back below it: bought as before", RefusalAnchor9131.refusal9131(m, 2.79e-4, 114_000L))
        assertNull("after the window: as before", RefusalAnchor9131.refusal9131(m, 2.94e-4, 56_000L + RefusalAnchor9131.WINDOW_MS_9131 + 1L))
        assertNull("another coin", RefusalAnchor9131.refusal9131("Other9131", 1.0, 114_000L))
        val merged = RefusalAnchor9131.merge9131(2.0 to 1_000L, 3.0, 2_000L)
        assertEquals(2.0, merged.first, 0.0); assertEquals(2_000L, merged.second)
        assertEquals("an expired anchor restarts", 3.0, RefusalAnchor9131.merge9131(2.0 to 1_000L, 3.0, 1_000L + RefusalAnchor9131.WINDOW_MS_9131 + 1L).first, 0.0)
        assertTrue(RefusalAnchor9131.statusLine9131().contains("refused=2"))
    }

    @Test fun theRefusalPriceIsRecordedAtTheTerminalAndReadAtTheDoor() {
        val lease = src("engine/ExecutionAttemptLease.kt")
        assertTrue(lease.contains("com.lifecyclebot.engine.truth.RefusalAnchor9131.note9131(mint, reason,"))
        val gate = src("engine/PreTradeHardGate.kt")
        assertTrue(gate.contains("com.lifecyclebot.engine.truth.RefusalAnchor9131.refusal9131(mint, ts.lastPrice, now)"))
        assertTrue("checked with the rebuy lockout, before the proofs",
            gate.indexOf("RefusalAnchor9131.refusal9131") > gate.indexOf("RebuyLockout8019.refusal8019(mint, now)"))
        assertTrue(src("engine/truth/ExecTrace9087.kt").contains("RefusalAnchor9131.statusLine9131()"))
    }
}
