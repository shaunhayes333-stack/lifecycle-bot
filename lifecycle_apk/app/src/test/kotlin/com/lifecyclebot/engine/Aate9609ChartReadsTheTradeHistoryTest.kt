package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.ChartDirection9607.Read9607
import com.lifecyclebot.engine.truth.ChartDirection9607.State9607
import com.lifecyclebot.engine.truth.LaneAuthority8577
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9609 (R177 as rewritten) — owner, 18 Dec 02:34, on build 5.0.9607: "its blocking everything"; 02:35: "it pulls the
 * full token history when it draws the data per mint. theres no excuse".
 * The cases are the coins of his 02:33 report by shape: CT1ZRn (refused NO_CHART_YET with 32 prints on its tape, x12.0 in
 * its first 30 s), 4kFXFn and CdsnnU (no chart yet), 8hc8um (a polled mark that had not moved read "60s=+0.0%" at its
 * high), Cq7vDL (RED on two polled marks), the 95 + 9 armed launch fires the wait stopped, and the 24 buys the
 * authorizer's second read took back; with the falling and flat-at-the-high buys of 17 and 18 Dec the rule is kept for
 * (ALTSZN, 7JmUG1, 62d38G).
 */
class Aate9609ChartReadsTheTradeHistoryTest {
    private val now = 1_797_527_000_000L
    private val cd = ChartDirection9607

    private fun print(agoMs: Long, px: Double, pool: String = "") = TradeTape8100.Trade(now - agoMs, px, 0.5, true, pool = pool)
    private fun tape(vararg prints: TradeTape8100.Trade): ArrayDeque<TradeTape8100.Trade> {
        val q = ArrayDeque<TradeTape8100.Trade>()
        for (p in prints) q.addLast(p)
        return q
    }
    private fun marks(q: ArrayDeque<TradeTape8100.Trade>) = TradeTape8100.chartMarksOf9609(q, now, cd.SHORT_MS_9607, 300_000L,
        cd.LONG_MS_9607, 1_800_000L, cd.TAPE_MIN_SPAN_MS_9609)
    private fun read(q: ArrayDeque<TradeTape8100.Trade>) = cd.tapeRead9609(marks(q), now)

    /** CT1ZRn's shape: 32 prints in its first 30 s, from its first price to twelve times it. */
    private fun launchRun(): ArrayDeque<TradeTape8100.Trade> {
        val q = ArrayDeque<TradeTape8100.Trade>()
        for (i in 0 until 32) q.addLast(print(30_000L - i * 935L, 1.0e-7 * (1.0 + 11.0 * i / 31.0)))
        return q
    }

    @Test fun aCoinSecondsOldHasAChartFromItsFirstTrade() {
        val m = marks(launchRun())!!
        assertEquals(32, m.n)
        assertEquals("the reference of a coin younger than the window is its first trade", now - 30_000L, m.shortAtMs)
        assertEquals(now - 30_000L, m.longAtMs); assertEquals(1.0e-7, m.shortPx, 1e-15); assertEquals(1.2e-6, m.newestPx, 1e-13)
        val r = read(launchRun())!!
        assertEquals(State9607.GREEN, r.state); assertEquals(1100.0, r.shortPct, 0.01); assertEquals(1100.0, r.longPct, 0.01)
        assertEquals(cd.TAPE_SOURCE_9609, r.source); assertTrue(r.real); assertEquals(1_015L, r.newestAgeMs)
        assertNull("CT1ZRn is bought, at its own high and rising", cd.wait9607(r, 1.0))
        assertEquals("GREEN 60s=+1100.0% 5m=+1100.0% tape=32", r.compact)
        // what 9607 read for the same coin: the bot's polled candles, none yet
        val polled = cd.read9607(emptyList(), 1.2e-6, now)
        assertEquals(State9607.UNREAD, polled.state); assertFalse(polled.real)
        assertNull("a missing chart never makes a buy wait", cd.wait9607(polled, 1.0))
        assertEquals("UNREAD polled=0", polled.compact)
    }

