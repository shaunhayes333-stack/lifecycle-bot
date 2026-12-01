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
 * V5.0.9131 — a young liquid pump.fun coin is bought on its launch read (Crack, -97.6 %, carried the bundle signature), and
 * a rebuy above the price its own entry was refused at is recorded, not refused (fuck, MUTTS, INFINITE: 3 trades).
 */
class Aate9131TradeLossCellsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Before fun reset() { RefusalAnchor9131.resetForTests9131() }
    @After fun clean() { RefusalAnchor9131.resetForTests9131() }

    @Test fun aYoungLiquidPumpCoinIsBoughtOnItsLaunchRead() {
        // the zone: pump.fun, 1-30 min, liquidity >= $8.7k
        assertTrue(PreTradeHardGate.youngPumpZone9131(true, 7L * 60_000L, 13_700.0))
        assertTrue("the liquidity line is inclusive", PreTradeHardGate.youngPumpZone9131(true, 60_000L, 8_700.0))
        assertTrue(!PreTradeHardGate.youngPumpZone9131(true, 59_000L, 13_700.0))
        assertTrue(!PreTradeHardGate.youngPumpZone9131(true, 30L * 60_000L, 13_700.0))
        assertTrue(!PreTradeHardGate.youngPumpZone9131(true, 7L * 60_000L, 8_699.0))
        assertTrue("off pump.fun is not this zone", !PreTradeHardGate.youngPumpZone9131(false, 7L * 60_000L, 13_700.0))
        assertTrue("an unknown age is not judged", !PreTradeHardGate.youngPumpZone9131(true, null, 13_700.0))
        // Crack's launch read at decision: snipers 0.287 %, bundle 0.287 %, top-5 2.66 % -> the bundle line
        assertEquals("bundle=0.287%>0.282", PreTradeHardGate.dumpSignature9131(0.28725, 0.28725, 2.66))
        assertEquals("clean is bought as before", "", PreTradeHardGate.dumpSignature9131(1.474, 0.282, 5.76))
        assertTrue(PreTradeHardGate.dumpSignature9131(2.0, 0.0, 0.0)!!.startsWith("snipers="))
        assertTrue(PreTradeHardGate.dumpSignature9131(0.0, 0.0, 6.0)!!.startsWith("top5="))
        assertNull("unread waits", PreTradeHardGate.dumpSignature9131(Double.NaN, 0.0, 0.0))
        val gate = src("engine/PreTradeHardGate.kt")
        // superseded by V5.0.9170: the signature flagged 54 % of 11x launches vs 58 % of all, so it is recorded, never refused
        assertTrue(!gate.contains("return block(ts, YOUNG_PUMP_DUMP_SIGNATURE_9131, sig9131)"))
        assertTrue(gate.contains("note9170(if (sig9131 == null) \"UNREAD\" else if (sig9131.isEmpty()) \"CLEAN\" else \"SIGNATURE\")"))
        assertTrue("after the off-pump line", gate.indexOf("youngPumpZone9131(com.lifecyclebot") > gate.indexOf("OFF_PUMP_THIN_LIQ_9127, it)"))
    }

    @Test fun aRebuyAboveARefusedPriceIsRecordedNotRefused() {
        assertTrue(RefusalAnchor9131.anchors9131("BUY_TERMINAL_ENTRY_CHASE_CONSUMED_8329_EXPRESS"))
        assertTrue(RefusalAnchor9131.anchors9131("BUY_TERMINAL_PRE_BROADCAST_ECONOMICS:PRE_BROADCAST_NET_EV_NONPOSITIVE_8153"))
        assertTrue("a route failure says nothing about the price", !RefusalAnchor9131.anchors9131("BUY_TERMINAL_ROUTE_FAIL:NO_QUOTE"))
        val m = "4tE4fQb2C4pFRG4H3SrfjKY3kUkEWUqN5GETbrrLpump"
        // fuck: refused at three rising prices; the lowest is kept, the window runs from the latest
        RefusalAnchor9131.note9131(m, "BUY_TERMINAL_ENTRY_CHASE_CONSUMED_8329_EXPRESS", 2.80e-4, 1_000L)
        RefusalAnchor9131.note9131(m, "BUY_TERMINAL_ENTRY_CHASE_CONSUMED_8329_EXPRESS", 2.88e-4, 37_000L)
        RefusalAnchor9131.note9131(m, "BUY_TERMINAL_ENTRY_CHASE_CONSUMED_8329_EXPRESS", 2.95e-4, 56_000L)
        RefusalAnchor9131.observe9131(m, "fuck", 2.94e-4, 114_000L, "ADMISSION_PROBE_8705")   // a probe is not the door
        RefusalAnchor9131.observe9131(m, "fuck", 2.79e-4, 114_000L, "liveBuy.main")           // back below: nothing to record
        RefusalAnchor9131.observe9131(m, "fuck", 2.94e-4, 114_000L, "liveBuy.main")           // above: recorded
        RefusalAnchor9131.observe9131(m, "fuck", 2.99e-4, 115_000L, "liveBuy.main")           // once per refusal window
        assertTrue(RefusalAnchor9131.statusLine9131().contains("buyDoorAboveRefusedPrice=1"))
        assertTrue(RefusalAnchor9131.statusLine9131().contains("fuck"))
        assertNull("after the window: nothing", RefusalAnchor9131.refusalOf9131(2.80e-4 to 56_000L, 2.94e-4, 56_000L + RefusalAnchor9131.WINDOW_MS_9131 + 1L))
        assertNotNull(RefusalAnchor9131.refusalOf9131(2.80e-4 to 56_000L, 2.80e-4, 114_000L))
        val merged = RefusalAnchor9131.merge9131(2.0 to 1_000L, 3.0, 2_000L)
        assertEquals(2.0, merged.first, 0.0); assertEquals(2_000L, merged.second)
        assertEquals("an expired anchor restarts", 3.0, RefusalAnchor9131.merge9131(2.0 to 1_000L, 3.0, 1_000L + RefusalAnchor9131.WINDOW_MS_9131 + 1L).first, 0.0)
    }

    @Test fun theRefusalPriceIsRecordedAtTheTerminalAndReadAtTheDoor() {
        val lease = src("engine/ExecutionAttemptLease.kt")
        assertTrue(lease.contains("com.lifecyclebot.engine.truth.RefusalAnchor9131.note9131(mint, reason,"))
        val gate = src("engine/PreTradeHardGate.kt")
        assertTrue(gate.contains("com.lifecyclebot.engine.truth.RefusalAnchor9131.observe9131(mint, ts.symbol, ts.lastPrice, now, callSite)"))
        assertTrue("never a refusal", !gate.contains("RefusalAnchor9131.refusal9131"))
        assertTrue(src("engine/truth/ExecTrace9087.kt").contains("RefusalAnchor9131.statusLine9131()"))
    }
}
