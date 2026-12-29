package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607 as chart
import com.lifecyclebot.engine.truth.ChartTurn9727 as turns
import com.lifecyclebot.engine.truth.TradeTape8100 as tape
import org.junit.Assert.*
import org.junit.Test

class AateWaveEntryTimingTest {
    private val t = 1_798_279_340_000L

    private fun tape.TapeBuf9652.print(ago: Long, px: Double, size: Double, buy: Boolean = true,
                                      venue: Int = 1, priceOnly: Boolean = false) {
        insertOrdered(t - ago, px, size, buy, priceOnly, 0, venue, t - ago, 1.0, false, true)
    }

    // Preserve counts, measured size and direction. The intrabar path is illustrative.
    private fun sample(buys: Int = 11, sells: Int = 12, bought: Double = 2.4514,
                       sold: Double = 3.3275, first: Double = 1.8021, last: Double = 1.7662,
                       age: Long = 1_000L, pitch: Long = 500L, reference: Double = first * 0.8): tape.TapeBuf9652 {
        val q = tape.TapeBuf9652()
        repeat(3) { q.print(45_000L - it * 1000L, reference, 4.0) }
        val n = buys + sells
        repeat(n) { i ->
            val px = first + (last - first) * i / (n - 1)
            q.print(age + (n - i - 1) * pitch, px, if (i < buys) bought / buys else sold / sells, i < buys)
        }
        return q
    }

    private fun sign(q: tape.TapeBuf9652, at: Long = t, launch: Boolean = false, share: Double = 0.8) =
        chart.signingWait9750(q, at, false, launch, share, -1L)

    @Test fun sellingInBothWindowsCannotHideTheImmediateTurnAtSigning() {
        val q = sample(buys = 4, sells = 7, bought = 2.0, sold = 16.0)
        val w = chart.waveOf9735(q, t, chart.LAUNCH_FLOW_MS_9735, 0.8)
        assertTrue(w.freshSelling && w.sellSol > w.buySol)
        assertEquals(chart.TURN_WAIT_9750, sign(q))
    }

    @Test fun positiveMinuteCanConcealALiveSellTurn() {
        val q = sample()
        val wave = chart.waveOf9735(q, t, chart.LAUNCH_FLOW_MS_9735, 0.8)
        assertNull(chart.waveWait9735(wave, 0.8))
        assertEquals(chart.TURN_WAIT_9750, chart.liveDemandWait(wave))
        assertEquals(chart.TURN_WAIT_9750, sign(q))
        assertTrue(turns.answerable(chart.TURN_WAIT_9750))
        assertEquals(chart.TURN_WAIT_9750, chart.recheck9735(chart.HIGH_REASON_9607, chart.TURN_WAIT_9750))
        assertNull(sign(sample(15, 5, 4.7324, 2.6350, 0.92319, 1.0076, age = 4_000L)))
        assertEquals(chart.RED_REASON_9607, sign(sample(15, 5, 4.7324, 2.6350, 0.92319, 1.0076, reference = 1.4)))
        q.print(-1L, 1.86, 3.0)
        assertEquals(chart.TURN_WAIT_9750, sign(q))
        assertNull("a new recovery must get a fresh decision", sign(q, t + 1L))
    }

    @Test fun fallingPriceCountsAndCapitalMustAgreeOnFreshExecutions() {
        for (q in listOf(sample(sells = 11), sample(sold = 1.0), sample(last = 1.801),
            sample(age = 3001L), sample(pitch = 20L), sample(buys = 1, sells = 2, pitch = 3000L))) {
            assertFalse(chart.waveOf9735(q, t, 60_000L, 0.8).freshSelling)
        }
        val q = sample(sells = 11)
        q.print(1_300L, 1.5, 30.0, false, priceOnly = true)
        q.print(1_200L, 1.5, 30.0, false, venue = 2)
        q.print(1_100L, 1.5, 0.0, false)
        q.print(-1L, 1.5, 30.0, false)
        assertFalse(chart.waveOf9735(q, t, 60_000L, 0.8).freshSelling)
        assertTrue(chart.waveOf9735(sample(age = 3000L), t, 60_000L, 0.8).freshSelling)
    }

    @Test fun busyTapeStillWaitsOnRedOrNewTopAtSigning() {
        val q = tape.TapeBuf9652()
        q.print(28_000L, 1.0, 4.0)
        q.print(20_000L, 1.05, 4.0)
        q.print(10_000L, 1.10, 4.0)
        assertNull(sign(q))
        assertEquals(chart.TOP_REASON_9735, sign(q, share = 1.0))
        q.print(2_000L, 0.89, 0.5, false)
        assertEquals(chart.RED_REASON_9607, sign(q))
        assertEquals(chart.RED_REASON_9607, chart.signingWait9750(q, t, false, false, 0.8, 3L))
    }

    @Test fun sameRunClockCanExpireWhileBuildingWithoutAnotherPriceTick() {
        val q = tape.TapeBuf9652()
        for ((i,p) in listOf(1.00, 1.1, 1.4, 1.2, 1.3).withIndex())
            q.print(50_000L - 10_000L * i, p, 1.0)
        // R227/R233: the third buy and the first 2 SOL outside the opener coincide.
        val run = chart.runOf9744(q, t)
        assertEquals(t - 30_000L, run.thirdBuyAtMs)
        assertEquals(run.thirdBuyAtMs, run.moneyAtMs9751)
        assertNull(sign(q, t - 1L, launch = true))
        assertEquals(chart.SAME_RUN_REASON_9744, sign(q, launch = true))
        assertNull(sign(q, launch = false))
        val flat = tape.TapeBuf9652()
        repeat(4) { flat.print(20_000L - 4_000L * it, 1.0, 0.5) }
        assertEquals("a stalled launch still needs outside money", chart.EARLY_REASON_9751,
            sign(flat, launch = true, share = 1.0))
        flat.print(4_000L, 1.0, 0.5)
        assertNull("an eligible stalled launch keeps its exception", sign(flat, launch = true, share = 1.0))
    }

