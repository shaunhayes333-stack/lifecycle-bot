package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntryHydrationWake9641
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9641EntryHydrationWakeTest {
    private fun snap(rev: Long, price: Double, at: Long) =
        EntryHydrationWake9641.Snapshot9641(rev, price, at)

    @Test fun firstAcceptedProviderPriceAdvancesTheExactPreLaneWait() {
        assertEquals(EntryHydrationWake9641.Outcome9641.ADVANCED,
            EntryHydrationWake9641.outcome9641(snap(4, 0.0, 0), snap(5, 0.00012, 12_000)))
    }

    @Test fun unchangedOrMissingPriceCannotCreateAReplayLoop() {
        assertEquals(EntryHydrationWake9641.Outcome9641.UNCHANGED,
            EntryHydrationWake9641.outcome9641(snap(5, 0.00012, 12_000), snap(5, 0.00012, 12_000)))
        assertEquals(EntryHydrationWake9641.Outcome9641.NO_USABLE_PRICE,
            EntryHydrationWake9641.outcome9641(snap(4, 0.0, 0), snap(8, Double.NaN, 13_000)))
        assertEquals(EntryHydrationWake9641.Outcome9641.NO_USABLE_PRICE,
            EntryHydrationWake9641.outcome9641(snap(4, 0.0, 0), snap(8, 0.00012, 0)))
    }

    @Test fun aNewObservationOrCorrectedPriceIsCausalEvenWhenRevisionWasThrottled() {
        assertEquals(EntryHydrationWake9641.Outcome9641.ADVANCED,
            EntryHydrationWake9641.outcome9641(snap(5, 0.00012, 12_000), snap(5, 0.00013, 12_001)))
        assertEquals(EntryHydrationWake9641.Outcome9641.ADVANCED,
            EntryHydrationWake9641.outcome9641(snap(5, 0.00012, 12_000), snap(5, 0.00013, 12_000)))
    }

    @Test fun unrelatedRevisionsAndOlderPricesCannotSpendAReplay() {
        for (after in listOf(snap(8, 0.00012, 12_000), snap(9, 0.00013, 11_999)))
            assertEquals(EntryHydrationWake9641.Outcome9641.UNCHANGED,
                EntryHydrationWake9641.outcome9641(snap(5, 0.00012, 12_000), after))
    }

    @Test fun sourceBindsWakeToGenerationModeAndTokenIdentityThenRunsFullPipeline() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val fn = s.substringAfter("private fun requestEntryHydration6647")
            .substringBefore("// ═══════════════════════════════════════════════════════════════════════════")
        assertTrue(fn.contains("val hydrationGeneration9641 = BotRuntimeController.currentGeneration()"))
        assertTrue(fn.contains("val hydrationPaper9641 = RuntimeModeAuthority.isPaper()"))
        assertTrue(fn.contains("BotRuntimeController.isLiveGeneration(hydrationGeneration9641)"))
        assertTrue(fn.contains("RuntimeModeAuthority.isPaper() != hydrationPaper9641"))
        assertTrue(fn.contains("currentRow9641 !== ts"))
        assertTrue(fn.contains("fastLaneEvaluate7277("))
        assertTrue(fn.contains("ENTRY_HYDRATION_LANDED_9641"))
        assertTrue(fn.contains("HeardClock9075.strictBudgetRemaining9642(mint) ?: 0L) > 0L"))
        assertTrue(fn.contains("invokeOnCompletion { entryHydrationPending6647.remove(mint) }"))
        assertTrue(fn.indexOf("handoffEntryHydration9641(afterFanout9641)") <
            fn.indexOf("tryFallbackPriceData(mint, ts)"))
        assertTrue(fn.contains("if (!hydrationAnswerHandedOff9641)"))
        assertFalse(fn.contains("executor.liveBuy"))
        assertFalse(fn.contains("FinalDecisionGate.evaluate"))
        val report = File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText()
        assertTrue(report.contains("EntryHydrationWake9641.line9641()"))
    }
}
