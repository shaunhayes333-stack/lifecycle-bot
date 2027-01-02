package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import com.lifecyclebot.engine.truth.TruePathLabel9264
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Source selection is based on witnessed coverage; these controlled prices are not historical wallet receipts. */
class Aate9320PathSourceCoverageTest {
    private val at = 1_796_581_725_599L
    private val until = at + 3_600_000L
    private val mint = "FE3Ks2qEkpqELyJzGaGPKQePM1wwawTJR6csS1pApump"
    private fun partial() = listOf(at + 5_000L to 0.000001, at + 35_000L to 0.00000101)
    private fun follow(rise: Double = 0.001) = (0..61).map { i ->
        at + 5_000L + i * 30_000L to 0.0001 * (1.0 + i * rise)
    }

    @Test fun unfinishedTapeUsesIndependentlyCompletedFollowWithoutMixingUnits() {
        val vault = follow()
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, partial()) { vault })
        assertEquals(vault, chosen.toList())
        assertEquals("VAULT_FOLLOW_9076", chosen.source9320)
        assertEquals("USD_PER_TOKEN", chosen.denomination9320)
        assertEquals("OPEN", chosen.tapeState9320)
        assertEquals("HORIZON_MARK", EdgeTruth9248.replay9308(chosen, at)?.status)
        assertEquals(3.0, requireNotNull(EdgeTruth9248.replay9308(chosen, at)?.completedNet), 1e-9)
    }

    @Test fun completedLosingFollowHasTheSameEligibilityAsWinningFollow() {
        val vault = follow(-0.001)
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, partial()) { vault })
        assertEquals("VAULT_FOLLOW_9076", chosen.source9320)
        assertEquals(-9.0, requireNotNull(EdgeTruth9248.replay9308(chosen, at)?.completedNet), 1e-9)
    }

    @Test fun completedFollowStopSurvivesInvalidLaterObservations() {
        val vault = listOf(at + 5_000L to 1.0, at + 35_000L to 0.8,
            at + 65_000L to Double.NaN, at + 2_000_000L to -1.0)
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, partial()) { vault })
        assertEquals("VAULT_FOLLOW_9076", chosen.source9320)
        assertEquals(vault, chosen.toList())
        assertEquals("STOP_OR_TRAIL", EdgeTruth9248.replay9308(chosen, at)?.status)
        assertEquals(-23.0, requireNotNull(EdgeTruth9248.replay9308(chosen, at)?.completedNet), 1e-9)
    }

    @Test fun invalidOnlyFollowRemainsUnknownInsteadOfRemovingItsBadQuote() {
        val vault = listOf(at + 5_000L to 1.0, at + 35_000L to Double.NaN, at + 65_000L to 0.8)
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, null) { vault })
        assertEquals(vault, chosen.toList())
        assertEquals("INVALID_PRICE", EdgeTruth9248.replay9308(chosen, at)?.status)
        assertNull(EdgeTruth9248.replay9308(chosen, at)?.completedNet)
    }

    @Test fun completedTapeStopSurvivesAnAvailableWinningFollow() {
        val tape = listOf(at + 5_000L to 1.0, at + 35_000L to 0.8)
        var reads = 0
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, tape) { reads++; follow() })
        assertEquals(0, reads)
        assertEquals(tape, chosen.toList())
        assertEquals("SOL_PER_TOKEN", chosen.denomination9320)
        assertEquals(-23.0, requireNotNull(EdgeTruth9248.replay9308(chosen, at)?.completedNet), 1e-9)
    }

    @Test fun completedLargeWinnerKeepsEveryOriginalPriceAndReturn() {
        val tape = listOf(at + 5_000L to 1.0, at + 35_000L to 60.0,
            at + 65_000L to 59.0, at + 1_805_000L to 58.0)
        val original = requireNotNull(EdgeTruth9248.replay9308(tape, at))
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, tape) { error("must not replace completed tape") })
        assertEquals(tape, chosen.toList())
        assertEquals(original, EdgeTruth9248.replay9308(chosen, at))
        assertTrue(requireNotNull(original.completedNet) > 5_000.0)
    }

    @Test fun ambiguousEntryCannotBeLaunderedThroughTheFollow() {
        val tape = listOf(at + 5_000L to 1.0, at + 5_000L to 1.1, at + 35_000L to 1.0)
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, tape) { error("ambiguous tape must remain unknown") })
        assertEquals("AMBIGUOUS_TIME", chosen.tapeState9320)
        assertNull(EdgeTruth9248.replay9308(chosen, at)?.completedNet)
    }

    @Test fun invalidOrderCannotBeLaunderedThroughTheFollow() {
        val tape = listOf(at + 35_000L to 1.0, at + 5_000L to 1.0)
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, tape) { error("invalid tape must remain unknown") })
        assertEquals("INVALID_TAPE", chosen.tapeState9320)
        assertEquals(tape, chosen.toList())
        assertNull(EdgeTruth9248.replay9308(chosen, at))
    }

    @Test fun invalidEntryCannotBeLaunderedThroughTheFollow() {
        val tape = listOf(at + 5_000L to Double.NaN, at + 35_000L to 1.0)
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, tape) { error("invalid entry must remain unknown") })
        assertEquals("INVALID_TAPE", chosen.tapeState9320)
        assertEquals(tape, chosen.toList())
    }

    @Test fun incompleteOrSparseAlternativeDoesNotReplaceTheTape() {
        val tape = partial()
        for (vault in listOf(follow().take(5), listOf(at + 5_000L to 1.0, at + 305_000L to 0.8, until to 0.7))) {
            val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, tape) { vault })
            assertEquals("LAUNCH_HOUR_8628", chosen.source9320)
            assertEquals(tape, chosen.toList())
        }
    }

    @Test fun conflictingOrInvalidAlternativeDoesNotReplaceTheTape() {
        val good = follow()
        val ambiguous = listOf(good.first(), good.first().first to good.first().second * 2) + good.drop(1)
        val invalid = good.toMutableList().also { it[1] = it[1].first to Double.NaN }
        for (vault in listOf(ambiguous, invalid, good.reversed())) {
            val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, partial()) { vault })
            assertEquals("LAUNCH_HOUR_8628", chosen.source9320)
            assertEquals(partial(), chosen.toList())
        }
    }

    @Test fun missingEntryCanUseObservedIndependentEntryAndHorizon() {
        val tape = listOf(at + 500_000L to 1.0)
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, tape) { follow() })
        assertEquals("NO_ENTRY", chosen.tapeState9320)
        assertEquals("VAULT_FOLLOW_9076", chosen.source9320)
    }

    @Test fun historicalCutoffCannotUseALaterArchivedFollowExit() {
        val cutoff = at + 1_790_000L
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, cutoff, partial()) { follow() })
        assertEquals("LAUNCH_HOUR_8628", chosen.source9320)
        assertNull(EdgeTruth9248.replay9308(chosen, at)?.completedNet)
    }

    @Test fun exactInRangeFollowDeadlineCanCompleteWithoutAFutureObservation() {
        val cutoff = at + 1_805_000L
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, cutoff, partial()) { follow() })
        assertEquals("VAULT_FOLLOW_9076", chosen.source9320)
        assertTrue(chosen.all { it.first <= cutoff })
        assertEquals(cutoff, chosen.last().first)
        assertEquals("HORIZON_MARK", EdgeTruth9248.replay9308(chosen, at)?.status)
    }

    @Test fun staleTapeHorizonCanUseIndependentlyWitnessedFollowCompletion() {
        val tape = partial() + (at + 2_000_000L to 0.000001)
        assertEquals("STALE_HORIZON", EdgeTruth9248.replay9308(tape, at)?.status)
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, tape) { follow(-0.001) })
        assertEquals("STALE_HORIZON", chosen.tapeState9320)
        assertEquals("VAULT_FOLLOW_9076", chosen.source9320)
        assertEquals(-9.0, requireNotNull(EdgeTruth9248.replay9308(chosen, at)?.completedNet), 1e-9)
    }

    @Test fun unavailableReaderLeavesTheOriginalUnfinishedEvidenceIntact() {
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, partial()) { error("temporarily unavailable") })
        assertEquals("LAUNCH_HOUR_8628", chosen.source9320)
        assertNull(EdgeTruth9248.replay9308(chosen, at)?.completedNet)
        assertNull(PerCoinTruth9256.pathChoice9320(at, until, null) { null })
    }

    @Test fun priorNoTapeFollowPathStillRetainsItsObservedIncompleteState() {
        val vault = follow().take(5)
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, null) { vault })
        assertEquals("NO_TAPE", chosen.tapeState9320)
        assertEquals("VAULT_FOLLOW_9076", chosen.source9320)
        assertNull(EdgeTruth9248.replay9308(chosen, at)?.completedNet)
    }

    @Test fun truePathColumnsCarryFullIdentityAndActualSourceDenomination() {
        val chosen = requireNotNull(PerCoinTruth9256.pathChoice9320(at, until, partial(), vaultRead = { follow() }, solUsd = 100.0))
        val columns = TruePathLabel9264.columns9264(chosen, at, "9266")
        val row = JSONObject(TruePathLabel9264.line9266(mint, at, columns))
        assertEquals(mint, row.getString("mint"))
        assertEquals(at, row.getLong("t"))
        assertEquals("VAULT_FOLLOW_9076", row.getString("tpSource9320"))
        assertEquals("SOL_PER_TOKEN", row.getString("tpDenomination9320"))
        assertEquals("OPEN", row.getString("tpTapeState9320"))
        assertEquals(3.0, row.getDouble("tpNet9266"), 1e-9)
        assertFalse(row.has("realizedWalletPnl"))
    }

    @Test fun untypedHistoricalInputDoesNotAcquireInventedSourceProvenance() {
        val row = JSONObject("{" + TruePathLabel9264.columns9264(follow(), at).removePrefix(",") + "}")
        assertFalse(row.has("tpSource9320"))
        assertFalse(row.has("tpDenomination9320"))
    }
}
