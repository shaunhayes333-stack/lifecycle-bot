package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FreshLaunchSelector7737
import com.lifecyclebot.engine.truth.LaunchFacts8840
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9946 (R940) — a launch's move is measured from its first block's close. DRIPNODE (4sjyRZ..pump, +1660 % on 5.0.9902),
 * from its own chain trades: the creator bought 0.297 SOL in the create transaction (frame price 30.297 / 1,062,475,233), then
 * three wallets bought 37.3 SOL in the same slot; 10 buys in the create second took 610,510,347 tokens and closed the curve at
 * 5.28x the frame price. It was refused STRUCTURAL_RISK_8136 (CHASING_3X_FROM_CREATE) at 9 s, near that close.
 */
class Aate9946FirstBlockBaseTest {
    private val frame = 30.297176819 / 1_062_475_232.999696

    @Test fun dripnodeFirstSecondClosesAt5x() {
        val close = LaunchFacts8840.firstBlockClose9946(610_510_346.630584)
        assertNotNull(close)
        assertEquals(5.28, close!! / frame, 0.01)
        val base = LaunchFacts8840.launchBase9946(frame, close)!!
        // at its first-block close the coin is 1x from its launch, not 5x: no chase
        assertNull(FreshLaunchSelector7737.structuralRefusal(0, Double.NaN, "FLOW_OK", "CONC_BROAD", close / base))
        assertEquals("CHASING_3X_FROM_CREATE", FreshLaunchSelector7737.structuralRefusal(0, Double.NaN, "FLOW_OK", "CONC_BROAD", close / frame))
        // a real 3x after the first block is still a chase
        assertEquals("CHASING_3X_FROM_CREATE", FreshLaunchSelector7737.structuralRefusal(0, Double.NaN, "FLOW_OK", "CONC_BROAD", 3.1 * close / base))
    }

    @Test fun theBaseIsNeverBelowTheFrame() {
        assertEquals(frame, LaunchFacts8840.launchBase9946(frame, frame / 2)!!, 0.0)
        assertEquals(frame, LaunchFacts8840.launchBase9946(frame, null)!!, 0.0)
        assertNull(LaunchFacts8840.launchBase9946(null, null))
        assertNull(LaunchFacts8840.firstBlockClose9946(0.0))
        assertNull(LaunchFacts8840.firstBlockClose9946(Double.NaN))
        assertNull(LaunchFacts8840.firstBlockClose9946(1.2e9))
    }

    @Test fun wiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchPhaseAuthority7401.kt").readText()
        assertTrue(s.contains("val createSol = LaunchFacts8840.launchBaseSol9946(ts.mint) ?: return null"))
        for (f in listOf("src/main/kotlin/com/lifecyclebot/engine/Executor.kt", "src/main/kotlin/com/lifecyclebot/engine/HandoffThroughput8190.kt",
                "src/main/kotlin/com/lifecyclebot/engine/truth/MoonshotFreshLaunchAdmission7044.kt"))
            assertTrue(f, File(f).readText().contains("LaunchFacts8840.launchBaseSol9946(ts.mint)"))
    }
}
