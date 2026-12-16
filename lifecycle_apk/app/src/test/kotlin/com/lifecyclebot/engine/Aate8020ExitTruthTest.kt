package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate8020ExitTruthTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aHeldOrRefusedExitIsNotTimedAsDispatchLatency() {
        val e = src("engine/Executor.kt")
        val core = e.substringAfter("private fun requestSellCore7948(").substringBefore("// V5.0.7768")
        assertTrue(core.contains("RunnerGrab7967.deferSell7967(ts, reason)"))
        // V5.0.8065 — + the lifecycle hold: three holds (lifecycle, runner, basis break) each withdraw the stamp.
        assertTrue(core.contains("LifecycleHold8065.defer8065(ts, reason)"))
        // V5.0.8379 — + the launch window: four holds (lifecycle, launch window, runner, basis break) each withdraw the stamp.
        assertTrue(core.contains("LaunchWindow8379.defer8379(ts, reason)"))
        // superseded by V5.0.9580 (R163) — the hold carries its own label; was: StopMarkConfirm8418.stopRefutedByVenue8489(ts, reason)
        assertTrue(core.contains("StopMarkConfirm8418.stopVenueHold9580(ts, reason)"))
        // V5.0.9452 — + the per-coin exit's ownership hold (CoinExit9452.defer9452) withdraws the stamp too.
        assertTrue(core.split("ExitTelemetryStamper6732.withdrawDeferred7809(ts.mint, ts.position.positionId)").size == 7)
    }

    @Test fun aRedRunnerHoldNeedsATapeThatSaysTheRunStands() {
        val g = src("engine/RunnerGrab7967.kt").substringAfter("fun deferSell7967(").substringBefore("private val peaks7980")
        assertTrue(g.contains("if (g < 0.0 && !runStanding8019(r60) && !runStanding8019(r15))"))
        assertTrue(!RunnerGrab7967.runStanding8019(null))
    }

    @Test fun aSellReReadsTheBalanceBeforeBlocking() {
        val p = src("engine/ProcessorAmountPlanner.kt")
        assertTrue(p.contains("wallet.getTokenAccountsWithDecimalsBounded(3_000L)"))
        assertTrue(p.contains("SELL_BALANCE_REREAD_8020"))
    }
}
