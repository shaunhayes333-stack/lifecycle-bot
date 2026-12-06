package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChainConfirm8950
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import com.lifecyclebot.engine.truth.MarketCohort8701
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9310 — a population's label cannot withhold the data needed to assess a new coin. */
class Aate8969DiscoverySkipTest {
    private fun stat(n: Int, mean: Double, se: Double, lost: Int = 0) =
        ForwardReturnLabeler7731.CellStat("ORIGIN8701_PUMP_FRESH_LT5K", n, mean, 0.1, 0.02, se, lost)

    @Test fun onlyAClearLossOnEnoughResolvedLabelsCounts() {
        assertTrue(MarketCohort8701.clearlyLosingStat8969(stat(1300, -13.6, 1.0)))
        assertFalse("one SE is the door's bar, not this one", MarketCohort8701.clearlyLosingStat8969(stat(1300, -1.5, 1.0)))
        assertFalse("thin", MarketCohort8701.clearlyLosingStat8969(stat(99, -20.0, 1.0)))
        assertFalse("too many labels never resolved", MarketCohort8701.clearlyLosingStat8969(stat(100, -20.0, 1.0, lost = 50)))
        assertFalse(MarketCohort8701.clearlyLosingStat8969(null))
    }

    @Test fun missingStageStillNamesItsOwnHistoryAndPrice() {
        assertEquals(setOf(ChainConfirm8950.Input8950.HISTORY, ChainConfirm8950.Input8950.PRICE_DEPTH),
            ChainConfirm8950.inputsOf8950(listOf("STAGE", "PRICE")))
        assertEquals(setOf(ChainConfirm8950.Input8950.SUPPLY, ChainConfirm8950.Input8950.PRICE_DEPTH),
            ChainConfirm8950.inputsOf8950(listOf("MCAP")))
    }

    @Test fun wired() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChainConfirm8950.kt").readText()
        val body = src.substringAfter("fun confirm8950(").substringBefore("internal val DISCOVERY_USES_8969")
        assertFalse("old aggregate labels cannot prevent hydration", body.contains("MarketCohort8701"))
        assertFalse("a new mint does not need a prior winning pocket to be read", body.contains("cohortSkip"))
        assertTrue(body.contains("for (input in inputs) ask8950(local, input, use, nowMs)"))
        assertTrue("the queue still bounds resource use", src.contains("readQueue9052.offer(key,priority"))
        assertTrue("holding and exit requests retain their own reserved worker", src.contains("urgentOnly = worker == 0"))
        assertTrue(ChainConfirm8950.skipLine8969().startsWith("discoverySkipped8969{"))
        assertTrue(ChainConfirm8950.skipLine8969().contains("legacyCohortVeto=off"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/DiagnosisBrief8438.kt").readText().contains("ChainConfirm8950.skipLine8969()"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/market/PocketRecovery8961.kt").readText().contains("requested8969[row.mint] = nowMs"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 154. What cannot be traded is not drawn from the chain (8969)"))
    }
}
