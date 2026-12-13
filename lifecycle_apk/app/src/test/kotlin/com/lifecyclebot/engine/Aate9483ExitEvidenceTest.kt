package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EconomicEventSchema6464 as E
import com.lifecyclebot.engine.truth.EconomicScorecard9037 as Card
import com.lifecyclebot.engine.truth.ExitEvidence9483 as Evidence
import com.lifecyclebot.engine.truth.ExitRegret7752 as Regret
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

class Aate9483ExitEvidenceTest {
    @Test fun trailingProfitDoesNotTeachTheLossStop() {
        fun kind(s: String) = Evidence.kind(Regret.family(s))
        for (s in listOf("COINEXIT_9452_STOP_FLOOR_TRAIL_R12_50PK_35PCT", "RAPID_TRAILING_STOP",
                "RUNNER_GREEN_FLOOR_8363_25PK_10PCT", "TICK_PROFIT_LOCK_peak10_now5"))
            assertEquals(Evidence.Kind.PROFIT, kind(s))
        assertEquals(Evidence.Kind.LOSS_STOP, kind("COINEXIT_9452_HARD_STOP_R15_-15PCT"))
        assertEquals(Evidence.Kind.SAFETY, kind("RAPID_HARD_FLOOR_STOP"))
        assertEquals(Evidence.Kind.OTHER, kind("MANUAL"))
        // Quote corroboration still recognises the trigger as protective.
        assertTrue(Regret.isStopFamily7925("STOP_FLOOR_TRAIL"))
    }

    @Test fun lateCallbacksCannotBackfillEarlierWindows() {
        val due = 1_800_000L
        val grace = 300_000L
        assertFalse(Evidence.inWindow(due - 1, due, grace))
        assertTrue(Evidence.inWindow(due, due, grace))
        assertTrue(Evidence.inWindow(due + grace, due, grace))
        assertFalse(Evidence.inWindow(due + grace + 1, due, grace))
        assertFalse(Evidence.inWindow(due + 55 * 60_000, due, grace))
        assertFalse(Evidence.fresh(due, due + 1, grace))
        assertFalse(Evidence.fresh(due, 0L, grace))
    }

    private val buy = E.Buy(10, "live", "p", "m", "tok", "b", 1.0, 0.0, BigInteger.TEN, 1.0)
    private val part = E.Sell(20, "live", "p", "m", "tok", "a", true, BigInteger.valueOf(4),
        0.4, 0.60, 0.0, 0.60, 0.20, 50.0, BigInteger.valueOf(6), 0.6)
    private val last = E.Sell(30, "live", "p", "m", "tok", "z", false, BigInteger.valueOf(6),
        0.6, 0.65, 0.0, 0.65, 0.05, 100.0 / 12, BigInteger.ZERO, 0.0)

    @Test fun onlyTheFinalSaleMovesWithTheLaterMark() {
        val share = Evidence.finalShare("p", "m", listOf(buy, part, last, last.copy(positionId = "reentry"),
            last.copy(mode = "paper")))!!
        assertEquals(0.52, share, 1e-9)
        assertEquals(90.0, Evidence.markedHold(25.0, 100.0, share)!!, 1e-9)
        assertEquals(-7.5, Evidence.markedHold(25.0, -50.0, share)!!, 1e-9)
        assertEquals(150.0, Evidence.markedHold(25.0, 100.0, 1.0)!!, 1e-9)
        assertNull(Evidence.markedHold(25.0, Double.NaN, share))
    }

    @Test fun incompleteOrConflictingReceiptsStayUnresolved() {
        for (events in listOf(listOf(buy, last), listOf(buy, part), listOf(buy, part, last, last),
            listOf(buy, part.copy(mint = "elsewhere"), last), listOf(buy, part, last.copy(atMs = 15)),
            listOf(buy, part, last.copy(netProceedsSol = Double.NaN))))
            assertNull(Evidence.finalShare("p", "m", events))
    }

    @Test fun smallWinnersFlatsAndUnknownsAreNotTargetWins() {
        fun r(sol: Double, pct: Double, proof: String = "LIVE_FINALIZED") =
            Card.Row9037(1L, sol, pct, Double.NaN, proof)
        val c = Card.card9037(listOf(r(1.0, 5.0), r(1.0, 25.0), r(1.0, 200.0), r(1.0, 1100.0),
            r(-1.0, -10.0), r(0.0, 0.0), r(Double.NaN, 30.0), r(-1.0, 80.0), r(1.0, 100.0, "UNVERIFIED")))
        val v = c.payoff9483
        assertEquals(4, v.wins)
        assertEquals(332.5, v.meanWin, 1e-9)
        assertEquals(-10.0, v.meanLoss, 1e-9)
        assertEquals(1, v.flats)
        assertEquals(2, v.unresolved)
        assertEquals(1, v.below25)
        assertEquals(2, v.target)
        assertEquals(1, v.above200)
        assertTrue(Card.cardLine9037("live", c).contains("wins25to200Inclusive=2"))
    }
}
