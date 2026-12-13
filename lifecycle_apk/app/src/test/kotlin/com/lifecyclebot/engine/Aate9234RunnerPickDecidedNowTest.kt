package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9234 — 00:55 report: heard -> first decision p50 72.5 s (PRINT never for 155 of 184, CREATE 239 s). A runner pick was
 * only seated in the registry (no row), so it waited for DexScreener and the 15 s supervisor throttle past its 30 s window,
 * while its record falls from +21.8 % (filled at 10 s) to -2.3 % (70 s). The pick now gets a row priced at its own bar and
 * the fast lane on the armed reserve at once; cold-pump, pressure, pump-share and over-cap parks do not take a live pick.
 */
class Aate9234RunnerPickDecidedNowTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aPickCarriesItsOwnBarPrice() {
        val p = RunnerHunter9230.Pick9230(0L, 1.0, 20.0, 2, 150.0)
        assertEquals(150.0e-9, p.priceSol9234, 1e-18)
        assertEquals("RUNNER_PICK_9230", RunnerHunter9230.ORIGIN_9234)
    }

    @Test fun thePickIsDispatchedTheMomentItIsMade() {
        val s = src("engine/truth/RunnerHunter9230.kt")
        assertTrue(s.indexOf("go(mint, p)") > s.indexOf("HeliusCurveTape8354.ask8354(mint, p.atMs)"))
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("RunnerHunter9230.dispatch9234 = dispatch9234@{ mint, pick ->"))
        assertTrue(bot.contains("pxSolOverride9234 = pick.priceSol9234, runnerPick9311 = pick)"))
        assertTrue("priced at its own bar when the launch tape has none",
            bot.contains(".takeIf { it > 0.0 } ?: pxSolOverride9234.takeIf { it.isFinite() && it > 0.0 }"))   // superseded by V5.0.9237: then the trade tape's last print
        assertTrue("not parked as cold dust or under pressure",
            bot.contains("!isRestoredVetted && !pick9234 && volumeH1 <= 0.0 && liquidityUsd < 1_500.0") &&
                bot.contains("pressureDecision.probationOnly && !sourceBrainHotRescue && !pick9234, source, mint, volumeH1 = volumeH1)"))
        val gtr = src("engine/GlobalTradeRegistry.kt")
        assertTrue(gtr.contains("!alreadyProbationVetted6273 && !runnerPick9234(addedBy, source, mint) && shouldDivertPumpToProbation("))
        assertTrue(gtr.contains("source.contains(\"USER_ADDED\", ignoreCase = true) || runnerPick9234(addedBy, source, mint)"))
        assertTrue("an armed fast-lane origin", src("engine/truth/FastLaneRetry9054.kt").contains("origin == RunnerHunter9230.ORIGIN_9234"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 339. A runner pick is decided while it is a pick (9234)"))
    }
}
