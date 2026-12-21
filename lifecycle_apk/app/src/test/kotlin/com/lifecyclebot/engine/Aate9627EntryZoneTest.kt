package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.SellRouteEndpoint8144
import com.lifecyclebot.engine.truth.EntryZone9627
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9627EntryZoneTest {
    private val pump = "Zone9627AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump"
    private val other = "Zone9627AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"

    @Test fun aMoonshotAt700kIsAboveItsZone() {
        assertEquals("ENTRY_ZONE_ABOVE_LANE_MAX_9627:MOONSHOT", EntryZone9627.refusal9627(pump, "MOONSHOT", 700_000.0, 1_500.0, 500_000.0))
        assertNull(EntryZone9627.refusal9627(pump, "MOONSHOT", 120_000.0, 1_500.0, 500_000.0))
    }

    @Test fun aPumpLaunchClearsTheFluidTwoThousandFloor() {
        assertEquals("ENTRY_ZONE_PUMP_LAUNCH_BELOW_FLOOR_9673", EntryZone9627.refusal9627(pump, "MOONSHOT", 1_999.0, 1_500.0, 500_000.0))
        assertNull("2k default allows early live entries", EntryZone9627.refusal9627(pump, "MOONSHOT", 2_000.0, 1_500.0, 500_000.0))
        assertNull(EntryZone9627.refusal9627(pump, "MOONSHOT", 5_480.0, 1_500.0, 500_000.0))
        assertNull(EntryZone9627.refusal9627(pump, "SHITCOIN", 9_999.0, 0.0, Double.MAX_VALUE))
        assertEquals("fluid floor parameter stays enforced", "ENTRY_ZONE_PUMP_LAUNCH_BELOW_FLOOR_9673",
            EntryZone9627.refusal9627(pump, "SHITCOIN", 5_000.0, 0.0, Double.MAX_VALUE, pumpFloorUsd = 8_000.0))
        try {
            assertEquals(12_000.0, EntryZone9627.setFluidPumpFloor9673(12_000.0), 0.0)
            assertEquals(2_000.0, EntryZone9627.setFluidPumpFloor9673(500.0), 0.0)
            assertEquals(50_000.0, EntryZone9627.setFluidPumpFloor9673(999_000.0), 0.0)
        } finally { EntryZone9627.setFluidPumpFloor9673(EntryZone9627.PUMP_LAUNCH_MIN_MCAP_USD_9627) }
        assertNull("not a pump.fun mint", EntryZone9627.refusal9627(other, "SHITCOIN", 1_000.0, 0.0, Double.MAX_VALUE))
        assertEquals("ENTRY_ZONE_BELOW_LANE_MIN_9627:QUALITY", EntryZone9627.refusal9627(other, "QUALITY", 5_000.0, 50_000.0, 1_000_000.0))
    }

    @Test fun anUnreadCapRefuses() {
        assertEquals("ENTRY_ZONE_MCAP_UNREAD_9627", EntryZone9627.refusal9627(pump, "MOONSHOT", null, 1_500.0, 500_000.0))
        assertEquals("ENTRY_ZONE_MCAP_UNREAD_9627", EntryZone9627.refusal9627(pump, "MOONSHOT", 0.0, 1_500.0, 500_000.0))
        assertEquals("ENTRY_ZONE_MCAP_UNREAD_9627", EntryZone9627.refusal9627(pump, "MOONSHOT", Double.NaN, 1_500.0, 500_000.0))
    }

    @Test fun everyLiveBuyPassesTheZoneFirst() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val live = ex.substringAfter("private fun liveBuy(").substringBefore("private fun liveBuyHeld9627(")
        assertTrue(live.contains("EntryZone9627.refusalFor9627(ts, resolveExecutionLane(ts, identity))"))
        assertTrue(live.indexOf("return false") < live.indexOf("return liveBuyHeld9627("))
    }

    @Test fun anUnlandedSellRouteRetriesWithinTenSeconds() {
        assertEquals(2_000L, SellRouteEndpoint8144.unlandedBackoffMs8164(1))
        assertEquals(8_000L, SellRouteEndpoint8144.unlandedBackoffMs8164(3))
        assertEquals(15_000L, SellRouteEndpoint8144.unlandedBackoffMs8164(4))
    }
}
