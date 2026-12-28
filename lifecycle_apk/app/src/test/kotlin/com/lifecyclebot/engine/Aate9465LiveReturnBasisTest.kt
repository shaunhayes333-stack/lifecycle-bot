package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PositionDisplayTruth8078 as P
import com.lifecyclebot.engine.truth.LaunchEdge9275
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import java.io.File

/** Same live return owner, same denominator and source clock. BTC's later retracement is an explicit fixture,
 * not a claim that the exported 60.8–64.0% marks witnessed a missed trail. Full consumer methods also run in the host receipt. */
class Aate9465LiveReturnBasisTest {
    private val mint = "C5xph2yL6gMdxmuLGxJBkGpmuDFfyi5fqkBNhvL6pump"
    private val scope = P.ProfitScope9465(mint, "LIVE_RECOVERED_6686:C5xph2yL6gMdxmuL:runtime", 1792533944000, 1)
    private val at = 1_800_000_000_000L
    private fun view(net: Double, cost: Double = .030605, qty: Double = 1550.356373, age: Long = 0L) = P.View(
        entryUsd = .000566962984, qty = qty, costSol = cost, markUsd = .0018854366650732043,
        markSource = "HELD_QUANTITY_EXIT_ESTIMATE", markAgeMs = age, markVerified = true,
        canonicalBasis = true, basisOk = true, basisReason = "", pnlPct = net,
        pnlSol = cost * net / 100.0, valueSol = cost * (1.0 + net / 100.0),
        executablePnlPct = net, executablePnlSol = cost * net / 100.0,
    )
    private fun mark(net: Double, time: Long, cost: Double = .030605, qty: Double = 1550.356373): P.ProfitReturn9465 {
        val v = view(net, cost, qty); P.witnessProfit9465(scope, v, time)
        return P.profitReturnFromView9465(scope, v, time)!!
    }
    @Before fun before() { P.resetProfitWitnessForTest9465() }
    @After fun after() { P.resetProfitWitnessForTest9465() }

    @Test fun btcUsesEconomicReturnWhileItsRawPriceRemainsDistinct() {
        val p = mark(64.0, at)
        val current = P.profitReturnFromView9465(scope, view(61.14), at + 1000)!!
        assertEquals(61.14, current.pnlPct, 0.0); assertEquals(64.0, current.peakPct, 0.0)
        assertEquals(p.comparisonKey, current.comparisonKey)
        assertEquals(232.55, (.0018854366650732043 / .000566962984 - 1.0) * 100.0, .01)
        assertFalse(RunnerDoctrine8584.trailBreached8630("MOONSHOT", current.pnlPct, current.peakPct))
    }

    @Test fun btcSyntheticRetracementUsesTheActualDoctrineTrail() {
        fun due(net: Double, time: Long): Boolean { val p = mark(net, time)
            return RunnerDoctrine8584.trailDue8759(p.comparisonKey, "MOONSHOT", p.pnlPct, p.peakPct, p.markAtMs) }
        assertFalse(due(64.0, at)); assertFalse(due(64.0, at + 1)); assertFalse(due(20.0, at + 2))
        assertTrue(due(20.0, at + 3))
        val raw = ((1.0 + 231.0 / 100.0) / (1.0 + 64.0 / 100.0) * 1.2 - 1.0) * 100.0
        assertFalse("the old mixed-basis check misses this controlled continuation", RunnerDoctrine8584.trailBreached8630("MOONSHOT", raw, 64.0))
        assertFalse(RunnerDoctrine8584.holds8584("MOONSHOT", "RAPID_TRAILING_STOP", 20.0, 64.0))
    }

    @Test fun launchHoldUsesTheSameEconomicComparisonAndSafetyStillPasses() {
        mark(64.0, at); val p = mark(-5.0, at + 1)
        assertFalse(LaunchEdge9275.holdsPure9275("RAPID_TRAILING_STOP", p.pnlPct, p.peakPct, 1000, false))
        for (reason in listOf("MANUAL", "RUG_DETECTED", "LIQUIDITY_PULLED", "HARD_STOP")) {
            assertFalse(LaunchEdge9275.holdsPure9275(reason, 80.0, 100.0, 1000, false))
            assertFalse(RunnerDoctrine8584.holds8584("MOONSHOT", reason, 80.0, 100.0))
        }
    }

    @Test fun partialKeepsItsUnitBasisAndPeak() {
        val first = mark(64.0, at)
        val partial = mark(60.0, at + 1, .030605 * .75, 1550.356373 * .75)
        assertEquals(first.comparisonKey, partial.comparisonKey); assertEquals(64.0, partial.peakPct, 0.0)
    }

    @Test fun correctedCostResetsOnlyTheComparableWindow() {
        val old = mark(64.0, at, .0519, 1000.0)
        val revised = view(20.0, .052872, 1000.0)
        assertNull(P.profitReturnFromView9465(scope, revised, at + 1))
        P.witnessProfit9465(scope, revised, at + 1)
        val next = P.profitReturnFromView9465(scope, revised, at + 1)!!
        assertEquals(20.0, next.peakPct, 0.0); assertNotEquals(old.comparisonKey, next.comparisonKey)
        assertFalse(RunnerDoctrine8584.trailBreached8630("MOONSHOT", next.pnlPct, next.peakPct))
    }

    @Test fun differentMintLotEntryAndGenerationCannotBorrowTheWitness() {
        mark(64.0, at)
        for (other in listOf(scope.copy(mint = mint + "other"), scope.copy(positionId = "reentry"),
            scope.copy(entryTime = scope.entryTime + 1), scope.copy(generation = 2))) {
            assertNull(P.profitReturnFromView9465(other, view(20.0), at + 1))
        }
    }

