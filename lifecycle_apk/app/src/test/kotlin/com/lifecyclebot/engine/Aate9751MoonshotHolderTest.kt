package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415 as Hunter
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9751MoonshotHolderTest {
    private val now = 1_800_000_000_000L
    private fun read(state: Double?, at: Long, pct: Double, observed: Long) =
        PreTradeHardGate.holderProofDated8960(state, at, SafetyReport(
            topHolderPct = pct, topHolderObservedAtMs8522 = observed), now)

    private fun grade(value: Double) = Hunter.scoreCandidate(
        "fixture", "H", 7000.0, 4500.0, 1200.0, 1, 14, 5, true, topHolderPct = value,
        distinctBuyers60s = 10, smartMoneyBuys60s = 3, nativeLane = true,
        pressureAlreadyCounted = true, volumeAlreadyCounted = true, emitTelemetry = false)

    @Test fun undatedHolderCannotPromoteASetupOrMaskNewRisk() {
        assertEquals(Hunter.Tier.STRONG, grade(8.0).tier)
        for (at in listOf(0L, now - 120_001L, now + 1L)) {
            val v = grade(PreTradeHardGate.moonshotHolder9751(read(8.0, at, 12.0, at)))
            assertFalse("TOP_HOLDER_HEALTHY" in v.signalsFired)
            assertTrue("INDEPENDENT_BUYER_BREADTH_STRONG" in v.signalsFired)
            assertEquals(Hunter.Tier.NORMAL, v.tier)
        }
        val danger = grade(PreTradeHardGate.moonshotHolder9751(read(8.0, 0L, 61.0, now)))
        assertTrue("TOP_HOLDER_DANGEROUS" in danger.signalsFired)
        assertFalse("TOP_HOLDER_HEALTHY" in danger.signalsFired)
        assertEquals(55.0, PreTradeHardGate.moonshotHolder9751(read(55.0, 0L, -1.0, 0L)), 0.0)
    }

    @Test fun freshEvidenceRecoversWithoutGrantingSpendingAuthority() {
        for (pct in listOf(0.0, 12.0, 20.0)) {
            val snapshot = read(pct, now - 120_000L, -1.0, 0L)
            assertNull(snapshot.freshPct)
            assertEquals(Hunter.Tier.STRONG, grade(PreTradeHardGate.moonshotHolder9751(snapshot)).tier)
            val newer = read(65.0, 0L, pct, now - 1)
            assertEquals(pct, newer.freshPct!!, 0.0)
            assertEquals(Hunter.Tier.STRONG, grade(PreTradeHardGate.moonshotHolder9751(newer)).tier)
        }
        val conflicting = read(52.0, now - 100, 12.0, now)
        assertEquals(52.0, PreTradeHardGate.moonshotHolder9751(conflicting), 0.0)
        assertEquals(12.0, conflicting.freshPct!!, 0.0)
    }

    @Test fun theHunterAndItsCacheShareTheSameDatedRead() {
        val root = File("src/main/kotlin/com/lifecyclebot")
        val scorer = File(root, "v3/scoring/MoonshotTraderAI.kt").readText()
        assertTrue(scorer.contains("PreTradeHardGate.moonshotHolder9751(ts, System.currentTimeMillis())"))
        val cache = File(root, "engine/SpecialistBrainBridge7542.kt").readText().substringAfter("private fun fp(").substringBefore("return h")
        assertTrue(cache.contains("PreTradeHardGate.moonshotHolder9751(ts, nowMs).hashCode()"))
        assertTrue(Hunter.inBand9751(25000.0))
        for (x in listOf(25000.1, 0.0, -1.0, Double.NaN)) assertFalse(Hunter.inBand9751(x))
    }
}
