package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 9640: stopping the service cancels protective startup work; cancellation is not a failed sweep. */
class Aate9640StartupCancellationTest {
    @Test fun botServiceUsesTheCommonRemainingBasisAtRestart() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val block = source.substringAfter("V5.0.6538 §LEGACY_MINT_ATTRIBUTION_SWEEP")
            .substringBefore("for (ts in status.tokens.values)")
        assertTrue(block.contains("remainingCostBasis9640(canonical)"))
        assertFalse(block.contains("canonical.entryCostSol.coerceAtLeast(1e-18)"))
        assertTrue(block.contains("soldCostBasisSol=") && block.contains("remainingCostSol="))
    }

    @Test fun bothStartupSweepCatchBoundariesRethrowCancellationBeforeLogging() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val block = source.substringAfter("// V5.9.430 — START-UP HARD-FLOOR CATCH-UP SWEEP")
            .substringBefore("// V5.9.621")
        val rethrow = "if (e is kotlinx.coroutines.CancellationException) throw e"
        assertEquals(2, Regex(Regex.escape(rethrow)).findAll(block).count())
        val inner = block.substringBefore("kotlinx.coroutines.delay(250L)")
        assertTrue(inner.indexOf(rethrow) < inner.indexOf("startup-sweep error for"))
        assertTrue(block.contains("confirmed close(s)"))
        val outer = block.substringAfter("confirmed close(s)")
        assertTrue(outer.contains(rethrow))
        assertTrue(outer.indexOf(rethrow) < outer.indexOf("Startup hard-floor sweep failed"))
        assertFalse("cancellation must not be converted into an ordinary failure branch",
            block.contains("CancellationException) { ErrorLogger.error"))
    }
}
