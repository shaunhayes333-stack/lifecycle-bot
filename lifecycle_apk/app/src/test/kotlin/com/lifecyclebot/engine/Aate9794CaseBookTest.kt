package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CaseBook9794 as B
import com.lifecyclebot.engine.truth.CaseBook9794.Case
import com.lifecyclebot.engine.truth.CaseBook9794.Facts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9794 (R257) — the historical wait, size and room calculations remain available for comparison; the run check names what got worse. */
class Aate9794CaseBookTest {
    private val f = Facts(3.0, 20.0, 1.5, 60.0, 3.0)
    private fun case(m: String, net: Double, peak: Double, dip: Double = Double.NaN, at: Long = 1_000L, setup: String = "LAUNCH_CONTINUATION",
                     facts: Facts = f, pos: String = "LIVE:$m:42960:1") =
        Case(m, "MOONSHOT", setup, at, facts, pos, at + 60_000L, peak, net, dip)

    @Test fun everyNearestStoppedWaits() {
        // 3iJ4r3mU -21.4 and 7wz5sqAY -20.2 (peak -4.1): the next LAUNCH_CONTINUATION buy waits, naming both
        val d = B.decide9794(listOf(case("3iJ4r3mUxx", -21.4, 1.0), case("7wz5sqAYxx", -20.2, -4.1)))
        assertTrue(d.wait)
        assertTrue(d.reason, d.reason.contains("3iJ4r3mU-21.4") && d.reason.contains("7wz5sqAY-20.2"))
        assertFalse("one coin is not enough", B.decide9794(listOf(case("3iJ4r3mUxx", -21.4, 1.0))).wait)
    }

    @Test fun failuresShrinkTheStakeAndRunsGiveItBack() {
        // 7bRtEPhE -18.5 (failed) and AbBkpmV3 +5.3 (neither): CBXQ4kVP is bought at three quarters
        assertEquals(0.75, B.decide9794(listOf(case("7bRtEPhExx", -18.5, 2.0), case("AbBkpmV3xx", 5.3, 9.0))).sizeMult, 1e-9)
        // 6uhpRe8U -6.4 (failed) and 4AHTwzXa +14.5 (peak 33.8, ran): full size
        assertEquals(1.0, B.decide9794(listOf(case("6uhpRe8Uxx", -6.4, -3.7), case("4AHTwzXaxx", 14.5, 33.8))).sizeMult, 1e-9)
        assertEquals("never under half", 0.5, B.decide9794(listOf(case("a", -9.0, 1.0), case("b", -9.0, 1.0), case("c", 2.0, 4.0))).sizeMult, 1e-9)
    }

    @Test fun roomIsTheDeepestDipANearestWinnerSurvived() {
        // ywrgG12D dipped -15 % on its way to 3.4x: the next coin like it gets 17 % room
        val d = B.decide9794(listOf(case("ywrgG12Dxx", 3.1, 243.0, -15.0), case("2Ti4j41gxx", 12.8, 30.0, -4.0)))
        assertEquals(17.0, d.roomPct, 1e-9)
        assertEquals("the stake risks no more SOL at the wider stop", 0.1 * 15.0 / 17.0, B.sized9794(0.1, d, 0.01), 1e-12)
        // a nearest coin that dipped as deep and failed takes the room away
        assertTrue(B.decide9794(listOf(case("ywrgG12Dxx", 3.1, 243.0, -15.0), case("2CFufWCFxx", -21.5, 2.0, -33.0))).roomPct.isNaN())
        assertEquals(25.0, B.decide9794(listOf(case("a", 50.0, 300.0, -40.0), case("b", 30.0, 60.0, -2.0))).roomPct, 1e-9)
        assertEquals("the sealed minimum is never cut", 0.02, B.sized9794(0.03, B.decide9794(listOf(case("a", -9.0, 1.0), case("b", -9.0, 1.0), case("c", 2.0, 4.0))), 0.02), 1e-12)
    }

    @Test fun theNearestAreOfTheSameSetupAndNearestOnTheCoinsFacts() {
        val far = Facts(600.0, 1.0, -3.0, 10.0, 1.0)
        val book = listOf(case("near1xxxx", -9.0, 1.0), case("far1xxxxx", 40.0, 90.0, facts = far),
            case("other1xxx", 40.0, 90.0, setup = "MICRO_FLAG"), case("near2xxxx", -8.0, 2.0), case("near3xxxx", -7.0, 2.0))
        val n = B.nearest9794(book, "LAUNCH_CONTINUATION", f, 10_000_000L)
        assertEquals(listOf("near1xxxx", "near2xxxx", "near3xxxx").sorted(), n.map { it.mint }.sorted())
        assertTrue(B.distance9794(f, f) == 0.0)
        assertTrue(B.distance9794(Facts(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN), f).isInfinite())
    }

    @Test fun theDipBeforeThePeakIgnoresTheFallAfterIt() {
        assertEquals(-15.0, B.dipBeforePeak9794(listOf(0L to 0f, 60L to -15f, 300L to 243f, 400L to -40f)), 1e-6)
        assertTrue(B.dipBeforePeak9794(emptyList()).isNaN())
    }

