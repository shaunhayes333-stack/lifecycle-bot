package com.lifecyclebot.engine

import com.lifecyclebot.v3.scoring.ManipulatedTraderAI
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9945 (R939) — 5.0.9902: MANIPULATED voted yes on none of 33 runners, 19 "no known manipulation evidence". An unread
 * first-block share (-1) was passed as 0 % ("no bundle"). The coin's own first block is read at the lane; unread, it waits.
 */
class Aate9945ManipulatedFirstBlockTest {
    @Test fun theProofIsUnchangedOnARead() {
        assertTrue(ManipulatedTraderAI.manipulationEntry8555(45.0, 2.0))
        assertFalse("not bundled", ManipulatedTraderAI.manipulationEntry8555(10.0, 2.0))
        assertFalse("already spiking", ManipulatedTraderAI.manipulationEntry8555(45.0, 12.0))
        assertFalse("unread is not a bundle", ManipulatedTraderAI.manipulationEntry8555(Double.NaN, 2.0))
    }

    @Test fun wiring() {
        val parity = File("src/main/kotlin/com/lifecyclebot/engine/SpecialistInputParity8527.kt").readText()
        assertTrue(parity.contains("firstBlock9945(ts), ts.source, read.age.inputMinutes,"))
        assertTrue(parity.contains("com.lifecyclebot.engine.BundleDetector.cachedFresh7763(ts.mint)"))
        assertFalse("an unread share is not read as 0 %", parity.contains("ts.safety.firstBlockSupplyPct.takeIf { it >= 0.0 } ?: 0.0, ts.source"))
        val lane = File("src/main/kotlin/com/lifecyclebot/v3/scoring/ManipulatedTraderAI.kt").readText()
        assertTrue(lane.contains("if (bundlePct.isNaN()) return noEnter(com.lifecyclebot.engine.truth.OwnTape9893.waitReason9893(\"MANIPULATED\", \"first_block_unread_9945\"))"))
    }
}
