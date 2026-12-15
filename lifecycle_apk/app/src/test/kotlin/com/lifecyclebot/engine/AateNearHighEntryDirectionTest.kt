package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.SetupAuthority8535
import com.lifecyclebot.engine.cortex.SetupAuthority8535.Authority
import org.junit.Assert.assertEquals
import org.junit.Test

class AateNearHighEntryDirectionTest {
    @Test fun sellerVolumeAndFallingPricesCannotTriggerANearHighBreakout() {
        for (setup in SetupAuthority8535.NEAR_HIGH_8535) {
            for (bp in listOf(0.0, 44.0, 50.0, 101.0, Double.NaN)) {
                assertEquals(setup, Authority.SETUP_FORMING,
                    SetupAuthority8535.authorityOf8535(setup, bp, 100.0, 9.0, 8.0, 65.0))
            }
            assertEquals(setup, Authority.SETUP_FORMING,
                SetupAuthority8535.authorityOf8535(setup, 67.0, 100.0, 9.0, -4.0, 65.0))
        }
    }

    @Test fun measuredBuyerLedBreakoutsAndUnrelatedReclaimsRemainEligible() {
        val model = SetupAuthority8535
        assertEquals(Authority.SETUP_TRIGGERED, model.authorityOf8535("BREAKOUT_RUNNER", 67.0, 80.0, 3.0, 4.0, 65.0))
        assertEquals(Authority.SETUP_TRIGGERED, model.authorityOf8535("EARLY_CURVE_AT_HIGH_8720", 67.0, 80.0, 3.0, Double.NaN, 65.0))
        assertEquals(Authority.SETUP_FORMING, model.authorityOf8535("BREAKOUT_RUNNER", 67.0, 80.0, 3.0, 4.0, 160.0))
        assertEquals(Authority.SETUP_TRIGGERED, model.authorityOf8535("RECLAIM_AFTER_WEAKNESS", 67.0, 80.0, 3.0, -4.0, 65.0))
    }
}
