package com.lifecyclebot.engine

import com.lifecyclebot.v3.scoring.ShitCoinExpress as Express
import org.junit.Assert.*
import org.junit.Test

class AateA24ExpressBookIsolationTest {
    private fun ride(mint: String, price: Double, paper: Boolean) =
        Express.ExpressRide(mint, "same token", price, 0.1, System.currentTimeMillis(), 10.0, 75.0, paper)

    @Test fun sameMintPaperRestoreCannotReplaceLiveStopBasisOrItsProjection() {
        val mint = "express-A24-stop-${System.nanoTime()}"
        val live = ride(mint, 1.25, false)
        val paper = ride(mint, 0.90, true)
        try {
            Express.restoreRide(live)
            Express.restoreRide(paper)
            assertEquals(Express.ExitSignal.STOP_LOSS, Express.checkExit(mint, 1.0, 5.0, isPaper = false))
            assertSame(live, Express.activeRideA24(mint, false))
            assertSame(paper, Express.activeRideA24(mint, true))
            assertNotEquals(Express.ExitSignal.STOP_LOSS, Express.checkExit(mint, 1.0, 5.0, isPaper = true))
        } finally {
            Express.evictGhost(mint, isPaper = true)
            Express.evictGhost(mint, isPaper = false)
        }
    }

    @Test fun latePaperCleanupCannotDropLiveOrANewerPaperProjection() {
        val mint = "express-A24-cleanup-${System.nanoTime()}"
        val live = ride(mint, 1.25, false)
        val stalePaper = ride(mint, 0.90, true)
        val currentPaper = ride(mint, 1.05, true)
        try {
            Express.restoreRide(stalePaper)
            Express.restoreRide(live)
            Express.restoreRide(currentPaper)
            assertFalse(Express.evictGhost(mint, isPaper = true, expectedRide = stalePaper))
            assertSame(currentPaper, Express.activeRideA24(mint, true))
            assertTrue(Express.evictGhost(mint, isPaper = true, expectedRide = currentPaper))
            assertSame(live, Express.activeRideA24(mint, false))
            assertNull(Express.activeRideA24(mint, true))
        } finally {
            Express.evictGhost(mint, isPaper = true)
            Express.evictGhost(mint, isPaper = false)
        }
    }

    @Test fun productionCloseAndPartialUseModeSpecificIdentity() {
        val dir = java.io.File("src/main/kotlin/com/lifecyclebot")
        val native = dir.resolve("v3/scoring/ShitCoinExpress.kt").readText()
        val bot = dir.resolve("engine/BotService.kt").readText()
        val stop = dir.resolve("engine/PaperStopLaneRegistry8521.kt").readText()
        assertTrue(native.contains("rideBookA24(ts.position.isPaperPosition), ts"))
        assertTrue(native.contains("bookA24[mint] !== candidate8527"))
        assertFalse(bot.contains("ShitCoinExpress.exitRide(ts.mint, currentPrice, exitSignal)"))
        assertTrue(bot.contains("positionIdA24 = expressPositionA24.positionId"))
        assertTrue(bot.contains("ShitCoinExpress.getActiveRides(cfg.paperMode).forEach"))
        assertTrue(stop.contains("ShitCoinExpress.evictGhost(mint, isPaper = true, expectedRide = it)"))
    }
}
