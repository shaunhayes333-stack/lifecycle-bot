package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.DeepPool9569
import com.lifecyclebot.engine.truth.LiveDiscipline8985
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9569 (R156) — the deep pool, graded per token, is its own admission evidence on its own live door. */
class Aate9569DeepPoolTest {
    @Test fun aDeepPoolUnderTwentyKQualifies() {
        assertTrue(DeepPool9569.inPool9569(20_800.0, 13_800.0))
        assertTrue(DeepPool9569.inPool9569(15_000.0, 10_000.0))
    }

    @Test fun shallowOrLargeOrUnreadPoolsDoNot() {
        assertFalse("liquidity under 1.5x the cap", DeepPool9569.inPool9569(14_000.0, 10_000.0))
        assertFalse("under \$10k liquidity", DeepPool9569.inPool9569(9_000.0, 3_000.0))
        assertFalse("cap at \$20k", DeepPool9569.inPool9569(40_000.0, 20_000.0))
        assertFalse("unread cap", DeepPool9569.inPool9569(20_000.0, Double.NaN))
        assertFalse("zero cap", DeepPool9569.inPool9569(20_000.0, 0.0))
    }

    @Test fun onlySolanaMemeLanesOffPumpFun() {
        assertTrue(DeepPool9569.eligible9569("Mint9569", "EXPRESS", solana = true, pumpMint = false))
        assertFalse(DeepPool9569.eligible9569("Mint9569pump", "EXPRESS", solana = true, pumpMint = true))
        assertFalse(DeepPool9569.eligible9569("0xabc", "EXPRESS", solana = false, pumpMint = false))
        assertFalse(DeepPool9569.eligible9569("Mint9569", "CRYPTO_EXPRESS", solana = true, pumpMint = false))
    }

    @Test fun itsRecordSupportsAdmissionAndIsJudgedOnItsOwnDoor() {
        val e = DeepPool9569.record9569()
        assertEquals(DeepPool9569.KIND_9569, e.kind)
        assertTrue("lower bound above zero after cost", e.lowerPct > 0.0)
        assertTrue(CandidateAdmission8136.supported8136(e, 3.0))
        assertTrue(LiveDiscipline8985.ownDoorOnly9177(DeepPool9569.KIND_9569))
    }

    @Test fun theBriefPrintsTheDoor() {
        assertTrue(DeepPool9569.line9569().startsWith("deepPool9569[read="))
        assertTrue(DiagnosisBrief8438::class.java.name.endsWith("DiagnosisBrief8438"))
    }
}