    @Test fun theReferencesAreTheSameWhateverOrderTheHistoryArrivedIn() {
        // a replayed history lands after live prints of the same coin
        val inOrder = launchRun()
        val reversed = ArrayDeque<TradeTape8100.Trade>().also { q -> for (i in inOrder.indices.reversed()) q.addLast(inOrder[i]) }
        val a = marks(inOrder)!!; val b = marks(reversed)!!
        assertEquals(a.n, b.n); assertEquals(a.firstAtMs, b.firstAtMs); assertEquals(a.newestAtMs, b.newestAtMs)
        assertEquals(a.newestPx, b.newestPx, 0.0); assertEquals(a.shortAtMs, b.shortAtMs); assertEquals(a.shortPx, b.shortPx, 0.0)
        assertEquals(a.longAtMs, b.longAtMs); assertEquals(a.longPx, b.longPx, 0.0)
    }

    @Test fun anOlderCoinIsReadAgainstSixtySecondsAndFiveMinutesAgo() {
        // DCzzug / APKu58 shape: rising on both reads
        val rising = read(tape(print(400_000L, 1.00), print(61_000L, 1.05), print(10_000L, 1.07), print(1_000L, 1.08)))!!
        assertEquals(State9607.GREEN, rising.state); assertEquals(2.857, rising.shortPct, 0.01); assertEquals(8.0, rising.longPct, 0.01)
        assertEquals(61_000L, rising.refAgeMs); assertEquals(4, rising.marks); assertTrue(rising.real)
        // ALTSZN / 7JmUG1 shape: below the previous minute and below five minutes ago
        val falling = read(tape(print(400_000L, 1.10), print(61_000L, 1.05), print(1_000L, 1.00)))!!
        assertEquals(State9607.RED, falling.state); assertTrue(falling.real)
        assertEquals(cd.RED_REASON_9607, cd.wait9607(falling, 0.60))
        // 62d38G shape: flat at its own high
        val flat = read(tape(print(400_000L, 1.00), print(61_000L, 1.00), print(2_000L, 1.004)))!!
        assertEquals(State9607.MIXED, flat.state)
        assertEquals(cd.HIGH_REASON_9607, cd.wait9607(flat, 0.98)); assertNull(cd.wait9607(flat, 0.80))
        // a print older than five minutes with nothing between is the five minute reference, and the sixty second one is
        // the oldest print inside the window
        val gap = marks(tape(print(900_000L, 1.00), print(20_000L, 1.30), print(1_000L, 1.31)))!!
        assertEquals(now - 900_000L, gap.longAtMs); assertEquals(now - 20_000L, gap.shortAtMs)
        // prints older than half an hour are not this chart
        assertEquals(2, marks(tape(print(1_900_000L, 9.0), print(20_000L, 1.30), print(1_000L, 1.31)))!!.n)
    }

    @Test fun twoPoolsOfOneCoinNeverBlendIntoOneChart() {
        val q = tape(print(40_000L, 1.00, "A"), print(30_000L, 50.0, "B"), print(20_000L, 1.02), print(10_000L, 60.0, "B"), print(1_000L, 1.05, "A"))
        val m = marks(q)!!
        assertEquals("pool B's prints are not pool A's chart", 3, m.n)
        assertEquals(1.05, m.newestPx, 0.0); assertEquals(1.00, m.shortPx, 0.0)
        assertEquals(State9607.GREEN, read(q)!!.state)
    }

