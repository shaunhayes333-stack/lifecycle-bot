package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BuyTradeReads9760
import com.lifecyclebot.engine.truth.BuyTradeReads9760.Turn
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.network.FreeTape9725
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9760 — phone, 5.0.9759: the trade stream was switched off for being late, and every buy waited for buyers nobody could hear. */
class Aate9760HeardAgainTest {
    private val sec0 = 1_798_371_600L
    private val t0 = sec0 * 1_000L

    /** A phone link that carries [perSec] trades a second in all: what does not fit queues, and a closed connection's queue is gone. */
    private class SlowLink(private val sec0: Long, private val perSec: Int) : FreeTape9725.Wire {
        val queues = LinkedHashMap<Long, ArrayDeque<Long>>()
        val heardAt = ArrayList<Int>(); var most = 0
        override fun open(id: Long) { queues[id] = ArrayDeque(); most = maxOf(most, queues.size) }
        override fun close(id: Long) { queues.remove(id) }
        override fun wakeIn(waitMs: Long) {}
        override fun gap() {}
        fun second(r: FreeTape9725.Relay, s: Int, traded: Int, now: Long) {
            for (q in queues.values) repeat(traded) { q.addLast(sec0 + s) }
            var room = perSec; var heard = 0
            while (room > 0) {
                val ready = queues.entries.filter { it.value.isNotEmpty() }.map { it.key }
                if (ready.isEmpty()) break
                for (id in ready) { if (room == 0) break; val q = queues[id] ?: continue; val sec = q.removeFirstOrNull() ?: continue; room--; heard++; r.onTrade(id, sec, now, now) }
            }
            heardAt.add(heard)
        }
    }

    private fun play(perSec: Int, seconds: Int): Pair<SlowLink, FreeTape9725.Relay> {
        val link = SlowLink(sec0, perSec); val r = FreeTape9725.Relay(link).apply { start(); tick(t0) }
        for (s in 0 until seconds) { val now = t0 + s * 1_000L + 1_000L; link.second(r, s, 30, now); if (s % 10 == 9) r.tick(now) }
        return link to r
    }

    @Test fun a_link_too_slow_for_the_stream_still_hears_trades_in_every_minute() {
        val (link, r) = play(perSec = 18, seconds = 1_100)            // 60 % of what is traded, for the 18 minutes of the report
        val minutes = link.heardAt.chunked(60).filter { it.size == 60 }.map { it.sum() }
        println("9760 slow link, trades heard per minute: $minutes total=${link.heardAt.sum()}")
        assertTrue("$minutes", minutes.all { it >= 600 })
        assertTrue(link.most <= 2); assertTrue(r.renewals.get() >= 1L)
    }

    @Test fun a_link_that_fits_the_stream_is_never_touched() {
        val (link, r) = play(perSec = 60, seconds = 1_100)
        assertEquals(1_100 * 30, link.heardAt.sum()); assertEquals(0L, r.renewals.get()); assertEquals(1, link.most)
    }

    @Test fun a_waiting_coin_is_read_once_and_its_answer_stands_a_while() {
        val b = BuyTradeReads9760()
        assertEquals(Turn.START, b.ask("a", t0)); assertEquals("the read runs", Turn.WAITING, b.ask("a", t0 + 5_000L))
        b.finish("a", t0 + 6_000L, 41)
        assertEquals(Turn.WAITING, b.ask("a", t0 + 95_000L)); assertEquals(Turn.START, b.ask("a", t0 + 96_000L))
        b.finish("a", t0 + 97_000L, 0)
        assertEquals("a pool with no swap is not asked every minute", Turn.WAITING, b.ask("a", t0 + 390_000L))
        assertEquals(Turn.START, b.ask("a", t0 + 397_000L))
    }

    @Test fun an_unanswered_read_says_nothing_about_the_coin_and_frees_the_other_reader() {
        val b = BuyTradeReads9760()
        b.ask("a", t0); b.finish("a", t0 + 10_000L, -1)
        assertEquals(Turn.FULL, b.ask("a", t0 + 20_000L)); assertEquals(Turn.START, b.ask("a", t0 + 40_000L))
    }

    @Test fun reads_are_bounded_and_one_never_sent_is_given_back() {
        val b = BuyTradeReads9760(perMin = 4, workers = 2)
        assertEquals(Turn.START, b.ask("a", t0)); assertEquals(Turn.START, b.ask("b", t0)); assertEquals("two at once", Turn.FULL, b.ask("c", t0))
        b.release("b"); assertEquals(Turn.START, b.ask("c", t0 + 1L))
        b.finish("a", t0 + 100L, 3); b.finish("c", t0 + 100L, 3)
        for (m in listOf("d", "e")) { assertEquals(Turn.START, b.ask(m, t0 + 200L)); b.finish(m, t0 + 300L, 3) }
        assertEquals("four a minute", Turn.FULL, b.ask("f", t0 + 400L)); assertEquals(Turn.START, b.ask("f", t0 + 60_300L))
    }

    private fun src(path: String) = listOf("src/main/kotlin/com/lifecyclebot", "app/src/main/kotlin/com/lifecyclebot", "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot")
        .map { File(it, path) }.first { it.isFile }.readText()

    /** HRgXGX rose 10.6 % in 60 s on polled prices while its tape was silent; 7n5JXL had its trades on file and really had two buys. */
    @Test fun a_price_that_moved_unheard_is_asked_about_and_a_heard_quiet_coin_is_not() {
        fun read(pct: Double, source: String) = ChartDirection9607.Read9607(ChartDirection9607.stateOf9609(pct, pct), pct, pct, 60_000L, 44, source, 5_000L)
        assertTrue(ChartDirection9607.unheardMove9760(read(10.6, ChartDirection9607.MARKS_SOURCE_9609)))
        assertFalse(ChartDirection9607.unheardMove9760(read(0.0, ChartDirection9607.MARKS_SOURCE_9609)))
        assertFalse(ChartDirection9607.unheardMove9760(read(9.9, ChartDirection9607.TAPE_SOURCE_9609)))
        assertFalse(ChartDirection9607.unheardMove9760(read(Double.NaN, ChartDirection9607.MARKS_SOURCE_9609)))
    }

    @Test fun reading_trades_allows_no_buy() {
        val wave = ChartDirection9607.Wave9735(2, 5.0, 0.0, Double.NaN, Double.NaN)
        assertEquals(ChartDirection9607.NO_BUYERS_REASON_9735, ChartDirection9607.waveWait9735(wave, 0.5))
        val h = src("engine/truth/HeliusSwapCandles7819.kt")
        val read = h.substringAfter("private fun readTrades9760(").substringBefore("     * V5.0.8418 — the free pass")
        assertTrue("history, never live demand", read.contains("tapeBackfill8307(mint, prints, market)") && h.contains("backfill9515 = true"))
        assertTrue(h.contains("reserveStage9727(HeliusCreditEconomy7881.Consumer.SWAP_CANDLES, 100.0, nowMs)"))
        val ask = src("engine/DataOrchestrator.kt").substringAfter("askTrades9757 = { mint ->").substringBefore("val c = cfg()")
        assertTrue(ask.indexOf("requestTrades9760(") in 1 until ask.indexOf("geckoTradesFallback8285("))
    }
}