    @Test fun partialPageDoesNotInventAnOpenerRefusalAtSigning() {
        val q = tape.TapeBuf9652()
        repeat(4) { q.print(20_000L - 4_000L * it, 1.0, 0.5) }
        assertEquals(chart.EARLY_REASON_9751, chart.signingWait9750(q, t, false, true, 1.0, -1L))
        assertNull(chart.signingWait9750(q, t, false, true, 1.0, -1L, completeLaunchHistory = false))
        val noDemand = tape.TapeBuf9652()
        noDemand.print(1_000L, 1.0, 0.5)
        assertEquals(chart.NO_BUYERS_REASON_9735,
            chart.signingWait9750(noDemand, t, false, true, 1.0, -1L, completeLaunchHistory = false))
    }

    @Test fun delayedProbationTriggerGetsOneClockWithoutRefreshingOnSigning() {
        // Keep the original half-SOL tape. Outside buying reaches 2 SOL on the fifth print.
        val q = tape.TapeBuf9652()
        for ((i,p) in listOf(1.00, 1.1, 1.4, 1.2, 1.3).withIndex())
            q.print(50_000L - 10_000L * i, p, 0.5)
        val run = chart.runOf9744(q, t)
        assertEquals(t - 30_000L, run.thirdBuyAtMs)
        assertEquals(t - 10_000L, run.moneyAtMs9751)
        assertEquals(chart.SAME_RUN_REASON_9744, chart.runWait9744(run, t))
        assertNull(sign(q, t - 1L, launch = true))
        assertNull(sign(q, t, launch = true))
        assertNull(sign(q, t + 19_999L, launch = true))
        assertEquals(chart.SAME_RUN_REASON_9744, sign(q, t + 20_000L, launch = true))
        assertNull(sign(q, t, launch = false))
    }

    @Test fun signingReadUsesOnlyPrintsReceivedAtOrBeforeItsClock() {
        val q = tape.TapeBuf9652()
        q.print(5_000, 1.0, 1.0)
        q.print(4_000, 1.0, 1.0)
        q.insertOrdered(t - 3_000, 1.0, 1.0, true, false, 0, 1, t + 1, 1.0, false, true)
        assertEquals(chart.NO_BUYERS_REASON_9735, sign(q))
        assertNull(sign(q, at = t + 1))
        assertEquals(0L, chart.runOf9744(q, t).thirdBuyAtMs)
        assertEquals(t - 3_000, chart.runOf9744(q, t + 1).thirdBuyAtMs)

        q.insertOrdered(t - 1_000, 0.01, 1.0, false, false, 0, 2, t + 2, 1.0, false, true)
        assertNull(sign(q, at = t + 1))
        assertEquals(chart.NO_BUYERS_REASON_9735, sign(q, at = t + 2))
    }

    @Test fun realFlowComesFirstInsideTheExistingReviewBudget() {
        val order = listOf("pending", "quiet", "red", "weak", "turn", "demand", "third")
        val backed = setOf("turn", "demand", "third")
        fun choose(cap: Int, paper: Boolean = false) =
            chart.greenReviews9750(order, setOf("pending"), cap, { it != "red" }, { paper || it in backed })
        assertTrue(choose(0).isEmpty())
        assertEquals(listOf("turn","demand"), choose(2))
        assertEquals(listOf("turn","demand","third","quiet"), choose(4))
        assertEquals(listOf("quiet","weak"), choose(2, paper = true))
        var inspected = 0
        val fallback = chart.greenReviews9750((1..300).map { it.toString() }, emptySet(), 2,
            { inspected++; true }, { false })
        assertEquals(listOf("1","2"), fallback)
        assertEquals(4, inspected)
        assertEquals(listOf("turn","weak"), chart.greenReviews9750(
            listOf("weak","weak","turn","turn"), emptySet(), 2, { true }, { it == "turn" }))
    }

    @Test fun greenWhileSellingCannotSpendTheRecoveryWake() {
        val m = "FreshTurnFixture" + "x".repeat(28)
        tape.resetForTest8100()
        turns.resetForTest()
        try {
            repeat(3) { tape.note8100(m, 1.0, 2.0, true, t - 25_000 + it * 1000L) }
            repeat(4) { tape.note8100(m, 1.4 - 0.02 * it, .3, false, t - 7_000 + it * 2000L) }
            assertTrue(chart.greenOnTape9609(m,t))
            assertFalse(chart.leadingMinute9750(m,t))
            turns.refused(m, chart.TURN_WAIT_9750, t - 1100L)
            var wakes = 0
            turns.dispatchGreen = { _,w -> wakes++; w.taken() }
            assertFalse(turns.onTrade(m,t))
            assertEquals(0,wakes)
            tape.note8100(m, 1.41, 2.0, true, t + 510L)
            assertTrue(chart.leadingMinute9750(m,t+510L))
            assertTrue(turns.onTrade(m,t+510L))
            assertEquals(1,wakes)
        } finally {
            turns.resetForTest()
            tape.resetForTest8100()
        }
    }
}
