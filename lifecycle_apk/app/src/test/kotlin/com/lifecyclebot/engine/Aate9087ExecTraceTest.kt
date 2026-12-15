package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExecTrace9087
import com.lifecyclebot.engine.truth.HeardClock9075
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9087 — each live leg carries its own clock (decision -> call -> send -> confirmed), the price the decision used and
 * its age, its route and its sends; the trade journal prints them on the trade's own row.
 */
class Aate9087ExecTraceTest {
    private val x = ExecTrace9087
    private val t0 = 1_800_000_000_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun confirmedSignatureSelectsItsOwnSellRouteAndQuote() {
        x.resetForTest9087()
        try {
            x.sellStart9087("mint", "T", "STOP", 1.0, t0, t0)
            x.noteQuote9190("mint", "SELL", 0.06)
            x.onTx9087("mint", "SELL", "SUBMIT_ATTEMPTED", "JUPITER", t0 + 1, "s1")
            x.onTx9087("mint", "SELL", "SUBMIT_ATTEMPTED", "PUMPPORTAL", t0 + 2, "s2")
            x.onTx9087("mint", "SELL", "CONFIRMED", "PUMPPORTAL", t0 + 3, "s2")
            val settled = requireNotNull(x.journalLeg9278("mint", "SELL", "s2"))
            assertEquals("PUMPPORTAL", settled.route)
            assertEquals(0.0, settled.quote9190, 0.0)
            assertNull(x.journalLeg9278("mint", "SELL", "s1"))
        } finally { x.resetForTest9087() }
    }

    @Test fun confirmedBuyKeepsPricesFromItsOwnSignedAttempt() {
        x.resetForTest9087()
        try {
            x.buyStart9087("mint", "T", "EXPRESS", 1.0, t0, t0)
            x.noteQuote9190("mint", "BUY", 1.01, 1.0)
            x.onTx9087("mint", "BUY", "SUBMIT_ATTEMPTED", "PUMP_LOCAL", t0 + 1, "first")
            x.noteQuote9190("mint", "BUY", 0.99, 0.98)
            x.onTx9087("mint", "BUY", "SUBMIT_ATTEMPTED", "JUPITER", t0 + 2, "second")
            x.onTx9087("mint", "BUY", "CONFIRMED", "PUMP_LOCAL", t0 + 3, "first")
            val receipt = requireNotNull(x.journalLeg9278("mint", "BUY", "first"))
            assertEquals("PUMP_LOCAL", receipt.route)
            assertEquals(1.01, receipt.quote9190, 0.0)
            assertEquals(1.0, receipt.approvedPrice9294, 0.0)
            assertNull(x.journalLeg9278("mint", "BUY", "second"))
        } finally { x.resetForTest9087() }
    }

    @Test fun aSellLegFromItsTriggerToItsConfirmation() {
        x.resetForTest9087()
        try {
            x.sellTrigger9087("MintS", "RAPID_CATASTROPHE_STOP", t0)
            x.sellTrigger9087("MintS", "LATER_REASON", t0 + 2_000L)        // the earliest trigger stands
            x.sellStart9087("MintS", "SYM", "RAPID_CATASTROPHE_STOP", 1.0, t0 - 3_000L, t0 + 900L)
            x.sellStart9087("MintS", "SYM", "RETRY", 0.5, t0, t0 + 5_000L)  // a retry of the same exit is the same leg
            x.onTx9087("MintS", "SELL", "SUBMIT_ATTEMPTED", "SENDER", t0 + 2_000L)
            x.onTx9087("MintS", "SELL", "SUBMIT_ATTEMPTED", "JUPITER", t0 + 4_000L)
            x.onTx9087("MintS", "SELL", "CONFIRMED", "JUPITER", t0 + 6_500L)
            val leg = x.legFor9087("MintS", "SELL", t0 + 7_000L)!!
            assertEquals("RAPID_CATASTROPHE_STOP", leg.reason)
            assertEquals(2, leg.submits)
            assertEquals("JUPITER", leg.route)
            val cols = x.columns9087(leg, 0.62)
            assertEquals(ExecTrace9087.COLUMNS_9087.size, cols.size)
            // price, its age, heard->decision (none for a sell), decision->call, call->send, send->confirmed, total, fill vs decision
            assertEquals(listOf("1.0", "3900", "", "900", "1100", "", "6500", "-38.00", "JUPITER", "2", "RAPID_CATASTROPHE_STOP", "", "", "", ""), cols.take(15))
            assertEquals(listOf("SELL_CALL_MARK", (t0 - 3_000L).toString(), "", "", "1.0", (t0 - 3_000L).toString(), "", "", ""), cols.drop(15).take(9))
            assertNull("a row far from the leg is not it", x.legFor9087("MintS", "SELL", t0 + 600_000L))
            // superseded by V5.0.9465 — an unsigned retry cannot identify the confirming signature's send clock.
            val receipt = ExecTrace9087.COLUMNS_9465.zip(x.columns9465(leg)).toMap()
            assertEquals("4500", receipt["First Send->Confirmed (ms)"])
            assertEquals("UNKNOWN_CONFIRMED_SIGNATURE_SEND", receipt["Confirmed Send Clock Basis"])
            assertTrue(x.recentLines9087().first().startsWith("SELL SYM RAPID_CATASTROPHE_STOP: decided->call 0.9s call->send 1.1s send->confirmed - firstSend->confirmed 4.5s total 6.5s"))
        } finally { x.resetForTest9087() }
    }

