package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9787 (R251) — the flat-coin cut and the winner's time extension read the coin's own last 60 s, never past closes. */
class Aate9787OwnTapeGatesTest {
    private fun view(buyers: Int, netSol: Double, buyShare: Double) = BuyerFlow8666.View(
        atMs = 1L, distinctBuyers60s = buyers, newBuyers15s = 0, buyersPerMin = buyers.toDouble(), buySharePct = buyShare,
        netSol60s = netSol, buyTx15s = 0, buyTxPrev15s = 0, repeatBuyers60s = 0, txPerMin = 1.0, volumeAccelScore = 0.0)

    @Test fun aFlatCoinIsCutOnlyWhenItsOwnBuyersAreGoneAndMoneyLeaves() {
        assertTrue(OutcomeGates.earlyCut9787(0.0, view(0, -0.2, 0.0)))
        assertFalse("buyers still there", OutcomeGates.earlyCut9787(0.0, view(1, -0.2, 40.0)))
        assertFalse("no money leaving", OutcomeGates.earlyCut9787(0.0, view(0, 0.0, 0.0)))
        assertFalse("no trade read: no cut", OutcomeGates.earlyCut9787(0.0, null))
        assertFalse("not flat: a stop or take owns it", OutcomeGates.earlyCut9787(-1.0, view(0, -0.2, 0.0)))
        assertFalse(OutcomeGates.earlyCut9787(1.0, view(0, -0.2, 0.0)))
    }

    @Test fun aWinnerGetsMoreTimeWhileItsOwnBuyersComeIn() {
        assertEquals(1.5, OutcomeGates.extension9787(4.0, view(3, 0.5, 70.0)), 0.0)
        assertEquals(1.0, OutcomeGates.extension9787(4.0, view(1, 0.5, 70.0)), 0.0)
        assertEquals(1.0, OutcomeGates.extension9787(4.0, view(3, -0.1, 70.0)), 0.0)
        assertEquals("a red coin is never stretched", 1.0, OutcomeGates.extension9787(-2.0, view(3, 0.5, 70.0)), 0.0)
        assertEquals(1.0, OutcomeGates.extension9787(4.0, null), 0.0)
    }

    @Test fun noLaneReadsPastClosesForAnExit() {
        val gates = File("src/main/kotlin/com/lifecyclebot/engine/OutcomeGates.kt").readText()
        assertFalse(gates.contains("HoldDurationTracker.bucketMean")); assertFalse(gates.contains("ExitReasonTracker.reasonMean"))
        assertFalse(gates.contains("ScratchStreakRegistry"))
        for (f in listOf("CashGenerationAI", "QualityTraderAI", "ShitCoinTraderAI", "BlueChipTraderAI", "ManipulatedTraderAI", "MoonshotTraderAI")) {
            val s = File("src/main/kotlin/com/lifecyclebot/v3/scoring/$f.kt").readText()
            assertFalse(f, s.contains("earlyExitByHoldBucket")); assertFalse(f, s.contains("exitReason = \"TIME"))
            assertTrue(f, s.contains("OutcomeGates.earlyExitOnOwnTape(") && s.contains("OutcomeGates.timeExitExtensionMult("))
        }
    }
}
