package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.RunnerPlan8153.Plan8153
import com.lifecyclebot.engine.truth.HeldExitQuote8189
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** Exercises actual runtime readers: the pure plan already allowed these lanes but its callers excluded them. */
class Aate8521RunnerCapabilityTest {
    private val entryMs = System.currentTimeMillis() - 60_000L

    private fun token(lane: String, suffix: String, peak: Double, paper: Boolean = false) = TokenState(
        mint = "runner8521_${lane}_${suffix}_${System.nanoTime()}",
        position = Position(qtyToken = 1_000.0, entryPrice = 1.0, entryTime = entryMs,
            tradingMode = lane, isPaperPosition = paper, peakGainPct = peak,
            entryPolicySnapshot = "style=QUICK_FLIP;entryTactic=BREAKOUT"),
    )

    private fun assertReaders(ts: TokenState, expected: Plan8153) {
        val basis = RunnerPlan8153.basis8153(expected)
        assertEquals(ts.position.tradingMode, expected, RunnerLive8153.plan8153(ts))
        assertEquals(basis, TradeExitContract8077.runnerBasis8136(ts))
        assertEquals(basis, ExitTruthArbiter8144.runnerBasis8144(ExitTruthArbiterLive8144.inputsFor8144(ts, 1.3)))
    }

    @Test fun everyNativeLaneNeedsPositionEvidenceAndKeepsItsEntryContract() {
        val born = setOf("MOONSHOT", "SHITCOIN", "EXPRESS", "PROJECT_SNIPER")
        val lanes = listOf("BLUECHIP", "CASHGEN", "QUALITY", "CYCLIC", "SHITCOIN", "MOONSHOT",
            "TREASURY", "CORE", "EXPRESS", "DIP_HUNTER", "PROJECT_SNIPER", "MANIPULATED")
        for (lane in lanes) {
            assertEquals(lane, lane in born, TradeExitContract8077.runnerFromEntryLane8104(lane, false))
            assertFalse(TradeExitContract8077.runnerFromEntryLane8104(lane, true))
            for (paper in listOf(false, true)) {
                val ts = token(lane, "unproven", 0.0, paper)
                assertReaders(ts, Plan8153.SCALP)
                assertFalse(TradeExitContract8077.runnerFromEntry8104(ts))
                assertFalse(RunnerGrab7967.holdingRunner8018(ts))
            }
        }
    }

    @Test fun contractLanesAndCorePromoteAtTheirExistingVerifiedPeakOnly() {
        for ((lane, threshold) in listOf("MANIPULATED" to 50.0, "DIP_HUNTER" to 50.0, "CORE" to 100.0)) {
            for (paper in listOf(false, true)) {
                for (unproven in listOf(threshold - 0.01, Double.NaN, Double.POSITIVE_INFINITY, 100_000.0)) {
                    assertReaders(token(lane, "below_or_invalid", unproven, paper), Plan8153.SCALP)
                }
                val ts = token(lane, "proven", threshold, paper)
                assertReaders(ts, Plan8153.RUNNER_PROMOTED)
                assertEquals(!paper, TradeExitContract8077.runnerFromEntry8104(ts))
                assertTrue(RunnerGrab7967.holdingRunner8018(ts))
                assertNotNull(RunnerGrab7967.tiersFor7967(ts))
                assertEquals(RunnerPlan8153.Promotion8153.PROMOTE_PROVEN_PEAK,
                    RunnerLive8153.promotion8153(ts, threshold, standingDown = false, nowMs = entryMs + 60_000L))
            }
        }
    }

    @Test fun provenPromotionLatchSurvivesRestoredPeakWithoutPromotingANewLot() {
        for ((lane, threshold) in listOf("MANIPULATED" to 50.0, "DIP_HUNTER" to 50.0, "CORE" to 100.0)) {
            val ts = token(lane, "latched", threshold)
            val verdict = RunnerLive8153.promotion8153(ts, threshold, standingDown = false, nowMs = entryMs + 60_000L)
            assertTrue(RunnerPlan8153.promotes8153(verdict))
            try {
                assertTrue(RunnerLive8153.latchPromotion8153(ts))
                val restored = ts.copy(position = ts.position.copy(peakGainPct = 0.0))
                assertReaders(restored, Plan8153.RUNNER_PROMOTED)
                assertTrue(TradeExitContract8077.runnerFromEntry8104(restored))
                assertTrue(RunnerGrab7967.holdingRunner8018(restored))
                val nextLot = restored.copy(position = restored.position.copy(entryTime = entryMs + 1_000L))
                assertReaders(nextLot, Plan8153.SCALP)
            } finally {
                RunnerLive8153.retire8153(ts.mint, ts.position.entryTime)
            }
        }
    }