    @Test fun theTapeGivesNoReadWhenItCannotAndThenThePolledCandlesAreReadWithoutAWait() {
        assertNull(marks(ArrayDeque()))
        assertNull(cd.tapeRead9609(null, now))
        assertNull("one print is not a chart", read(tape(print(5_000L, 1.0))))
        assertNull("a tape gone quiet for over a minute is not the coin's chart now", read(tape(print(200_000L, 1.0), print(120_000L, 1.1), print(90_000L, 1.2))))
        val tooYoung = read(tape(print(2_000L, 1.0), print(1_000L, 1.5)))!!
        assertEquals("every print under 3 s old: no reference yet", State9607.UNREAD, tooYoung.state)
        assertFalse(tooYoung.real); assertNull(cd.wait9607(tooYoung, 1.0)); assertEquals("UNREAD tape=2", tooYoung.compact)
        // Cq7vDL: two prices made a RED read that then stood. Two prints never make a buy wait.
        val twoPrints = read(tape(print(10_000L, 1.0), print(1_000L, 0.7)))!!
        assertEquals(State9607.RED, twoPrints.state); assertFalse(twoPrints.real); assertNull(cd.wait9607(twoPrints, 0.5))
        assertEquals(3, cd.REAL_MIN_PRINTS_9609); assertEquals(60_000L, cd.TAPE_FRESH_MS_9609); assertEquals(3_000L, cd.TAPE_MIN_SPAN_MS_9609)
        // 8hc8um: the polled candles (9607's only source) read "60s=+0.0%" at its high. A polled read never waits.
        val polledFlat = cd.read9607(listOf(now - 300_000L to 1.00, now - 60_000L to 1.035), 1.035, now)
        assertEquals(State9607.MIXED, polledFlat.state); assertFalse(polledFlat.real); assertNull(cd.wait9607(polledFlat, 1.0))
        assertEquals("a polled read says it is polled, so the report can tell the two sources apart", cd.MARKS_SOURCE_9609, polledFlat.source)
        // One definition for both sources: green is up 1%+ on 60 s ago and not below 5 min ago; red is down 1%+ on both.
        assertEquals(State9607.GREEN, cd.stateOf9609(1.0, 0.0)); assertEquals(State9607.MIXED, cd.stateOf9609(1.0, -0.1))
        assertEquals(State9607.RED, cd.stateOf9609(-1.0, -1.0)); assertEquals(State9607.MIXED, cd.stateOf9609(-1.0, 0.5))
        assertEquals(State9607.MIXED, cd.stateOf9609(0.9, 5.0)); assertEquals(State9607.UNREAD, cd.stateOf9609(Double.NaN, 1.0))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
        assertFalse("no chart yet is not a reason any more", src.contains("UNREAD_REASON_9607") || src.contains("UNREAD_WAIT_MS_9607"))
        // superseded by V5.0.9705 — a steady read also counts, only past the coin's first hour
        assertTrue(src.contains("!read.real && !(pastFirstHour && read.steady9705) -> null"))
        assertTrue(src.contains("fun readOf9608(ts: TokenState, nowMs: Long): Read9607 = tapeOf9609(ts.mint, nowMs) ?: read9607(marks9607(ts), ts.lastPrice, nowMs)"))
        val adm = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(adm.contains("return done(Terminal8136.REFUSE, c.chartWait9607, true, c.selectedSetup)"))
    }

    @Test fun aBuyTheAdmissionTookIsNotTakenBackSecondsLaterForStallingAtItsHigh() {
        fun real(state: State9607, sPct: Double, lPct: Double) =
            Read9607(state, sPct, lPct, 60_000L, 12, cd.TAPE_SOURCE_9609, 2_000L)
        val flat = real(State9607.MIXED, 0.4, 6.0)
        val red = real(State9607.RED, -3.0, -3.0)
        assertEquals("never cleared: waits", cd.HIGH_REASON_9607, cd.wait9607(flat, 0.99, -1L))
        assertNull("cleared 4 s ago: the authorizer's second look is the same decision", cd.wait9607(flat, 0.99, 4_000L))
        assertNull(cd.wait9607(flat, 0.99, cd.CLEAR_HOLD_MS_9609))
        assertEquals("cleared longer ago than the hold: waits", cd.HIGH_REASON_9607, cd.wait9607(flat, 0.99, cd.CLEAR_HOLD_MS_9609 + 1L))
        assertEquals("a chart that has turned red waits whenever it cleared", cd.RED_REASON_9607, cd.wait9607(red, 0.99, 1_000L))
        assertEquals(15_000L, cd.CLEAR_HOLD_MS_9609)
    }

