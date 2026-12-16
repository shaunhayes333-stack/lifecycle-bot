package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.GrowthObjective9512 as Growth
import com.lifecyclebot.engine.truth.GrowthReplayEvidence9528 as Replay
import org.junit.Assert.*
import org.junit.Test

class Aate9528GrowthObjectiveTest {
    private fun closes(vararg pct: Double) = pct.mapIndexed { i, r -> Growth.Close9512(i + 1L, Double.NaN, r) }

    @Test fun aLargeRunnerCannotBeTurnedIntoNegativeGrowthByTheTaylorSeries() {
        val exact = Growth.atFraction9512(closes(10_000.0, 10_000.0), .12)
        assertEquals(kotlin.math.ln(13.0), exact.meanLog, 1e-12)
        assertEquals(0.0, exact.se, 0.0)
        assertTrue(exact.toGoal.isFinite())
    }

    @Test fun identicalFirstTwoMomentsDoNotDetermineAccountGrowth() {
        val a = listOf(0.0, 0.0, 300.0)
        val b = listOf(-100.0, 200.0, 200.0)
        assertEquals(a.sum(), b.sum(), 0.0)
        assertEquals(a.sumOf { it * it }, b.sumOf { it * it }, 0.0)
        assertTrue(Growth.doorGrowth9512(3.0, a.sum(), a.sumOf { it * it }, 1.0).isNaN())
        assertTrue(Growth.atFraction9512(closes(*a.toDoubleArray()), 1.0).meanLog > 0)
        assertEquals(Double.NEGATIVE_INFINITY, Growth.atFraction9512(closes(*b.toDoubleArray()), 1.0).meanLog, 0.0)
    }

    @Test fun aTotalLossRemainsRuinAtFullFraction() {
        val result = Growth.atFraction9512(closes(100.0, -100.0, 200.0), 1.0)
        assertEquals(3, result.n)
        assertEquals(1, result.ruined)
        assertEquals(Double.NEGATIVE_INFINITY, result.meanLog, 0.0)
        assertTrue(result.toGoal.isInfinite())
        assertTrue(Growth.line9512("scenario", result).contains("state=RUIN"))
    }

    @Test fun lossesIncludingEntryFeesAreNeverClippedToPrincipal() {
        assertEquals(kotlin.math.ln(.899), Growth.logGrowth9528(-101.0, .1), 1e-12)
        assertEquals(Double.NEGATIVE_INFINITY, Growth.logGrowth9528(-101.0, 1.0), 0.0)
        assertEquals(kotlin.math.ln(.9), Growth.logGrowth9528(-100.0, .1), 1e-12)
    }

    @Test fun unknownOutcomesDoNotDisappearFromThePopulationOrPermitAGoalProjection() {
        val x = Growth.atFraction9512(closes(100.0, Double.NaN, -10.0), .1)
        assertEquals(2, x.n); assertEquals(1, x.missing)
        assertTrue(x.meanLog.isNaN()); assertTrue(x.toGoal.isInfinite())
        assertTrue(Growth.line9512("sample", x).contains("observed=2 unknown=1"))
    }

    @Test fun invalidFractionsAreNotLeveragedOrResizedScenarios() {
        for (f in listOf(0.0, -1.0, 1.00001, Double.NaN, Double.POSITIVE_INFINITY)) {
            val x = Growth.atFraction9512(closes(20.0, -10.0), f)
            assertEquals(2, x.missing); assertEquals(0, x.n); assertTrue(x.meanLog.isNaN())
        }
        assertTrue(Growth.fractionAt25_9512(1.0, 25.0001).isNaN())
        assertEquals(1.0, Growth.fractionAt25_9512(1.0, 25.0), 0.0)
    }

    @Test fun invalidReturnsRemainUnknownAndTinyReturnsKeepPrecision() {
        assertTrue(Growth.logGrowth9528(Double.POSITIVE_INFINITY, .1).isNaN())
        assertTrue(Growth.logGrowth9528(Double.NEGATIVE_INFINITY, .1).isNaN())
        assertEquals(1e-20, Growth.logGrowth9528(1e-16, .01), 1e-35)
        assertTrue(Growth.logGrowth9528(1e300, .12).isFinite())
    }