    @Test fun aBuyLegCarriesItsHeardAndDecisionTimes() {
        x.resetForTest9087(); HeardClock9075.resetForTest9075()
        try {
            val m = "BuyLeg${"0".repeat(34)}"
            HeardClock9075.heard9075(m, t0, "CREATE")
            HeardClock9075.decided9075(m, t0 + 2_000L, 0L)
            x.buyStart9087(m, "B", "MOONSHOT", 2.0, t0 + 2_500L, t0 + 3_000L, ticketAtMs9114 = t0 + 2_000L)   // superseded by V5.0.9114 — the buy's own ticket
            x.onTx9087(m, "BUY", "SUBMIT_ATTEMPTED", "PUMPPORTAL", t0 + 3_400L)
            x.onTx9087(m, "BUY", "CONFIRMED", "PUMPPORTAL", t0 + 4_400L)
            val cols = x.columns9087(x.legFor9087(m, "BUY", t0 + 4_500L), 2.1)
            // V5.0.9311 — a clock without its immutable ticket does not turn the later CALL mark into a decision price.
            assertEquals(listOf("", "", "2000", "1000", "400", "", "2400", "", "PUMPPORTAL", "1", "MOONSHOT", "0", "", "", ""), cols.take(15))
            assertEquals(listOf("UNKNOWN", "", "", "", "2.0", (t0 + 2_500L).toString(), "", "", ""), cols.drop(15).take(9))
            // V5.0.9465 — raw unsigned first-send span remains available, while exact transaction timing is unknown.
            val receipt = ExecTrace9087.COLUMNS_9465.zip(x.columns9465(x.legFor9087(m, "BUY", t0 + 4_500L))).toMap()
            assertEquals("1000", receipt["First Send->Confirmed (ms)"])
            assertEquals("UNKNOWN_CONFIRMED_SIGNATURE_SEND", receipt["Confirmed Send Clock Basis"])
            assertEquals("an untraced row is blank", List(ExecTrace9087.COLUMNS_9087.size) { "" }, x.columns9087(null, 1.0))
        } finally { x.resetForTest9087(); HeardClock9075.resetForTest9075() }
    }

    @Test fun partialAndFinalSellOnlyGetTheirOwnReceipt() {
        val x = ExecTrace9087
        x.resetForTest9087()
        val t = 1_800_000_000_000L
        for ((i, sig) in listOf("firstPartial", "finalSale").withIndex()) {
            val at = t + i * 9000L
            x.sellStart9087("mint", "token", sig, 1.0, at, at)
            x.onTx9087("mint", "SELL", "SUBMIT_ATTEMPTED", "JUPITER", at + 10, sig)
            x.onTx9087("mint", "SELL", "CONFIRMED", "JUPITER", at + 1000, sig)
        }
        assertEquals("firstPartial", x.journalLeg9278("mint", "PARTIAL_SELL", "firstPartial")?.reason)
        assertEquals("finalSale", x.journalLeg9278("mint", "SELL", "finalSale")?.reason)
        assertNull(x.journalLeg9278("mint", "SELL", "missing"))
        assertNull(x.journalLeg9278("mint", "BUY", "finalSale"))
    }

    @Test fun multipleSalesReconcileToOnePosition() {
        val zero = java.math.BigInteger.ZERO
        val sold = listOf(24172.437580, 36258.656370, 18129.328185, 18129.328185)
        val expected = listOf(72517.312740, 36258.656370, 18129.328185, 0.0)
        var before = 96689.750320
        for (i in sold.indices) {
            val side = if (i == sold.lastIndex) "SELL" else "PARTIAL_SELL"
            before = JournalQuantity9279.remainder(side, zero, zero, 6, 78560.422135, before, sold[i])!!
            assertEquals(expected[i], before, 0.000001)
        }
        assertEquals(0.025, JournalQuantity9279.remainder("SELL", java.math.BigInteger.ONE,
            java.math.BigInteger.valueOf(25000), 6, 0.0, 8.0, 8.0)!!, 0.0)
    }

    @Test fun wired() {
        assertTrue(src("engine/truth/ExitTelemetryStamper6732.kt").contains("ExecTrace9087.sellTrigger9087(mint, reason, stamp.atMs)"))
        assertTrue(src("network/SignedTxLedger8085.kt").contains("ExecTrace9087.onTx9087(e.mint, e.side, to.name, e.route, nowMs, e.signature, e.intentId)"))
        val ex = src("engine/Executor.kt")
        assertTrue(ex.contains("ExecTrace9087.sellStart9087(ts.mint, ts.symbol, reason, ts.lastPrice, ts.lastPriceUpdate, System.currentTimeMillis())"))
        // superseded by V5.0.9114 — the buy call carries its sealed ticket's time
        assertTrue(ex.contains("ExecTrace9087.buyStart9087(ts.mint, ts.symbol, layerTag, ts.lastPrice, ts.lastPriceUpdate, System.currentTimeMillis(),"))
        val j = src("engine/TradeJournal.kt")
        // superseded by V5.0.9088 — the after-exit columns follow the exec columns on the header and on every row
        assertTrue(j.contains(".plus(com.lifecyclebot.engine.truth.ExecTrace9087.COLUMNS_9087).plus(com.lifecyclebot.engine.truth.AfterExit9088.COLUMNS_9088)"))
        assertTrue(j.contains(").plus(exec9087(e, acct.proceedsSol, leg)).plus(afterExit9088(e))"))
        assertTrue(src("engine/TradePath9074.kt").contains("ExecTrace9087.recentLines9087()"))
    }
}
