package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BalanceStake9725
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.RunnerRouteQuotes8853
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Aate10019GateRepairTest {

    @Test fun qualifiedPullbackWithBuyFlowPassesTheGreenChartWaitButASpikeDoesNot() {
        val wait = ChartDirection9607.NO_BUYERS_REASON_9735
        assertTrue(ChartDirection9607.pullbackFlowOk10019("FIRST_PULLBACK", wait, 12.0, 5, 8))
        assertFalse(ChartDirection9607.pullbackFlowOk10019("FIRST_PULLBACK", wait, -1.0, 5, 8))
        assertFalse(ChartDirection9607.pullbackFlowOk10019("FIRST_PULLBACK", wait, 12.0, 3, 8))
        assertFalse(ChartDirection9607.pullbackFlowOk10019("FIRST_PULLBACK", ChartDirection9607.RED_REASON_9607, 12.0, 8, 8))
        assertNotNull(ChartDirection9607.extensionWait10019(71.4, launchGrace = false))
        assertNull(ChartDirection9607.extensionWait10019(71.4, launchGrace = true))
        assertNull(ChartDirection9607.extensionWait10019(20.0, launchGrace = false))
    }

    @Test fun forwardNegativeNeedsThirtySamples() {
        assertFalse(BrainConsensusGate.forwardObjects10019(17, 0.1, -10.0))
        assertTrue(BrainConsensusGate.forwardObjects10019(30, 0.1, -10.0))
    }

    @Test fun curveQuoteIsComputedFromReservesWithFeeAndImpact() {
        val buy = RunnerRouteQuotes8853.curveQuote10019(sell = false, amountRaw = 100_000_000L, vSol = 30.0, vTok = 1_073_000_000.0)!!
        assertTrue(buy.first > 0L && buy.second > 0.0)
        val back = RunnerRouteQuotes8853.curveQuote10019(sell = true, amountRaw = buy.first, vSol = 30.1, vTok = 1_073_000_000.0 - buy.first / 1e6)!!
        assertTrue("round trip loses only fees", back.first < 100_000_000L && back.first > 96_000_000L)
        assertNull(RunnerRouteQuotes8853.curveQuote10019(false, 1L, 0.0, 1.0))
    }

    @Test fun entryTieOnAWitnessedPathIsGradedAtTheWorstPrice() {
        val at = 1_000_000L
        val entry = at + EdgeTruth9248.ENTRY_DELAY_MS_9248
        val path = listOf(entry to 1.0, entry to 1.2) + (1..10).map { entry + it * 1_000L to 0.5 }
        assertEquals("AMBIGUOUS_TIME", EdgeTruth9248.replay9308(path, at)!!.status)
        assertEquals(1.2, EdgeTruth9248.gradedReplay10019(path, at)!!.entryPrice!!, 1e-12)
        assertEquals("AMBIGUOUS_TIME", EdgeTruth9248.gradedReplay10019(path.take(3), at)!!.status)
    }

    @Test fun smallWalletFloorAppliesOnlyToTheFirstTwoQualifiedPositions() {
        assertEquals(0.015, BalanceStake9725.smallWalletFloor10019(0.2, 0.008, 0, true), 1e-12)
        assertEquals(0.0, BalanceStake9725.smallWalletFloor10019(0.2, 0.008, 2, true), 0.0)
        assertEquals(0.0, BalanceStake9725.smallWalletFloor10019(0.2, 0.008, 0, false), 0.0)
        assertEquals(0.0, BalanceStake9725.smallWalletFloor10019(0.8, 0.008, 0, true), 0.0)
    }
}
