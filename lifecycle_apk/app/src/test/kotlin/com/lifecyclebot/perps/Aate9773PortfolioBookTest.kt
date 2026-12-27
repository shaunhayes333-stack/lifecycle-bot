package com.lifecyclebot.perps

import com.lifecyclebot.engine.RuntimeModeAuthority
import com.lifecyclebot.v4.meta.PortfolioHeatAI
import org.junit.Assert.*
import org.junit.Test

class Aate9773PortfolioBookTest {
    @Test fun switchingAndLateUpdatesNeverPromotePaperRiskIntoLive() {
        val original = RuntimeModeAuthority.current()
        val heat = PortfolioHeatAI
        fun add(id: String, paper: Boolean, size: Double = 1.0) = heat.addPosition(
            "ALT_LOT_$id", "SAME", "CRYPTO", "asset|$id", "LONG", size, 1.0, paper9773 = paper)
        fun sectors() = heat.getReport()!!.sectorCrowding
        try {
            heat.clear()
            RuntimeModeAuthority.publishConfig(true, false)
            add("p", true)
            add("P", true)
            assertEquals(setOf("asset|p", "asset|P"), sectors().keys)
            assertEquals(1, heat.getReport()!!.clusterSize)
            add("l", false)
            assertFalse(sectors().containsKey("asset|l"))
            RuntimeModeAuthority.publishConfig(false, false)
            assertEquals(setOf("asset|l"), sectors().keys)
            add("p", true, 0.5)
            assertEquals(setOf("asset|l"), sectors().keys)
            heat.removePosition("ALT_LOT_l")
            assertEquals(0.0, heat.getPortfolioHeat(), 0.0)
            RuntimeModeAuthority.publishConfig(true, false)
            assertEquals(1.0 / 3, sectors().getValue("asset|p"), 0.000001)
            heat.removePosition("ALT_LOT_p")
            assertEquals(setOf("asset|P"), sectors().keys)
            heat.removePosition("ALT_LOT_P")
            assertTrue(sectors().isEmpty())
        } finally {
            heat.clear()
            RuntimeModeAuthority.publishConfig(original.authority == RuntimeModeAuthority.Mode.PAPER, original.autoTrade)
        }
    }
}