    @Test fun aPrintWithoutVerifiedPeakCannotPromoteAndBornRunnerLanesKeepTheirThresholds() {
        for (lane in listOf("MANIPULATED", "DIP_HUNTER", "CORE")) {
            val ts = token(lane, "uncorroborated", 0.0).also {
                it.position = it.position.copy(positionId = "LIVE:${it.mint}:8521", costSol = 1.0)
                it.lastPrice = it.position.entryPrice
                it.lastPriceUpdate = System.currentTimeMillis()
            }
            val now = System.currentTimeMillis()
            // V5.0.9465: a raw print without this lot's typed current/peak proof is unavailable units.
            val missing = RunnerLive8153.promotion8153(ts, 150.0, standingDown = false, nowMs = now)
            assertEquals(RunnerPlan8153.Promotion8153.REFUSE_BAD_UNITS, missing)
            assertFalse(RunnerPlan8153.promotes8153(missing))
            assertReaders(ts, Plan8153.SCALP)
            LiveProfitFixture9465(ts).use { f ->
                val at = now - 1_000L
                f.mark(0.0, atMs = at)
                // A later quantity-bound quote arrives before its peak is accepted. Keep the genuine old
                // corroboration control: the current +150% quote alone must not create a verified run.
                val raw = BigDecimal.valueOf(ts.position.qtyToken).movePointRight(6).toBigIntegerExact()
                HeldExitQuote8189.putForTest8189(ts.mint, HeldExitQuote8189.Quote8189(
                    2.5, at + 1L, raw, 2.5 + CostMeter8151.sellLegFixedSol8151(),
                    positionId8521 = ts.position.positionId, lotId9496 = ts.position.positionId,
                    openedAt9496 = ts.position.entryTime, scale9496 = 6))
                val pair = PositionDisplayTruth8078.profitReturn9465(ts, now)!!
                assertEquals(0.0, pair.peakPct, 1e-9)
                assertEquals(150.0, pair.pnlPct, 1e-9)
                val verdict = RunnerLive8153.promotion8153(ts, 150.0, standingDown = false, nowMs = now)
                assertEquals(RunnerPlan8153.Promotion8153.REFUSE_UNCORROBORATED, verdict)
                assertFalse(RunnerPlan8153.promotes8153(verdict))
                assertReaders(ts, Plan8153.SCALP)
                f.mark(50.0, atMs = at + 2L, quotePositionId = "LIVE:other-lot:8521")
                assertNull(PositionDisplayTruth8078.profitReturn9465(ts, now))
                assertEquals(RunnerPlan8153.Promotion8153.REFUSE_BAD_UNITS,
                    RunnerLive8153.promotion8153(ts, 150.0, standingDown = false, nowMs = now))
                assertReaders(ts, Plan8153.SCALP)
                // Matching real accepted marks retain each lane's existing verified-peak promotion threshold.
                val threshold = if (lane == "CORE") 100.0 else 50.0
                // Stay clear of binary subtraction rounding at the exact cutoff. The unchanged
                // born-runner controls below still exercise their original exact historical thresholds.
                // Reach the CORE proof through an ordinary accepted step; retain the real jump guard.
                f.mark(25.0, atMs = at + 3L)
                f.mark(threshold + 0.01, atMs = at + 4L)
                assertTrue(PositionDisplayTruth8078.profitReturn9465(ts, now)!!.peakPct > threshold)
                assertEquals(RunnerPlan8153.Promotion8153.PROMOTE_PROVEN_PEAK,
                    RunnerLive8153.promotion8153(ts, threshold, standingDown = false, nowMs = now))
                assertReaders(ts, Plan8153.RUNNER_PROMOTED)
            }
        }
        for ((lane, threshold) in listOf("MOONSHOT" to 100.0, "SHITCOIN" to 50.0,
            "EXPRESS" to 50.0, "PROJECT_SNIPER" to 50.0)) {
            assertReaders(token(lane, "born_below", threshold - 0.01), Plan8153.SCALP)
            val ts = token(lane, "born_proven", threshold)
            assertReaders(ts, Plan8153.RUNNER_PROMOTED)
            assertTrue(TradeExitContract8077.runnerFromEntry8104(ts))
        }
        for (lane in listOf("BLUECHIP", "CASHGEN", "QUALITY", "CYCLIC", "TREASURY")) {
            assertReaders(token(lane, "not_capable", 200.0), Plan8153.SCALP)
        }
    }
}
