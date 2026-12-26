package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LandedBuy9742
import com.lifecyclebot.network.TxRead9742
import com.lifecyclebot.network.UnlandedSend9727
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Collections

/** V5.0.9742 — a confirmed buy is read at once, from the first node that has it, and booked with that one receipt. */
class Aate9742BuyBookedAtOnceTest {
    private val none = TxRead9742.Started { }

    @Test fun aNodeWithoutTheTransactionDoesNotAnswerForTheOthers() {
        val asked = Collections.synchronizedList(ArrayList<Int>())
        val t0 = System.nanoTime()
        val got = TxRead9742.first<String>(3, 1_000L, 5_000L) { i, done -> asked.add(i); done(if (i == 2) "tx" else null); none }
        assertEquals("tx", got)
        assertEquals("each 'not yet' starts the next node at once", listOf(0, 1, 2), asked)
        assertTrue((System.nanoTime() - t0) / 1_000_000L < 900L)
    }

    @Test fun nothingWaitsOnceEveryNodeSaidNotYet() {
        val t0 = System.nanoTime()
        assertNull(TxRead9742.first<String>(3, 1_000L, 5_000L) { _, done -> done(null); none })
        assertTrue((System.nanoTime() - t0) / 1_000_000L < 900L)
    }

    @Test fun aSilentNodeIsPassedAndEveryRequestIsStopped() {
        val stopped = Collections.synchronizedList(ArrayList<Int>())
        val got = TxRead9742.first<String>(3, 20L, 5_000L) { i, done -> if (i == 1) done("tx"); TxRead9742.Started { stopped.add(i) } }
        assertEquals("tx", got); assertEquals(listOf(0, 1), stopped)
        assertNull("the budget ends a read nobody answers", TxRead9742.first<String>(2, 10L, 60L) { _, _ -> none })
    }

    /** The clock is the fake one: a node that indexes the buy [atMs] after its confirmation. */
    private fun receiptAt(atMs: Long): Long? {
        var now = 0L
        return LandedBuy9742.until(LandedBuy9742.READ_FOR_MS_9742, { now }, { now += it }) { if (now >= atMs) now else null }
    }

    @Test fun theReceiptIsReadWithinAQuarterSecondOfTheNodeHavingIt() {
        assertEquals(0L, receiptAt(0L))
        for (at in listOf(100L, 900L, 1_700L)) assertTrue("$at", receiptAt(at)!! - at <= 250L)
        assertTrue(receiptAt(5_000L)!! - 5_000L <= 1_000L)   // the old poll read at 1.5 s, 7.5 s, 13.5 s
        assertNull("without a receipt the older poll takes over", receiptAt(60_000L))
    }

    @Test fun aSaleWhoseWaitEndedIsLookedAtEveryThreeSeconds() {
        assertEquals(3L, UnlandedSend9727.nextLookS9742("SELL", 0L))
        assertEquals(15L, UnlandedSend9727.nextLookS9742("SELL", 120_000L))
        assertEquals(15L, UnlandedSend9727.nextLookS9742("BUY", 0L))
    }

    @Test fun aBuiltSaleUsesTheLastBlockhashInsteadOfBeingDropped() {
        assertEquals("H", PumpLanding8288.reserve9742("H", 1_000L, 1_000L + 20_000L))
        assertEquals("one that could expire before it lands is not used", "", PumpLanding8288.reserve9742("H", 1_000L, 1_000L + 20_001L))
        assertEquals("a clock that went back never serves it", "", PumpLanding8288.reserve9742("H", 2_000L, 1_000L))
        assertEquals("", PumpLanding8288.reserve9742("", 1_000L, 1_000L))
        // the first node hangs for good, as on 26 December: the second one's hash is used within the hedge, not after 0.8 s
        val t0 = System.nanoTime()
        assertEquals("hash", TxRead9742.first<String>(3, TxRead9742.BLOCKHASH_HEDGE_MS_9742, TxRead9742.BUDGET_MS_9742) { i, done -> if (i == 1) done("hash"); none })
        assertTrue((System.nanoTime() - t0) / 1_000_000L < 700L)
        val proof = com.lifecyclebot.network.PumpLocalProof9117
        proof.resetForTest9117()
        val mint = "6sTXj8o7mNkgGYxyBdhSgmJKtUJ3uWmmyuYyqaDEpump"
        proof.noteSellUnanswered9729(mint, nowMs = 1_000L)
        assertTrue("the coin keeps its fast route", proof.sellEligible9206(mint, nowMs = 1_000L + proof.SELL_UNANSWERED_MS_9729))
        proof.resetForTest9117()
    }

    @Test fun wired() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertEquals("both buy routes start the read at the confirmation", 2, ex.split("landedRead9742 = com.lifecyclebot.engine.truth.LandedBuy9742.begin(wallet, sig, ts.mint)").size - 1)
        assertTrue("the booking has its own threads", ex.contains("GlobalScope.launch(com.lifecyclebot.engine.truth.LandedBuy9742.booking)"))
        val sell = ex.substringAfter("private fun tryLocalPumpSell9206(").substringBefore("private fun sendRaydiumBuilt8083(")
        assertTrue("no blockhash is not a bad route", sell.contains("proof.inc9117(\"sellNoBlockhash9742\"); proof.noteSellUnanswered9729(ts.mint)"))
        assertTrue(ex.contains("if (wallet != null) PumpLanding8288.keepWarm9742(wallet)"))
        val pl = File("src/main/kotlin/com/lifecyclebot/engine/PumpLanding8288.kt").readText()
        assertTrue(pl.contains("val h = wallet.recentBlockhash9742()"))
        assertTrue("a slow read keeps its answer", !pl.contains("f.cancel(true)"))
        assertTrue("the receipt is not read twice", ex.contains("val txTruth6486 = receipt9742 ?: try { TradeVerifier.verifyBuy("))
    }
}