    @Test fun anArmedLaunchFireIsNotStoppedAndAModelPickStillIs() {
        for (reason in listOf(cd.HIGH_REASON_9607, "CANDIDATE_ADMISSION_8136_" + cd.HIGH_REASON_9607)) {
            assertTrue("launch fire passes: $reason", LaneAuthority8577.fireAdvisory9025(reason))
            assertFalse("a pick does not pass: $reason", LaneAuthority8577.pickAdvisory9022(reason))
            assertTrue("binding for a lane's own buy: $reason", LaneAuthority8577.binding8577(reason))
        }
        // the never-list still stops a fire
        assertFalse(LaneAuthority8577.fireAdvisory9025("SAFETY_REFUSED_8136"))
        assertFalse(LaneAuthority8577.fireAdvisory9025("LIFE_SPENT_9603"))
        val auth = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaneAuthority8577.kt").readText()
        // superseded by V5.0.9727 — a falling chart binds on a fire too; only the stall at the high stays advisory
        assertFalse(LaneAuthority8577.fireAdvisory9025(ChartDirection9607.RED_REASON_9607))
        assertTrue(LaneAuthority8577.fireAdvisory9025(ChartDirection9607.HIGH_REASON_9607))
        assertFalse(auth.substringAfter("private val PICK_NEVER_9022 = listOf(").substringBefore("\n\n").contains("CHART_NOT_GREEN"))
    }

    @Test fun greenCoinsAreLookedAtFirstAndTheRealTapeAnswersForAMint() {
        TradeTape8100.resetForTest8100()
        val t = System.currentTimeMillis()
        val green = "9609Green".padEnd(44, 'A'); val falling = "9609Falling".padEnd(44, 'A')
        for (i in 0 until 6) {
            TradeTape8100.note8100(green, 1.0e-7 * (1.0 + 0.2 * i), 0.4, true, t - 25_000L + i * 4_000L)
            TradeTape8100.note8100(falling, 1.0e-7 * (1.0 - 0.1 * i), 0.4, false, t - 25_000L + i * 4_000L)
        }
        assertTrue(cd.greenOnTape9609(green, t))
        assertFalse(cd.greenOnTape9609(falling, t))
        assertFalse("a coin the tape has never seen is not green", cd.greenOnTape9609("9609Unseen".padEnd(44, 'A'), t))
        assertNotNull(TradeTape8100.chartMarks9609(green, t, cd.SHORT_MS_9607, 300_000L, cd.LONG_MS_9607, 1_800_000L, cd.TAPE_MIN_SPAN_MS_9609))
        TradeTape8100.resetForTest8100()
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val first = bot.indexOf("addTier9302(green9609)")
        assertTrue("green coins go ahead of the fresh, unseen and cold tiers", first > 0 && first < bot.indexOf("addTier9302(balancedFresh)"))
        assertTrue(bot.contains("val cap9609 = ((budget - picked.size) / 2).coerceAtLeast(0)"))
        assertTrue(bot.contains("com.lifecyclebot.engine.truth.ChartDirection9607.greenOnTape9609(mint, now9609)"))
        cd.resetForTest9607()
        val section = cd.section(now)
        assertTrue(section, section.contains("greenFirst9609: passes=0 coinsPutFirst=0"))
        cd.noteGreenFirst9609(3); cd.noteGreenFirst9609(0)
        assertTrue(cd.section(now).contains("greenFirst9609: passes=1 coinsPutFirst=3"))
        cd.resetForTest9607()
    }
}
