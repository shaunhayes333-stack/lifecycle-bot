package com.lifecyclebot.engine

import com.lifecyclebot.v3.scoring.DipHunterAI as Dip
import org.junit.Assert.*
import org.junit.Test

class AateA06DipTerminalOwnershipTest {
    private val pos = Dip.DipPosition("mint-a06", "DIP", 1.0, 0.2, 100L,
        2.0, 40.0, 25_000.0, 10_000.0, false, positionIdA06 = "lot-live-1")

    @Test fun onlyExactSettledLotIdentifiesDipLearning() {
        assertTrue(Dip.ownsTerminalDipA06(pos, "lot-live-1", "mint-a06", "live", true))
        assertFalse(Dip.ownsTerminalDipA06(pos, "lot-live-2", "mint-a06", "live", true))
        assertFalse(Dip.ownsTerminalDipA06(pos, "lot-live-1", "mint-a06", "paper", true))
        assertFalse(Dip.ownsTerminalDipA06(pos, "lot-live-1", "mint-other", "live", true))
        assertFalse(Dip.ownsTerminalDipA06(pos, "lot-live-1", "mint-a06", "live", false))
        assertFalse(Dip.ownsTerminalDipA06(pos.copy(positionIdA06 = ""), "", "mint-a06", "live", true))
    }
}
