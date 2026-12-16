package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerChart9521
import com.lifecyclebot.engine.truth.RunnerChart9521.Print
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 5.0.9521 (R146): the fold of one coin's own prints into its chart, the saved line and the report row.
 *
 * Every tape below is made up for the test. None is the real path of 6LfDEx, XRPUP or any other coin: the reports held on
 * 14 Dec carry no path for them, and their prints are only on the phone. These tests prove the fold, not a coin.
 */
class Aate9521RunnerChartTest {
    private val t0 = 1_797_000_000_000L
    private val p0 = 2.8e-8

    private fun p(sec: Double, x: Double, buy: Boolean = true, sol: Double = 0.1, lagMs: Long = 400L, wallet: String = "") =
        Print(t0 + (sec * 1000).toLong(), p0 * x, buy, sol, t0 + (sec * 1000).toLong() + lagMs, wallet)

    /** A made-up runner: opens, dips to 0.9x at 12 s, climbs to 57x at 852 s, fades to 12x by 3 h. First heard live at +7 s. */
    private fun runnerTape(): List<Print> {
        val out = ArrayList<Print>()
        out.add(Print(t0, p0, true, 0.5, t0 + 600_000L, "creatorBuy"))          // backfilled: received 10 min late
        out.add(p(1.0, 1.02, lagMs = 500_000L)); out.add(p(3.0, 1.05, lagMs = 500_000L))
        out.add(p(7.0, 1.00, lagMs = 0L, wallet = "w1"))                          // first print heard live
        out.add(p(9.0, 0.95, buy = false, sol = 0.2))
        out.add(p(12.0, 0.90, buy = false, sol = 0.3))
        out.add(p(13.0, 0.92, wallet = "w2"))
        for (i in 0 until 40) out.add(p(20.0 + i * 20, 1.0 + i * 1.4, wallet = "w${3 + i}"))   // up to 55.6x at 800 s
        out.add(p(852.0, 57.0)); out.add(p(853.0, 60.0)); out.add(p(853.5, 57.0))             // wick 60x inside the bar that closes 57x
        out.add(p(900.0, 40.0, buy = false, sol = 2.0))
        out.add(p(3_700.0, 20.0, buy = false, sol = 1.0))
        out.add(p(10_800.0, 12.0, buy = false, sol = 0.5))
        return out
    }

    @Test
    fun bars_are_one_second_at_the_start_and_coarser_as_the_coin_ages() {
        assertEquals(1, RunnerChart9521.barWidth9521(0)); assertEquals(1, RunnerChart9521.barWidth9521(299))
        assertEquals(10, RunnerChart9521.barWidth9521(300)); assertEquals(10, RunnerChart9521.barWidth9521(3_599))
        assertEquals(60, RunnerChart9521.barWidth9521(3_600)); assertEquals(60, RunnerChart9521.barWidth9521(21_599))
        assertEquals(300, RunnerChart9521.barWidth9521(21_600)); assertEquals(300, RunnerChart9521.barWidth9521(RunnerChart9521.SPAN_SEC - 1))
        assertEquals(17, RunnerChart9521.barStart9521(17)); assertEquals(850, RunnerChart9521.barStart9521(853))
        assertEquals(3_660, RunnerChart9521.barStart9521(3_700)); assertEquals(21_600, RunnerChart9521.barStart9521(21_899))
    }

    @Test
    fun a_runner_tape_folds_to_its_own_peak_low_and_flow() {
        val c = RunnerChart9521.fold("MINT", runnerTape(), born = t0 - 2_000L, nowMs = t0 + 4 * 3_600_000L)!!
        assertEquals(t0, c.t0); assertEquals(p0, c.p0, 0.0)
        assertEquals(runnerTape().size, c.prints)
        assertEquals(c.prints, c.buyCount + c.sellCount)
        assertEquals(5, c.sellCount)
        assertEquals(0.2 + 0.3 + 2.0 + 1.0 + 0.5, c.sellSolTotal, 1e-9)
        assertEquals(850, c.peakSec); assertEquals(57.0, c.peakX, 1e-9)       // the 10 s bar 850-859 closes at 57x
        assertEquals(60.0, c.wickX, 1e-9)                                      // and printed 60x inside it
        assertEquals(12, c.lowSec); assertEquals(0.90, c.lowX, 1e-9)
        assertEquals(10_800, c.endSec); assertEquals(12.0, c.endX, 1e-9)
        assertFalse(c.final)
    }

