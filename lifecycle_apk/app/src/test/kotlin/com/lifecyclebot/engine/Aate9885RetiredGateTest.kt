package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Aate9885RetiredGateTest {
    @Test fun obsoleteGatesStayOutOfTheAppAndHistoricalControlsStayInTests() {
        val root = "kotlin/com/lifecyclebot/engine"
        val app = File("src/main/$root")
        val tests = File("src/test/$root")
        assertTrue(app.resolve("BotService.kt").isFile)
        val fixtures = listOf(
            "BrainMultiplierFloor6363", "truth/CanaryReleaseGate6386",
            "truth/EntryGateBlockCache6398", "truth/EntryTimingGate6405",
            "truth/ExitPendingOrphanGuard6402", "truth/MarketMarkGate6635",
            "truth/NoHardScoreEntryGateGuard6400"
        )
        for (name in fixtures) {
            assertTrue(name, tests.resolve("$name.kt").isFile)
        }
        for (name in fixtures + listOf("BandLossVetoGuard", "truth/CheapLiquidityGate6430")) {
            assertFalse(name, app.resolve("$name.kt").exists())
        }
    }
}
