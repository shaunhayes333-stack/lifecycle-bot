package com.lifecyclebot.engine

import com.lifecyclebot.network.FreeTape9725
import com.lifecyclebot.network.SolanaOhlcvFeed6916
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9757 — the trade stream carries only while it is on time and whole; a coin waiting on unread trades gets them read. */
class Aate9757FeedHealthTest {
    private val sec0 = 1_798_350_000L
    private val t0 = sec0 * 1_000L

    private class Net : FreeTape9725.Wire {
        val open = LinkedHashSet<Long>(); val everOpened = ArrayList<Long>(); var most = 0
        override fun open(id: Long) { open.add(id); everOpened.add(id); most = maxOf(most, open.size) }
        override fun close(id: Long) { open.remove(id) }
        override fun wakeIn(waitMs: Long) {}
        override fun gap() {}
    }

    /**
     * The phone, second by second: [perSec] trades of each chain second reach every open connection [delay] ms late (null = lost),
     * and the 10 s tick runs. [each] sees the relay after every second.
     */
    private fun run(r: FreeTape9725.Relay, net: Net, from: Int, until: Int, perSec: Int, delay: (Int) -> Long?, each: (Int, Long) -> Unit = { _, _ -> }) {
        for (s in from until until) {
            val d = delay(s)
            if (d != null) for (id in net.open.toList()) repeat(perSec) { r.onTrade(id, sec0 + s, t0 + s * 1_000L + d, t0 + s * 1_000L + d) }
            val now = t0 + s * 1_000L + (d ?: 1_500L)
            if (s % 10 == 9) r.tick(now)
            each(s, now)
        }
    }

    private fun started(net: Net) = FreeTape9725.Relay(net).apply { start(); tick(t0) }

    @Test fun the_good_session_is_left_exactly_as_it_was() {          // 5.0.9748: 80,168 trades in 934 s, most under 2 s
        val net = Net(); val r = started(net)
        run(r, net, 0, 900, 85, { 700L + it % 5 * 400L }) { s, now -> assertTrue("second $s", r.delivering(now)); assertFalse(r.overloaded(now)) }
        assertEquals(listOf(1L), net.everOpened); assertEquals(0L, r.renewals.get())
    }

    @Test fun the_bad_session_no_longer_reads_as_carrying() {         // 5.0.9755: 3 trades a second, most 12 to 20 s late
        val net = Net(); val r = started(net)
        run(r, net, 0, 12, 3, { 1_500L })
        val said = ArrayList<Boolean>()
        run(r, net, 12, 60, 3, { 12_000L + it % 9 * 1_000L }) { s, now -> if (s >= 40) said.add(r.delivering(now)) }
        assertFalse(true in said)
    }

    /** V5.0.9760 — it was given a rest, and the phone heard nothing for up to four minutes at a time. */
    @Test fun an_overloaded_link_is_given_one_fresh_stream_never_two_and_never_none() {
        val net = Net(); val r = started(net)
        run(r, net, 0, 12, 3, { 1_500L })
        run(r, net, 12, 40, 3, { 14_000L })
        net.most = 0
        run(r, net, 40, 400, 3, { 14_000L }) { s, _ -> if (s > 60) assertEquals("second $s", 1, net.open.size) }
        assertTrue(r.renewals.get() >= 2L); assertEquals(1, net.most)
        assertTrue(r.overloaded(t0 + 414_000L))
    }

    @Test fun each_renewal_in_a_row_waits_longer_and_a_good_minute_clears_it() {
        val net = Net(); val r = started(net)
        val at = ArrayList<Int>(); var seen = 0L
        fun count(s: Int) { if (r.renewals.get() != seen) { seen = r.renewals.get(); at.add(s) } }
        run(r, net, 0, 12, 3, { 1_500L })
        run(r, net, 12, 500, 3, { 14_000L }) { s, _ -> count(s) }
        val gaps = at.zipWithNext { a, b -> b - a }
        assertTrue("$at", gaps.size >= 2 && gaps[1] > gaps[0] && gaps.max() <= 150)
        run(r, net, 520, 700, 40, { 1_500L })
        val from = at.size
        run(r, net, 700, 800, 3, { 14_000L }) { s, _ -> count(s) }
        assertTrue("quick again after a good spell: $at", at.size > from && at[from] - 700 <= 80)
    }

    @Test fun a_stream_with_holes_does_not_carry() {                  // 5.0.9754 fresh install: on time, but 5 s in every 25
        val net = Net(); val r = started(net)
        val said = ArrayList<Boolean>()
        run(r, net, 0, 200, 30, { if (it % 25 < 5) 1_500L else null }) { s, now -> if (s >= 40) said.add(r.delivering(now)) }
        assertFalse(true in said)
    }

    @Test fun it_carries_again_once_trades_come_on_time() {
        val net = Net(); val r = started(net)
        run(r, net, 0, 12, 40, { 1_500L }); run(r, net, 12, 30, 3, { 15_000L })
        run(r, net, 45, 100, 40, { 1_500L })
        assertTrue(r.delivering(t0 + 100_500L))
    }

    @Test fun a_silent_node_is_down_not_overloaded_so_helius_is_asked() {
        val net = Net(); val r = started(net)
        run(r, net, 0, 30, 40, { 1_100L })
        assertFalse(r.delivering(t0 + 100_000L)); assertFalse(r.overloaded(t0 + 100_000L))
        val none = started(Net())
        assertFalse(none.delivering(t0 + 20_000L)); assertFalse(none.overloaded(t0 + 20_000L))
    }