    @Test
    fun the_run_is_measured_from_five_seconds_after_the_bot_heard_the_coin() {
        val c = RunnerChart9521.fold("MINT", runnerTape(), 0L, t0 + 4 * 3_600_000L)!!
        assertEquals(t0 + 7_000L, c.heard)                                     // the backfilled prints before it were not heard live
        assertEquals(7 + RunnerChart9521.RUN_AFTER_HEARD_SEC, c.runFrom)
        assertEquals(12, c.runLowSec); assertEquals(0.90, c.runLowX, 1e-9)
        assertEquals(850, c.runHighSec)
        assertEquals(57.0 / 0.90, c.runX, 1e-6)
    }

    @Test
    fun a_pump_before_the_bot_heard_the_coin_is_not_a_run_it_could_have_bought() {
        val tape = listOf(Print(t0, p0, true, 1.0, t0 + 900_000L), Print(t0 + 2_000L, p0 * 30, true, 1.0, t0 + 900_000L),
            Print(t0 + 60_000L, p0 * 30, true, 0.1, t0 + 60_300L), Print(t0 + 120_000L, p0 * 31, true, 0.1, t0 + 120_300L),
            Print(t0 + 300_000L, p0 * 29, false, 0.1, t0 + 300_300L))
        val c = RunnerChart9521.fold("MINT", tape, 0L, t0 + 3_600_000L)!!
        assertEquals(30.0, c.peakX, 1.01)
        assertEquals(65, c.runFrom)
        assertTrue("run after first heard was ${c.runX}", c.runX < 1.1)
    }

    @Test
    fun a_dump_is_not_a_run() {
        val tape = listOf(p(0.0, 1.0), p(5.0, 10.0), p(10.0, 10.5), p(30.0, 1.0, buy = false), p(40.0, 1.2), p(50.0, 0.4, buy = false))
        val c = RunnerChart9521.fold("MINT", tape, 0L, t0 + 3_600_000L)!!
        assertEquals(10.5, c.peakX, 1e-9)
        assertTrue("run was ${c.runX}", c.runX < 1.3)                           // from +5 s on: 10x -> 10.5x, then 1.0x -> 1.2x
    }

    @Test
    fun a_coin_never_heard_live_has_its_run_measured_from_its_first_print() {
        val tape = listOf(Print(t0, p0, true, 0.1), Print(t0 + 10_000L, p0 * 5, true, 0.1))
        val c = RunnerChart9521.fold("MINT", tape, 0L, t0 + 60_000L)!!
        assertEquals(0L, c.heard); assertEquals(0, c.runFrom); assertEquals(5.0, c.runX, 1e-9)
    }

    @Test
    fun a_reader_standing_at_a_second_never_sees_a_bar_that_is_still_open() {
        val tape = listOf(p(0.0, 1.0), p(301.0, 2.0), p(308.0, 3.0), p(312.0, 4.0))
        val c = RunnerChart9521.fold("MINT", tape, 0L, t0 + 3_600_000L)!!
        assertEquals(1.0, c.closeAt(0), 0.0)
        assertEquals(1.0, c.closeAt(305), 0.0)                                  // the 300-309 bar is still open at 305
        assertEquals(3.0, c.closeAt(309), 0.0)
        assertEquals(3.0, c.closeAt(315), 0.0)                                  // the 310-319 bar is still open
        assertEquals(4.0, c.closeAt(319), 0.0)
        assertTrue(RunnerChart9521.fold("MINT", listOf(p(400.0, 1.0)), 0L, t0 + 3_600_000L)!!.closeAt(-1).isNaN())
        val f = c.flow(300, 310)
        assertEquals(2, f.buys); assertEquals(0, f.sells); assertEquals(0.2, f.buySol, 1e-9)
    }

    @Test
    fun prints_with_no_real_price_or_past_the_first_day_are_not_folded_and_order_does_not_matter() {
        val good = listOf(p(5.0, 2.0), p(0.0, 1.0), p(2.0, 1.5))
        val junk = listOf(Print(t0 + 1_000L, 0.0, true, 1.0), Print(t0 + 1_500L, Double.NaN, true, 1.0),
            Print(t0 + RunnerChart9521.SPAN_SEC * 1000L, p0 * 99, true, 1.0), Print(t0 + 3_000L, p0 * 1.7, true, Double.NaN))
        val c = RunnerChart9521.fold("MINT", good + junk, 0L, t0 + 2 * RunnerChart9521.SPAN_SEC * 1000L)!!
        assertEquals(4, c.prints)                                               // the NaN-size print still counts as a trade, with 0 SOL
        assertEquals(0.3, c.buySolTotal, 1e-9)
        assertEquals(2.0, c.peakX, 1e-9); assertEquals(5, c.endSec)
        assertTrue(c.final)
        assertNull(RunnerChart9521.fold("MINT", junk.take(2), 0L, t0))
    }

