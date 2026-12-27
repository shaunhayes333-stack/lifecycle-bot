package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607 as chart
import com.lifecyclebot.engine.truth.ChartTurn9727 as turns
import com.lifecyclebot.engine.truth.EarlyProbation9751 as early
import com.lifecyclebot.engine.truth.TradeTape8100 as tape
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Ordered, controlled executions. The trigger earns one ordinary re-look, never a trade. */
class AateProbationTradeWakeTest {
    private val t = 1_798_345_000_000L
    private val m = "ProbationTrade" + "x".repeat(24) + "pump"
    private val keys = mutableListOf<String>()
    private fun buy(ms: Long, sol: Double, px: Double = 1.04) = tape.note8100(m, px, sol, true, t + ms)
    private fun trade(ms: Long) = turns.onTrade(m, t + ms)
    private fun waitForMoney(ms: Long) {
        assertFalse(chart.moneyCame9751(m, t + ms))
        early.hold(m, t, t + ms)
        turns.refused(m, chart.EARLY_REASON_9751, t + ms)
    }
    private fun checkTrigger(ms: Long) {
        assertTrue(chart.moneyCame9751(m, t + ms))
        assertTrue(chart.leadingMinute9750(m, t + ms))
        assertNull(tape.onTape9737(m) { chart.signingWait9750(it, t + ms, false, true, 0.8, -1L) })
    }
    @Before fun start() {
        reset()
        turns.dispatchGreen = { mint, wake ->
            assertEquals(m, mint)
            keys += wake.key
            wake.taken()
        }
        buy(0L, 13.3, 1.0)
    }
    @After fun reset() {
        turns.resetForTest()
        turns.moneyCame = chart::moneyCame9751
        early.resetForTest()
        tape.resetForTest8100()
    }

    @Test fun finalTradeJustAfterRefusalGetsItsOnlyLook() {
        buy(4_000L, 1.75)
        waitForMoney(5_000L)
        buy(5_001L, 0.25)
        checkTrigger(5_001L)
        assertTrue("the 2 SOL threshold crossed a millisecond after refusal", trade(5_001L))
        assertFalse(trade(6_001L))
        assertEquals(listOf("$m|9727|${t + 5_000L}|1"), keys)
    }

    @Test fun failedReadDoesNotHideTheFinalBuyInTheSameBurst() {
        waitForMoney(1_000L)
        buy(4_000L, 1.875)
        assertFalse(trade(4_000L))
        buy(4_001L, 0.125)
        checkTrigger(4_001L)
        assertTrue("the last trade can be inside the chart read interval", trade(4_001L))
        assertEquals(1, keys.size)
    }

    @Test fun threeActualBuysMayFinishAfterTheMoneyInTheSameMillisecond() {
        waitForMoney(1_000L)
        buy(4_000L, 2.0)
        assertTrue(chart.moneyCame9751(m, t + 4_000L))
        assertFalse("two buys do not qualify", trade(4_000L))
        buy(4_000L, 0.25)
        checkTrigger(4_000L)
        assertTrue(trade(4_000L))
        assertEquals(1, keys.size)
    }

    @Test fun onlyTheNewLiveExecutionCanFinishTheBurst() {
        waitForMoney(1_000L)
        val seen = mutableListOf<Long>()
        tape.setOnExecutedTrade { mint, row ->
            seen += row.atMs
            turns.onTrade(mint, row.recvMs)
        }
        fun record(ms: Long, amount: Double, id: String, backfill: Boolean = false) =
            tape.note8285(m, 1.04, amount, amount / 1.04, true, "pumpportal",
                signature = id, eventMs = t + ms, recvMs = t + ms,
                witness8750 = com.lifecyclebot.engine.truth.PrintWitness8750.Verdict.WITNESSED, backfill9515 = backfill)
        assertTrue(record(2_000L, 3.0, "historical", backfill = true))
        assertTrue(record(4_000L, 1.75, "initial"))
        assertFalse(record(4_000L, 1.75, "initial"))
        assertTrue(keys.isEmpty())
        assertTrue(record(4_001L, 0.25, "final"))
        assertEquals(listOf(t + 4_000L, t + 4_001L), seen)
        checkTrigger(4_001L)
        assertEquals(1, keys.size)
    }

    @Test fun openerQuotesOtherMintsSellsAndExpiredHoldsDoNotBuyAReview() {
        waitForMoney(100L)
        buy(2_999L, 30.0)
        assertFalse(trade(2_999L))
        buy(3_000L, 1.75)
        assertFalse(trade(3_000L))
        tape.notePrice8169(m, 2.0, "curve", t + 3_001L)
        tape.note8100(m + "other", 2.0, 50.0, true, t + 3_002L)
        tape.note8100(m, 1.02, 1.0, false, t + 3_003L)
        assertFalse(trade(3_003L))
        buy(3_004L, 1.0)
        assertFalse(trade(3_004L))
        assertTrue(early.holds(m, t + 3_004L))
        buy(3_600_101L, 10.0)
        assertFalse(trade(3_600_101L))
        assertTrue(keys.isEmpty())
    }

    @Test fun rejectedDispatchKeepsTheNormalBackoffAndItsReservationKey() {
        waitForMoney(1_000L)
        buy(4_000L, 1.875)
        buy(4_001L, 0.125)
        turns.dispatchGreen = { _, w -> keys += w.key; w.retry() }
        assertFalse(trade(4_001L))
        assertEquals(1, keys.size)
        buy(4_002L, 0.05)
        assertFalse(trade(4_002L))
        assertEquals(1, keys.size)
        turns.dispatchGreen = { _, w -> keys += w.key; w.taken() }
        buy(4_501L, 0.05)
        assertTrue(trade(4_501L))
        assertEquals(keys.first(), keys.last())
    }
}
