package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExitEvidence9483
import com.lifecyclebot.engine.truth.ExitRegret7752
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9648 — the operator's sales of bot-opened positions are followed and, once graded, teach the runner bank. */
class Aate9648OperatorSalesTeachTest {
    private fun r(n: Int, realized: Double, hold: Double, after: Double, beat: Double) = ExitRegret7752.Read7877(n, realized, hold, after, beat)

    @Test fun onlyTheOperatorsSaleOfABotPositionIsADemonstration() {
        assertTrue(ExitEvidence9483.operatorOutcome9648("MANUAL", "DEX_PROFILES,SCANNER_DIRECT", 0.1022, 376.0))
        assertFalse("a bot exit", ExitEvidence9483.operatorOutcome9648("COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR", "SCANNER_DIRECT", 0.01, 14.0))
        assertFalse("a position the operator opened", ExitEvidence9483.operatorOutcome9648("MANUAL", "MANUAL", 0.1, 50.0))
        assertFalse("unsettled", ExitEvidence9483.operatorOutcome9648("MANUAL", "SCANNER_DIRECT", Double.NaN, 50.0))
        assertFalse("cash and return disagree", ExitEvidence9483.operatorOutcome9648("MANUAL", "SCANNER_DIRECT", -0.1, 50.0))
        assertFalse("the bot's own evidence still drops it", ExitEvidence9483.eligibleOutcome("MANUAL", 0.1, 50.0))
    }

    @Test fun theBankLevelNeedsGradedSalesThatBeatHolding() {
        assertEquals(5, ExitRegret7752.OPERATOR_MIN_N_9648); assertEquals(2, ExitRegret7752.OPERATOR_MIN_TAKES_9648)
        assertNull("too few graded", ExitRegret7752.operatorTakePct9648(r(4, 60.0, 10.0, -30.0, 0.0), r(3, 80.0, 10.0, -30.0, 0.0), null))
        assertNull("holding beat the sales", ExitRegret7752.operatorTakePct9648(r(6, 40.0, 90.0, 35.0, 0.7), r(4, 60.0, 120.0, 40.0, 0.7), null))
        assertNull("no green sale to take a level from", ExitRegret7752.operatorTakePct9648(r(6, -5.0, -20.0, -15.0, 0.1), r(1, 30.0, 0.0, -20.0, 0.0), null))
        assertEquals(60.0, ExitRegret7752.operatorTakePct9648(r(6, 40.0, 5.0, -25.0, 0.17), r(4, 60.0, 10.0, -30.0, 0.0), null)!!, 0.0)
        assertEquals("the lane's own green sales once it has two", 43.0,
            ExitRegret7752.operatorTakePct9648(r(6, 40.0, 5.0, -25.0, 0.17), r(4, 60.0, 10.0, -30.0, 0.0), r(2, 43.0, 0.0, -30.0, 0.0))!!, 0.0)
        assertEquals("never past +100 %", 100.0, ExitRegret7752.operatorTakePct9648(r(6, 150.0, 5.0, -25.0, 0.0), r(3, 159.0, 10.0, -30.0, 0.0), null)!!, 0.0)
        assertEquals("never under the bank's own arm", RunnerBank9499.ARM, ExitRegret7752.operatorTakePct9648(r(6, 9.0, 1.0, -25.0, 0.0), r(3, 12.0, 1.0, -30.0, 0.0), null)!!, 0.0)
    }

    @Test fun aTaughtRequestIsSentOnlyWhileItsLevelStillHolds() {
        val t = 1_800_000_000_000L
        assertTrue(RunnerBank9499.taughtStillDue9648(t, t, t + 2_000L, 61.0, 60.0))
        assertFalse("price fell back under the level", RunnerBank9499.taughtStillDue9648(t, t, t + 2_000L, 55.0, 60.0))
        assertFalse("an older request", RunnerBank9499.taughtStillDue9648(t + 3_000L, t, t + 4_000L, 61.0, 60.0))
        assertFalse("stale", RunnerBank9499.taughtStillDue9648(t, t, t + 16_000L, 61.0, 60.0))
        assertFalse("the proof was withdrawn", RunnerBank9499.taughtStillDue9648(t, t, t + 2_000L, 61.0, null))
    }

    @Test fun theOperatorsBooksNeverMoveTheBotsOwnRegret() {
        assertEquals(ExitEvidence9483.Kind.OTHER, ExitEvidence9483.kind(ExitRegret7752.OPERATOR_EXIT_9648))
        assertEquals(ExitEvidence9483.Kind.OTHER, ExitEvidence9483.kind(ExitRegret7752.OPERATOR_GREEN_9648))
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ExitRegret7752.kt").readText()
        val book = src.substringAfter("if (p.family == OPERATOR_EXIT_9648) {").substringBefore("continue")
        assertFalse(book.contains("byLane.getOrPut(p.lane)")); assertFalse(book.contains("SellOptimizationAI")); assertFalse(book.contains("PROFIT_8486"))
        val bank = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RunnerBank9499.kt").readText()
        assertTrue(bank.contains("val take = climbTake9786(lane)") && bank.contains("internal fun climbTake9786(lane: String?): Double = climbTakeOf9786(null)"))   // 9799: no pooled taught level (R261)
        assertTrue(bank.contains("sell(ts, FRACTION, PREFIX + p.markAtMs"))
    }
}