    @Test
    fun the_first_twenty_distinct_buyers_are_kept_once_each() {
        val tape = ArrayList<Print>()
        for (i in 0 until 30) { tape.add(p(i.toDouble(), 1.0 + i * 0.01, wallet = "w$i", sol = 0.1 + i)); tape.add(p(i + 0.5, 1.0, wallet = "w$i")) }
        tape.add(p(40.0, 1.0, buy = false, wallet = "seller"))
        val c = RunnerChart9521.fold("MINT", tape, 0L, t0 + 60_000L)!!
        assertEquals(RunnerChart9521.MAX_BUYERS, c.buyers.size)
        assertEquals("w0", c.buyers[0].wallet); assertEquals("w19", c.buyers[19].wallet)
        assertEquals(19, c.buyers[19].sec); assertEquals(19.1, c.buyers[19].sol, 1e-9)
    }

    @Test
    fun the_saved_line_reads_back_as_the_same_chart() {
        val notes = RunnerChart9521.Notes(symbol = "TEST", why = "BOT_RUNNER,TAPE_RUNNER", heardSec = 7, decisionSec = 12, detectedSec = 905,
            botPeakPct = 2124.0, lane = "EXPRESS", held = false, refused = "SOME_GATE",
            decisions = listOf(RunnerChart9521.Decision(12, "EXPRESS", "SETUP \"A\"", false)),
            trades = listOf(RunnerChart9521.OwnTrade(40, "BUY", "paper", 0.05, 0.0), RunnerChart9521.OwnTrade(900, "SELL", "paper", 0.05, 312.5)),
            creator = "creatorWallet")
        val c = RunnerChart9521.fold("MINT", runnerTape(), t0 - 2_000L, t0 + 4 * 3_600_000L, notes)!!
        val line = RunnerChart9521.json(c)
        assertFalse(line.contains('\n'))
        assertTrue(line.startsWith("{\"k\":\"" + RunnerChart9521.KIND + "\",\"v\":" + RunnerChart9521.VERSION + ","))
        val back = RunnerChart9521.parse(line)
        assertNotNull(back); back!!
        assertEquals(c.mint, back.mint); assertEquals(c.t0, back.t0); assertEquals(c.born, back.born); assertEquals(c.heard, back.heard)
        assertEquals(c.p0, back.p0, 0.0); assertEquals(c.final, back.final); assertEquals(c.asOf, back.asOf)
        assertEquals(c.bars, back.bars); assertEquals(c.prints, back.prints); assertEquals(c.buyCount, back.buyCount)
        assertTrue(c.sec.contentEquals(back.sec)); assertTrue(c.dur.contentEquals(back.dur))
        for (i in 0 until c.bars) { assertEquals(c.close[i], back.close[i], c.close[i] * 1e-4); assertEquals(c.buySol[i], back.buySol[i], 1e-4) }
        assertEquals(c.peakSec, back.peakSec); assertEquals(c.runLowSec, back.runLowSec); assertEquals(c.runX, back.runX, c.runX * 1e-3)
        assertEquals(c.buyers.size, back.buyers.size); assertEquals("w1", back.buyers[1].wallet)
        assertEquals("TEST", back.notes.symbol); assertEquals("BOT_RUNNER,TAPE_RUNNER", back.notes.why)
        assertEquals(7, back.notes.heardSec); assertEquals(12, back.notes.decisionSec); assertEquals(905, back.notes.detectedSec)
        assertEquals(2124.0, back.notes.botPeakPct, 1e-9); assertEquals("EXPRESS", back.notes.lane); assertEquals("SOME_GATE", back.notes.refused)
        assertEquals("SETUP \"A\"", back.notes.decisions[0].setup); assertFalse(back.notes.decisions[0].admitted)
        assertEquals("SELL", back.notes.trades[1].side); assertEquals(312.5, back.notes.trades[1].pnlPct, 1e-9)
        assertEquals("creatorWallet", back.notes.creator)
        assertNull(RunnerChart9521.parse("{\"k\":\"SOMETHING_ELSE\",\"v\":1}")); assertNull(RunnerChart9521.parse("not json"))
        val plain = RunnerChart9521.parse(RunnerChart9521.json(RunnerChart9521.fold("MINT", runnerTape(), 0L, t0 + 1L)!!))!!
        assertEquals(RunnerChart9521.NONE, plain.notes.heardSec); assertTrue(plain.notes.botPeakPct.isNaN())
        assertTrue(c.finalised().final); assertEquals(c.bars, c.finalised().bars)
    }

