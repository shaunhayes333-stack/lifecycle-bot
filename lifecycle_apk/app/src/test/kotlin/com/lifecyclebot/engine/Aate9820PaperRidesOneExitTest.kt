package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9820 (R279, amends R100) — a PAPER meme position is owned by the one per-coin exit exactly as a LIVE one: the old ordinary
 * layers (RAPID_TRAILING_STOP, RUNNER_GREEN_FLOOR_8363, TICK_PROFIT_LOCK, PEAK_CAPTURE_TRAIL_6394, CHART_STOP_7950) that sold paper
 * runners first are held at the sell doors; safety, catastrophe and the lifecycle hold still pass.
 */
class Aate9820PaperRidesOneExitTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/engine/$rel").readText()

    @Test fun paperIsOwnedLikeLive() {
        val owns = src("CoinExit9452.kt").substringAfter("private fun owns9452(ts: TokenState): Boolean {").substringBefore("    // ── the sell doors ──")
        assertFalse("a paper position is not excluded", owns.contains("isPaperPosition"))
        assertTrue(owns.contains("if (!pos.isOpen || pos.entryTime <= 0L || !(pos.entryPrice > 0.0)) return false"))
    }

    @Test fun ordinaryPaperExitsAreHeldAtBothDoorsAndSafetyPasses() {
        val ex = src("Executor.kt")
        val low = ex.substringAfter("private fun doSellCore9510(").substringBefore("val paperCloseAuthorityActive")
        assertTrue("the lowest door asks before the paper close runs", low.contains("CoinExit9452.defer9452(ts, reason)"))
        val core = ex.substringAfter("private fun requestSellCore7948(").substringBefore("// V5.0.8065 — a lifecycle hold")
        assertTrue(core.contains("CoinExit9452.defer9452(ts, reason)"))
        assertTrue("catastrophe stops pass", CoinExit9452.passes9452("RAPID_CATASTROPHE_STOP"))
        assertTrue("catastrophe net passes", CoinExit9452.passes9452("DEEP_CATASTROPHE_NET"))
    }

    @Test fun theProfitFloorAndTheOwnedSchedulerStopStayLive() {
        assertTrue(src("LiveProfitLock9499.kt").contains("if (lot.isPaperPosition || !lot.isOpen || lot.positionId.isBlank()) return"))
        val stop = src("CoinExit9452.kt").substringAfter("private fun hasOwnedProtectiveStop(").substringBefore("fun stopOwned9773")
        assertTrue(stop.contains("pos.isPaperPosition"))
    }
}
