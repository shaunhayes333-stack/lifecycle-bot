package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AateA03SpecialistExitLotTest {
    @Test fun evaluatedLotOwnsAllQualityAndMoonshotTerminalDispatches() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        for (reason in listOf("QUALITY_DEAD_PRICE", "QUALITY_STALE_PRICE", "QUALITY_\${exitSignal.name}",
            "MOONSHOT_STALE_PRICE", "MOONSHOT_\${exitSignal.name}", "FALLBACK_MOONSHOT_\${sig.name}")) {
            val section = source.substringAfter("reason = \"$reason\"")
            assertTrue(reason, section.substringBefore(")").contains("expectedLot = evaluatedLotA03"))
            val afterSell = section.substringAfter(")")
            assertTrue(reason, afterSell.substringBefore("closePosition(").contains(".settled8521()"))
            assertTrue(reason, afterSell.substringBefore("closePosition(").contains("specialistCloseConfirmed8521("))
        }
    }
}