    @Test
    fun the_report_row_reads_one_coin_on_one_line() {
        val notes = RunnerChart9521.Notes(symbol = "TEST", why = "BOT_RUNNER", heardSec = 7, decisionSec = 12, detectedSec = 905, botPeakPct = 2124.0,
            lane = "EXPRESS", refused = "SOME_GATE", trades = listOf(RunnerChart9521.OwnTrade(900, "SELL", "paper", 0.05, 312.5)))
        val row = RunnerChart9521.row(RunnerChart9521.fold("MINT", runnerTape(), t0 - 2_000L, t0 + 4 * 3_600_000L, notes)!!)
        assertFalse(row.contains('\n'))
        for (part in listOf("  MINT TEST why=BOT_RUNNER final=0 botPeak=+2124% lane=EXPRESS held=0 refused=SOME_GATE", "born=+2s before first print",
            "heard=+7s firstDecision=+12s detected=+905s", "| atHeard x1.00 buys=4 sells=0", "| atDecision x0.90 buys=4 sells=2",
            "| peak x57.0@14m10s wick x60.0@14m10s lowBeforePeak x0.90@12s", "| run x63.3 from x0.90@12s to x57.0@14m10s (low taken from +12s)",
            "| end x12.0@3h", "| own SELL paper +15m x57.0 0.05SOL +312.5%", "| path 5s:x1.05:3b/0s:", " 15s:x0.92:2b/2s:0.20/0.50", " 4h:x12.0:0b/1s:0.00/0.50"))
            assertTrue("missing [$part] in $row", row.contains(part))
        val quiet = RunnerChart9521.row(RunnerChart9521.fold("MINT2", listOf(Print(t0, p0, true, 0.1)), 0L, t0 + 1L)!!)
        assertTrue(quiet, quiet.contains("born=UNKNOWN heard=NOT_LIVE")); assertTrue(quiet, quiet.contains("why=- final=0"))
        assertEquals("90s", RunnerChart9521.span(90)); assertEquals("2m", RunnerChart9521.span(120)); assertEquals("2h5m", RunnerChart9521.span(7_500))
        assertEquals("1.2346", RunnerChart9521.x5(1.23456)); assertEquals("57", RunnerChart9521.x5(57.0)); assertEquals("0.000012346", RunnerChart9521.x5(0.0000123456))
        assertEquals("0.42", RunnerChart9521.sol4(0.42)); assertEquals("3", RunnerChart9521.sol4(3.00001)); assertEquals("0", RunnerChart9521.sol4(0.00001))
    }

    private fun RunnerChart9521.Watch.one(t: Long, p: Double) = noteSpan(1, t, t, p, p, p, p)

    @Test
    fun a_stretch_of_tape_read_as_one_line_counts_only_what_happened_in_order() {
        val pump = RunnerChart9521.Watch(t0)                                     // 25 prints in one stretch: opens at 1, tops at 6, ends at 2
        pump.noteSpan(25, t0, t0 + 600_000L, p0, p0 * 2, p0 * 0.9, p0 * 6)
        assertTrue("the high came after the first print", pump.looksLikeRunner(4.0)); assertEquals(25, pump.n); assertEquals(t0 + 600_000L, pump.last)
        val dump = RunnerChart9521.Watch(t0)                                     // opens at its high of 10, ends at its low of 1
        dump.noteSpan(40, t0, t0 + 600_000L, p0 * 10, p0, p0, p0 * 10)
        assertFalse("high then low inside one stretch is a fall", dump.looksLikeRunner(4.0))
        dump.noteSpan(30, t0 + 700_000L, t0 + 900_000L, p0 * 1.1, p0 * 3, p0 * 1.1, p0 * 5)
        assertTrue("a later stretch's high over the earlier low is a run", dump.looksLikeRunner(4.0)); assertEquals(70, dump.n)
        val recover = RunnerChart9521.Watch(t0)                                  // dips to 0.2 and ends at 1: last over low is 5x
        recover.noteSpan(30, t0, t0 + 60_000L, p0, p0, p0 * 0.2, p0 * 1.05)
        assertTrue(recover.looksLikeRunner(4.0))
        val bad = RunnerChart9521.Watch(t0); bad.noteSpan(0, t0, t0, p0, p0, p0, p0); bad.noteSpan(5, t0, t0, p0, p0, Double.NaN, p0); bad.noteSpan(5, t0, t0, p0, p0, p0 * 2, p0)
        assertEquals("empty and unreadable stretches count nothing", 0, bad.n)
    }