    @Test fun anImpossibleBalanceWalkRetainsTheEarlierRows() {
        val x = Growth.observed9512(listOf(Growth.Close9512(3, .1, 10.0),
            Growth.Close9512(2, 100.0, 100.0), Growth.Close9512(1, -.5, -10.0)), 1.0)
        assertEquals(1, x.n); assertEquals(2, x.missing); assertTrue(x.meanLog.isNaN())
        val missing = Growth.observed9512(closes(10.0, 20.0), Double.NaN)
        assertEquals(2, missing.missing)
    }

    @Test fun aMissingCashCloseCannotBeSkippedWhileReconstructingEarlierEquity() {
        val x = Growth.observed9512(listOf(Growth.Close9512(3, .1, 10.0),
            Growth.Close9512(2, Double.NaN, 10.0), Growth.Close9512(1, -.5, -10.0)), 1.0)
        assertEquals(1, x.n); assertEquals(2, x.missing); assertTrue(x.meanLog.isNaN())
    }

    @Test fun inferredStakeCannotRepairContradictoryCashAndReturnSigns() {
        assertTrue(Growth.medianStake9512(listOf(Growth.Close9512(1, -.1, 10.0))).isNaN())
        assertEquals(.2, Growth.medianStake9512(listOf(Growth.Close9512(1, 0.0, 0.0, .2))), 0.0)
    }

    @Test fun fractionsUseTheSameCapitalDenominatorAsTheNetReturn() {
        // 0.10 SOL principal + 0.01 entry fee, 0.15 SOL net sale. Net=0.04 on 0.11 spent.
        val spent = .11
        val net = .04
        val equity = .5
        val pct = net / spent * 100
        assertEquals(kotlin.math.ln1p(net / equity), Growth.logGrowth9528(pct, spent / equity), 1e-12)
    }

    private fun receipt(i: Long = 1L, net: Double? = 10_000.0, mode: String = "live") = Replay.Receipt9528(
        Replay.Identity9528("GATE", "MOONSHOT", "FullMint${i}11111111111111111111111111111pump", i,
            "RECIPE_COST3", "{\"tradingMode\":\"$mode\"}"), i + 100L, i + 90L, if (net == null) "NO_TAPE" else "CLOSED", net)

    @Test fun receiptBookRetainsFullIdentityModeAndMissingLabels() {
        val b = Replay.Book9528(4)
        b.note(receipt()); b.note(receipt(mode = "paper")); b.note(receipt(2, null))
        assertEquals(3, b.snapshot().size)
        val report = b.report(.12, 4)
        assertTrue(report.contains(receipt().identity.mint))
        assertTrue(report.contains("retained=3/4")); assertTrue(report.contains("NO_TAPE"))
        assertTrue(report.contains("actualStakeEquityFill=UNJOINED")); assertTrue(report.contains("TARGET_REPLAY"))
        assertTrue(report.contains("costs=RECIPE_MODEL")); assertFalse(report.contains("protects"))
    }

    @Test fun duplicatesCannotOverwriteACommittedCoinOrMultiplyItsGrowth() {
        val b = Replay.Book9528(3)
        b.note(receipt()); b.note(receipt()); b.note(receipt().copy(netPct = -10.0))
        assertEquals(1, b.snapshot().size)
        assertNull(b.snapshot().single().netPct)
        assertTrue(b.report(.12, 3).contains("duplicates=1 conflicts=1"))
        assertTrue(b.report(.12, 3).contains("CONFLICTING_RECEIPT"))
    }

    @Test fun boundedReportingDisclosesEvictionAndOutputOmission() {
        val b = Replay.Book9528(3)
        for (i in 1L..10L) b.note(receipt(i))
        assertEquals(listOf(8L, 9L, 10L), b.snapshot().map { it.identity.decisionAtMs })
        assertTrue(b.report(.12, 2).contains("retained=3/3 omitted=1 evicted=7"))
        assertTrue(b.report(.12, 0).contains("omitted=3"))
    }

    @Test fun aFutureCutoffCannotBeAcceptedBeforeItsAvailabilityTime() {
        val b = Replay.Book9528(3)
        b.note(receipt().copy(availableAtMs = 80L))
        b.note(receipt().copy(netPct = Double.NaN))
        assertTrue(b.snapshot().isEmpty())
        assertTrue(b.report(.12, 3).contains("unreadable=2"))
    }
}
