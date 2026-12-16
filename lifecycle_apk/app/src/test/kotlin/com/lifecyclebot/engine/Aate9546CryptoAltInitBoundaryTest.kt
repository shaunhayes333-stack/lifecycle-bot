package com.lifecyclebot.engine

import com.lifecyclebot.perps.CryptoAltTrader
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9546 — CryptoAlt's init timeout is a deadline, not a lost late completion. */
class Aate9546CryptoAltInitBoundaryTest {
    @Test fun completionBeforeAndAtDeadlineApplyOnceWhileAfterDeadlineAwaitsReceipt() {
        assertEquals(
            CryptoAltTrader.InitBoundaryAction9546.APPLY,
            CryptoAltTrader.initBoundaryAction9546(completedWithinBudget = true, receiptReady = true),
        )
        assertEquals(
            CryptoAltTrader.InitBoundaryAction9546.APPLY,
            CryptoAltTrader.initBoundaryAction9546(completedWithinBudget = false, receiptReady = true),
        )
        assertEquals(
            CryptoAltTrader.InitBoundaryAction9546.AWAIT_RECEIPT,
            CryptoAltTrader.initBoundaryAction9546(completedWithinBudget = false, receiptReady = false),
        )
    }

    @Test fun oneSharedPlanOwnsModeEnableAndStartForBothCompletionPaths() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val region = source.substringAfter("val applyCryptoAltPlan9546")
            .substringBefore("bootstrapPhase6516(\"TRADER_ENGINES_STARTED\")")
        assertEquals(1, Regex("CryptoAltTrader\\.setLiveMode\\(").findAll(region).count())
        assertEquals(1, Regex("CryptoAltTrader\\.setEnabled\\(").findAll(region).count())
        assertEquals(1, Regex("CryptoAltTrader\\.start\\(").findAll(region).count())
        assertTrue(region.contains("awaitInitialization9546()"))
        assertTrue(region.contains("ConfigStore.load(applicationContext)"))
        assertTrue(region.contains("CryptoAltTrader.stop()"))
    }
}