    @Test
    fun the_running_count_flags_a_run_from_an_earlier_low_and_not_a_dump() {
        val up = RunnerChart9521.Watch(t0)
        for (i in 0 until 19) up.one(t0 + i * 1000L, p0 * (1.0 + i * 0.2))
        assertFalse("19 prints are not enough", up.looksLikeRunner(4.0))
        up.one(t0 + 19_000L, p0 * 4.8)
        assertTrue(up.looksLikeRunner(4.0)); assertEquals(t0, up.t0); assertEquals(t0 + 19_000L, up.last)
        val down = RunnerChart9521.Watch(t0)
        for (i in 0 until 30) down.one(t0 + i * 1000L, p0 * (10.0 - i * 0.3))
        assertFalse("a fall from 10x to 1.3x is not a run", down.looksLikeRunner(4.0))
        up.foldN = up.n; up.foldAt = t0 + 20_000L                                // folded, not kept
        assertFalse("no new print since the last look", up.looksLikeRunner(4.0))
        for (i in 0 until 10) up.one(t0 + 30_000L + i, p0 * 5)
        assertTrue("half as many prints again: look once more", up.looksLikeRunner(4.0))
        up.restart(t0 + 86_400_000L)
        assertEquals(0, up.n); assertFalse(up.looksLikeRunner(4.0))
        up.one(0L, Double.NaN); up.one(0L, 0.0); assertEquals(0, up.n)
    }

    @Test
    fun a_provisional_chart_is_folded_again_as_the_coin_ages_and_once_more_when_its_day_is_complete() {
        val min = 60_000L
        assertEquals(10 * min, RunnerChart9521.refreshEveryMs9521(5 * min)); assertEquals(30 * min, RunnerChart9521.refreshEveryMs9521(120 * min))
        assertEquals(120 * min, RunnerChart9521.refreshEveryMs9521(7 * 60 * min))
        assertFalse("folded 5 min ago", RunnerChart9521.refoldDue9521(t0 + 20 * min, t0, t0 + 15 * min, 100, 500))
        assertTrue("10 min on, more prints", RunnerChart9521.refoldDue9521(t0 + 26 * min, t0, t0 + 15 * min, 100, 500))
        assertFalse("10 min on, nothing new", RunnerChart9521.refoldDue9521(t0 + 26 * min, t0, t0 + 15 * min, 100, 100))
        assertTrue("no longer counted: fold on the clock alone", RunnerChart9521.refoldDue9521(t0 + 26 * min, t0, t0 + 15 * min, 100, -1))
        assertTrue("the day is complete: the final fold", RunnerChart9521.refoldDue9521(t0 + 24 * 60 * min, t0, t0 + 24 * 60 * min - 1, 100, 100))
    }

    @Test
    fun controls_are_picked_by_the_mint_alone_about_one_in_sixteen() {
        var picked = 0
        for (i in 0 until 16_000) if (RunnerChart9521.isControl9521("Mint${i}pump")) picked++
        assertTrue("picked $picked of 16000", picked in 800..1200)
        assertEquals(RunnerChart9521.isControl9521("6LfDExcrN6Z64AXnwYzgmC3HLofpXxx7iavaUT6bpump"), RunnerChart9521.isControl9521("6LfDExcrN6Z64AXnwYzgmC3HLofpXxx7iavaUT6bpump"))
        assertEquals(20, RunnerChart9521.MIN_PRINTS); assertEquals(16, RunnerChart9521.CONTROL_ONE_IN)
        assertEquals(30_000L, RunnerChart9521.LIVE_LAG_MS); assertEquals(12, RunnerChart9521.MAX_NOTES)
    }
}
