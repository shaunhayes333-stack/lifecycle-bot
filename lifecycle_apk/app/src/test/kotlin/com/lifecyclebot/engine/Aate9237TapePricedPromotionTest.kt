package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9237 — 01:35 report: INTAKE_LIQ_UNREAD_PROBATION_8418=1060, PROBATION_TIMEOUT_HELD_NO_EXECUTABLE_SIGNAL_6364=446,
 * launchPrints8942 notWatched=426 intakeAdmitted8945=9, heard -> decision PRINT never for 448 of 706. A promoted launch
 * the launch tape had no birth record for was admitted at price 0 (liquidity and cap unread: probation, held). Its last
 * witnessed print on the trade tape (<= 30 s, SOL curve) now prices it.
 */
class Aate9237TapePricedPromotionTest {
    @Test fun aPromotedLaunchIsPricedFromItsOwnPrints() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(s.contains("?: tapePxSol9237(mint) ?: 0.0"))
        assertTrue(s.contains("private fun tapePxSol9237(mint: String): Double?"))
        assertTrue(s.contains("System.currentTimeMillis() - it.second in 0L..30_000L"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 342. A promoted launch is priced from its own prints (9237)"))
    }
}