    @Test fun restartDoesNotTurnAHistoricalPeakIntoCurrentBasisProof() {
        val before = mark(64.0, at); P.resetProfitWitnessForTest9465()
        assertNull(P.profitReturnFromView9465(scope, view(20.0), at + 1))
        val rebuilt = mark(20.0, at + 2)
        assertEquals(20.0, rebuilt.peakPct, 0.0); assertNotEquals(before.comparisonKey, rebuilt.comparisonKey)
        assertEquals(30.0, mark(30.0, at + 3).peakPct, 0.0)
    }

    @Test fun anEqualQuantityQuoteFromBeforeTheEntryCannotRebuildTheWindow() {
        val newer = scope.copy(entryTime = at + 1)
        P.witnessProfit9465(newer, view(64.0), at)
        assertNull(P.profitReturnFromView9465(newer, view(20.0), at + 2))
        P.witnessProfit9465(newer, view(20.0), at + 2)
        assertEquals(20.0, P.profitReturnFromView9465(newer, view(20.0), at + 2)!!.peakPct, 0.0)
    }

    @Test fun missingStaleNonfiniteAndInvalidUnitReadsStayUnknown() {
        mark(64.0, at)
        for (v in listOf(view(20.0).copy(markVerified = false), view(20.0).copy(basisOk = false),
            view(Double.NaN), view(20.0, cost = 0.0), view(20.0, qty = Double.NaN), view(20.0, age = -1), view(20.0, age = 30001))) {
            assertNull(P.profitReturnFromView9465(scope, v, at + 50000))
        }
    }

    @Test fun oneQuoteCannotBecomeTwoConfirmingMarksWhenTheRawClockMoves() {
        mark(64.0, at)
        val first = P.profitReturnFromView9465(scope, view(20.0, age = 100), at + 100)!!
        val repeat = P.profitReturnFromView9465(scope, view(20.0, age = 200), at + 200)!!
        assertEquals(first.markAtMs, repeat.markAtMs)
        assertFalse(RunnerDoctrine8584.trailDue8759(first.comparisonKey, "MOONSHOT", first.pnlPct, first.peakPct, first.markAtMs))
        assertFalse(RunnerDoctrine8584.trailDue8759(repeat.comparisonKey, "MOONSHOT", repeat.pnlPct, repeat.peakPct, repeat.markAtMs))
    }

    @Test fun outOfOrderMarksCannotRewriteTheComparablePeak() {
        mark(64.0, at + 10)
        P.witnessProfit9465(scope, view(100.0), at)
        assertNull(P.profitReturnFromView9465(scope, view(100.0), at))
        assertEquals(64.0, P.profitReturnFromView9465(scope, view(20.0), at + 11)!!.peakPct, 0.0)
    }

    @Test fun anOldHighCannotWaiveCorroborationForANewBasisWindow() {
        mark(20.0, at)
        P.witnessProfit9465(scope, view(500.0), at + 1)
        assertEquals(20.0, P.profitReturnFromView9465(scope, view(20.0), at + 2)!!.peakPct, 0.0)
        assertTrue(P.jumpNeedsCorroboration8128(20.0, 500.0))
    }

    @Test fun comparisonMetadataIsBoundedAndTheLatestPositionIsRetained() {
        for (i in 0..2001) P.witnessProfit9465(scope.copy(positionId = "position-$i"), view(20.0), at + i)
        assertEquals(2000, P.profitWitnessCountForTest9465())
        assertNotNull(P.profitReturnFromView9465(scope.copy(positionId = "position-2001"), view(20.0), at + 2002))
    }

    @Test fun rawStopPolicyAndOrdinarySameBasisControlsAreUnchanged() {
        assertNotNull(CoinExit9452.decideLoss9456(-15.0, 15.0)); assertNull(CoinExit9452.decideLoss9456(-14.9, 15.0))
        assertNull(CoinExit9452.decide9832(1.0, 12.0, 12.0, Double.NaN, false))
        assertTrue(RunnerDoctrine8584.trailBreached8630("MOONSHOT", 20.0, 64.0))
        assertFalse(RunnerDoctrine8584.trailBreached8630("MOONSHOT", 50.0, 64.0))
    }

    @Test fun everyRepairedConsumerUsesTheProjectionAndItsOwnMarkClock() {
        fun src(name: String) = File("src/main/kotlin/com/lifecyclebot/engine/$name").readText()
        val bot = src("BotService.kt").substringAfter("private fun doctrineTrail8630(").substringBefore("private fun requestSellOffLoop7288(")
        assertTrue(bot.contains("PositionDisplayTruth8078.profitReturn9465(ts)"))
        assertEquals(3, Regex("current9465, peak9465, markAt9465").findAll(bot).count())
        assertFalse(bot.contains("entry.positionId, pnlPct, peakPct, ts.lastPriceUpdate"))
        val door = src("Executor.kt").substringAfter("private fun runnerDoctrineHolds8584(").substringBefore("private fun moonbagWouldAct7349(")
        assertTrue(door.contains("profit9465?.pnlPct ?: Double.NaN")); assertTrue(door.contains("reason, pnl, peak9465,"))
        val launch = src("truth/LaunchEdge9275.kt").substringAfter("fun holds9275(").substringBefore("fun statusLine9275(")
        assertTrue(launch.contains("PositionDisplayTruth8078.profitReturn9465(ts, nowMs)")); assertTrue(launch.contains("holdsPure9275(reason, pnl, peak9465,"))
        val peak = src("truth/PositionDisplayTruth8078.kt")
        assertTrue(peak.contains("if (v.pnlPct > pos.peakGainPct) pos.peakGainPct = v.pnlPct"))
        assertFalse(peak.substringAfter("fun profitReturn9465(").substringBefore("internal fun resetProfitWitnessForTest9465").contains("PositionExcursion8082"))
    }
}
