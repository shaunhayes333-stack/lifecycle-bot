package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class Aate9475ExitOwnerTest {
    private fun owner(entry: String? = "BLUECHIP", entryMint: String = "Aa", lotId: String = "p1", mode: String = "paper") =
        ExitForecast9473.owner9475("Aa", "p1", "PAPER", entry?.let { "p1" }, entryMint, entry,
            lotId, "Aa", mode, "CORE", "CASHGEN")

    @Test fun migratedEntryOwnerWinsAndLotSurvivesCacheMiss() {
        assertEquals("BLUECHIP", owner())
        assertEquals("MOONSHOT", owner("moonshot"))
        assertEquals("CORE", owner(null))
        assertEquals("EXPRESS", ExitForecast9473.owner9475("Aa", "p1", "LIVE",
            null, null, null, null, null, null, null, "EXPRESS"))
    }

    @Test fun anotherAssetPositionOrBookCannotDonateAnExitLane() {
        assertNull(owner(entryMint="BB"))
        assertNull(owner(lotId="p2"))
        assertNull(owner(mode="live"))
        assertNull(ExitForecast9473.owner9475("Aa", "p1", "LIVE",
            "p2", "Aa", "CORE", null, null, null, null, "EXPRESS"))
    }
}