    @Test fun theRunCheckNamesWhatGotWorse() {
        val before = listOf(case("8LfGm2V7xx", 42.4, 50.0, pos = "LIVE:8LfGm2V7:48052:1", at = 1_000_000L), case("CLuLCwPtxx", -4.3, 1.0, pos = "LIVE:CLuLCwPt:48052:2", at = 1_600_000L))
        val now = listOf(case("4VGwosqWxx", -12.7, 1.0, pos = "LIVE:4VGwosqW:45103:1", at = 9_000_000L), case("8LfGm2V7xy", -10.7, 1.0, pos = "LIVE:8LfGm2V7:45103:2", at = 9_600_000L))
        val line = B.runCheck9794(before + now)
        assertTrue(line, line.contains("TOP_WIN_SMALLER") && line.contains("WORST_LOSS_DEEPER") && line.contains("FEWER_WINS") && line.contains("MORE_LOSSES"))
        assertTrue(line, line.contains("4VGwosqW-12.7") && line.contains("8LfGm2V7+42.4"))
        assertTrue(B.runCheck9794(before).contains("needs two"))
    }

    @Test fun aCaseSurvivesTheFile() {
        val c = case("ywrgG12Dxx", 3.1, 243.0, -15.0)
        assertEquals(c, B.decode9794(B.encode9794(c)))
        assertNull(B.decode9794("not json"))
    }

    @Test fun otherMintsCannotVetoResizeOrWidenTheNextPosition() {
        val lost = case("A", -21.4, 1.0)
        val votes = listOf(
            B.decide9794(listOf(lost, case("B", -20.2, -4.1))),
            B.decide9794(listOf(lost, case("C", 5.3, 9.0))),
            B.decide9794(listOf(case("D", 3.1, 243.0, -15.0), case("E", 12.8, 30.0, -4.0))))
        assertTrue(votes[0].wait)
        assertEquals(0.75, votes[1].sizeMult, 0.0)
        assertEquals(17.0, votes[2].roomPct, 0.0)
        for (vote in votes) {
            val live = B.advisory9880(vote)
            assertFalse(live.wait)
            assertTrue(live.roomPct.isNaN())
            assertEquals(0.024, B.sized9794(0.024, live, 0.01), 0.0)
            assertEquals(vote.nearest, live.nearest)
            assertEquals("RESEARCH_ONLY " + vote.reason, live.reason)
        }
    }

    @Test fun liveDecisionRecordsTheLosingComparisonAndReturnsNeutral() {
        B.resetForTest9794()
        try {
            // The synthetic clock is inside the first maintenance interval. The test reads the two closed records directly.
            B.addForTest9794(case("LOSS_A", -21.4, 1.0, at = 100L).copy(closedAtMs = 200L))
            B.addForTest9794(case("LOSS_B", -20.2, -4.1, at = 200L).copy(closedAtMs = 300L))
            val ts = com.lifecyclebot.data.TokenState(mint = "OTHER_MINT_9880", symbol = "OTHER")
            val live = B.decide(ts, "MOONSHOT", "LAUNCH_CONTINUATION", 500L)
            assertEquals(2, live.nearest.size)
            assertTrue(B.decide9794(live.nearest).wait)
            assertFalse(live.wait)
            assertTrue(live.roomPct.isNaN())
            assertEquals(0.024, B.sized9794(0.024, live, 0.01), 0.0)
            assertTrue(B.line9794().contains("authority=RESEARCH_ONLY"))
            assertTrue(B.line9794().contains("CASEBOOK_9794_NEAREST_STOPPED"))
        } finally {
            B.resetForTest9794()
        }
    }

    @Test fun wired() {
        val fdg = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("if (case9794.wait) return TicketExec8304.fdgSizeZero8304(lane, case9794.reason)"))
        assertTrue(fdg.indexOf("CaseBook9794.decide(ts, lane,") < fdg.indexOf("val laneStake9725 ="))
        val exit = File("src/main/kotlin/com/lifecyclebot/engine/CoinExit9452.kt").readText()
        val book = File("src/main/kotlin/com/lifecyclebot/engine/truth/CaseBook9794.kt").readText()
        assertTrue(book.contains("return advisory9880(d)"))
        assertFalse(book.substringAfter("fun decide(ts:").substringBefore("fun line9794").contains("return d"))
        assertFalse(book.contains("roomByMint"))
        assertFalse(exit.contains("CaseBook9794."))
        assertTrue(exit.contains("seed9832(synchronized(ts.history) { ts.history.filter { it.ts < pos.entryTime }"))
        assertTrue(exit.contains("val own = risk9832(st.closes.toList(), floor9832)"))
        assertEquals(40.0, CoinExit9452.room9794(15.0, 40.0), 0.0)
        assertEquals("never narrowed", 18.0, CoinExit9452.room9794(18.0, 17.0), 0.0)
        assertEquals(15.0, CoinExit9452.room9794(15.0, Double.NaN), 0.0)
    }
}