    @Test fun a_phone_clock_wrong_by_a_constant_changes_nothing() {
        for (off in longArrayOf(-25_000L, 25_000L)) {
            val net = Net(); val r = started(net)
            run(r, net, 0, 120, 40, { 1_100L + off }) { s, now -> assertTrue("$off at $s", r.delivering(now)) }
            assertEquals(listOf(1L), net.everOpened)
        }
    }

    @Test fun a_waiting_coins_trades_take_every_other_slot() {
        val f = SolanaOhlcvFeed6916
        assertTrue(f.tradesTurn9757(t0, lastSlotTrades = false, nowMs = t0 + 1_000L))
        assertFalse("the candles' turn", f.tradesTurn9757(t0, lastSlotTrades = true, nowMs = t0 + 1_000L))
        assertFalse("nothing waits", f.tradesTurn9757(0L, lastSlotTrades = false, nowMs = t0))
        assertFalse("a wait that ended is not a claim", f.tradesTurn9757(t0, lastSlotTrades = false, nowMs = t0 + 16_000L))
    }

    @Test fun the_read_a_buy_waits_on_goes_after_held_coins_and_before_the_rest() {
        val l = ProviderLanes8285; val kind = "trades-9757"
        l.enqueue8285(l.GECKO_8285, kind, "near", ProviderLanes8285.Prio8285.NEAR_DECISION, t0)
        l.enqueue8285(l.GECKO_8285, kind, "waits", ProviderLanes8285.Prio8285.NEAR_DECISION, t0 + 1)
        l.enqueue8285(l.GECKO_8285, kind, "held", ProviderLanes8285.Prio8285.HELD, t0 + 2)
        assertFalse("already asked: raised, not asked twice", l.enqueue8285(l.GECKO_8285, kind, "waits", ProviderLanes8285.Prio8285.BUY_WAITS, t0 + 3))
        assertEquals(listOf("held", "waits", "near"), l.drain8285(l.GECKO_8285, kind, 9))
    }

    /** Happyfeet, 27 Dec: the first RPC hangs, the second has the landed trade. */
    @Test fun a_landed_trade_is_read_from_whichever_node_has_seen_it() {
        val started = System.nanoTime()
        val seen = com.lifecyclebot.network.TxRead9742.first<String>(3, 50L, 2_000L) { i, done ->
            when (i) { 0 -> {}; 1 -> done(null); else -> done("confirmed") }
            com.lifecyclebot.network.TxRead9742.Started {}
        }
        assertEquals("confirmed", seen)
        assertTrue("a hung node does not hold it", (System.nanoTime() - started) / 1_000_000L < 1_000L)
    }

    @Test fun nothing_waits_for_an_acknowledgement_that_cannot_decide() {
        val w = src("network/SolanaWallet.kt")
        val send = w.substringAfter("fun signAndSend(").substringBefore("private fun alsoSubmit9757(")
        assertTrue(send.indexOf("echoSend8009(localSig8085") in 1 until send.indexOf("alsoSend9757.execute {"))
        assertFalse(send.contains("HeliusSender.send8085")); assertFalse(send.contains("submitRpc8085("))
        val await = w.substringAfter("fun awaitConfirmation(").substringBefore("fun signSendAndConfirm(")
        assertTrue(await.contains("val value = statusFromAny9757(signature)")); assertFalse(await.contains("rpc("))
        assertTrue("an unseen signature is called expired only when no node may have seen it",
            w.split("&& !maybeSeen9757(").size == 3)
        val status = w.substringAfter("private fun statusFromAny9757(").substringBefore("private fun signatureStatusObject8090(")
        assertTrue(status.contains("throw StatusUnread9757()")); assertTrue(status.contains("catch (_: Exception) { true }"))
        val sim = src("network/JupiterApi.kt").substringAfter("fun simulateSwap(").substringBefore("private fun simulateSwapOnce(")
        assertTrue("no answer is not a pass", sim.contains("if (lastErr == null) lastErr = \"RPC error: simulate timeout: unavailable\""))
    }

    private fun src(path: String) = listOf("src/main/kotlin/com/lifecyclebot", "app/src/main/kotlin/com/lifecyclebot", "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot")
        .map { File(it, path) }.first { it.isFile }.readText()

    @Test fun the_wiring_holds() {
        val sync = src("network/HeliusCurveTape8354.kt").substringAfter("fun sync8354(").substringBefore("private fun apply(")
        // V5.0.10017 (R198 amended): a late free node no longer switches Helius off; Helius is decided first, the free node backs it
        assertFalse(sync.contains("FreeTape9725.overloaded(nowMs)"))
        assertTrue(sync.indexOf("decide8354(") < sync.indexOf("FreeTape9725.carries(nowMs)"))
        val feed = src("network/SolanaOhlcvFeed6916.kt")
        assertTrue("trades newer than the ask are kept", feed.contains("recvMs = answeredAt9757)"))
        val chart = src("engine/truth/ChartDirection9607.kt")
        assertTrue(chart.contains("if (wave === absentTape) try { askTrades9757?.invoke(ts.mint) }"))
        assertTrue(src("engine/DataOrchestrator.kt").contains("ChartDirection9607.askTrades9757 = { mint ->"))
    }
}
