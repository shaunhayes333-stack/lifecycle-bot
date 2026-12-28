package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.ChartDirection9607 as chart
import com.lifecyclebot.engine.truth.ChartTurn9727 as turns
import com.lifecyclebot.engine.truth.TradeTape8100 as tape
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Synthetic executions. A wake requests a full review and does not authorize a buy. */
class AateDemandBurstTest {
    private val t = 1_798_345_000_000L
    private val mint = "DemandBurst" + "x".repeat(32)
    private val calls = mutableListOf<String>()

    @Before fun setup() {
        reset()
        turns.dispatchGreen = { _, w -> calls += w.key; w.taken() }
    }

    @After fun reset() {
        turns.resetForTest()
        chart.resetForTest9607()
        tape.resetForTest8100()
        // V5.0.9848 — the coin's wallet flow too (R284, 5.0.9827): the burst test's walletless prints must not cap the next test's buyers
        com.lifecyclebot.engine.market.BuyerFlow8666.clearForTest()
    }

    @Test fun finalBuyInBurstCompletesAnOrdinaryDemandWaitOnce() {
        turns.refused(mint, chart.NO_BUYERS_REASON_9735, t)
        tape.setOnExecutedTrade { m, trade -> turns.onTrade(m, trade.recvMs) }
        fun print(at: Long, id: String, price: Double) =
            tape.note8285(mint, price, 1.0, 1.0 / price, true, "pumpportal", signature = id,
                eventMs = at, recvMs = at, witness8750 = com.lifecyclebot.engine.truth.PrintWitness8750.Verdict.WITNESSED)
        assertTrue(print(t - 5_000, "first", 1.0))
        tape.notePrice8169(mint, 1.01, "pumpportal", t - 1_000)
        assertTrue(print(t + 1_000, "second", 1.02))
        assertFalse(print(t + 1_000, "second", 1.02))
        assertTrue(chart.turnedOnTape9727(mint, t + 1_000))
        assertFalse(chart.leadingMinute9750(mint, t + 1_000))
        assertTrue(calls.isEmpty())
        assertTrue(print(t + 1_001, "third", 1.04))
        assertTrue(chart.leadingMinute9750(mint, t + 1_001))
        assertEquals(listOf("$mint|9727|$t|1"), calls)
        assertFalse(turns.onTrade(mint, t + 2_000))
        val wave = tape.onTape9737(mint) { chart.waveOf9735(it, t + 1_001, 60_000, 1.0) }!!
        assertEquals(chart.TOP_REASON_9735, chart.waveWait9735(wave, 1.0))
    }

    @Test fun sellerRecoveryCanRequestOneLookButRejectedDispatchKeepsBackoff() {
        turns.refused(mint, chart.SELLERS_REASON_9735, t)
        repeat(3) { tape.note8100(mint, 1.0, 1.0, true, t - 5_000 + it) }
        tape.note8100(mint, 1.02, 4.0, false, t + 1_000)
        assertTrue(chart.turnedOnTape9727(mint, t + 1_000))
        assertFalse(turns.onTrade(mint, t + 1_000))
        turns.dispatchGreen = { _, w -> calls += w.key; w.retry() }
        tape.note8100(mint, 1.04, 2.0, true, t + 1_001)
        assertFalse(turns.onTrade(mint, t + 1_001))
        assertEquals(1, calls.size)
        turns.dispatchGreen = { _, w -> calls += w.key; w.taken() }
        assertFalse(turns.onTrade(mint, t + 1_500))
        assertTrue(turns.onTrade(mint, t + 1_501))
        assertEquals(2, calls.size)
        assertEquals(calls.first(), calls.last())
    }

    @Test fun demandDoesNotLiftDirectionThrottleOrSettlement() {
        turns.refused(mint, chart.NO_BUYERS_REASON_9735, t)
        repeat(3) { tape.note8100(mint, 1.0, 1.0, true, t - 5_000 + it) }
        var reads = 0
        repeat(2_000) { assertFalse(turns.onTrade(mint, t + it) { _, _ -> reads++; false }) }
        assertEquals(2, reads)
        assertTrue(calls.isEmpty())
    }

    @Test fun reportSeparatesNoTapeInsufficientBuysAndGreenAtTheTop() {
        val token = TokenState(mint = mint)
        assertEquals(chart.NO_BUYERS_REASON_9735, chart.liveWait9607(token, "EXPRESS", t).reason)
        repeat(2) { tape.note8100(mint, 1.0, 1.0, true, t + it) }
        assertEquals(chart.NO_BUYERS_REASON_9735, chart.liveWait9607(token, "EXPRESS", t + 2).reason)
        tape.note8100(mint, 1.04, 2.0, true, t + 5_000)
        assertEquals(chart.TOP_REASON_9735, chart.liveWait9607(token, "EXPRESS", t + 5_000).reason)
        val line = chart.section(t + 5_000).lineSequence().single { "EXPRESS" in it }
        assertTrue(line, "STALLED_AT_HIGH x0" in line && "AT_TOP_NO_PULLBACK x1" in line)
        assertTrue(line, "NO_TAPE x1" in line && "UNDER_THREE_BUYS x1" in line)
        assertTrue(line, "mint=$mint" in line)
    }
}
