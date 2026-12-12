package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.PeakCaptureAuthority6390 as C
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078 as P
import com.lifecyclebot.engine.truth.WinnerLadderExit6390
import com.lifecyclebot.v3.scoring.AdvancedExitManager as A
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Actual profit coordinators retain their priority, raw safety and gross ladders. Service/Executor bindings are
 * also pinned here; their exact branch bodies have separate before/after host receipts in the 9465 audit evidence. */
class Aate9465ProfitArbitrationTest {
    private fun proof(now: Double = 20.0, peak: Double = 64.0) =
        P.ProfitReturn9465(now, peak, System.currentTimeMillis(), "fixture:${System.nanoTime()}", "NET_SOL_ON_COST")

    private fun inputs() = C.Inputs("9465:${System.nanoTime()}", 64.0, 142.0, 0.0, 0.0,
        3.5, 2.42, emptyList())

    private fun token(paper: Boolean = false): TokenState {
        val mint = "9465-arbitration-${System.nanoTime()}"
        return TokenState(mint, position = Position(qtyToken = 100.0, entryPrice = 1.0, costSol = 1.0,
            highestPrice = 3.5, peakGainPct = 64.0, entryTime = System.currentTimeMillis() - 120000L,
            tradingMode = "MOONSHOT", isPaperPosition = paper, partialSoldPct = 60.0, positionId = "LIVE:$mint"))
    }

    private fun source(name: String): String = sequenceOf(
        File("src/main/kotlin/com/lifecyclebot/$name"), File("lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/$name"))
        .first { it.isFile }.readText()

    @Test fun actualCaptureCorrectsOnlyTheComparableProfitDecision() {
        val raw = inputs()
        assertEquals(C.Verdict.HOLD, C.decide(raw).verdict)
        assertEquals(C.Verdict.FULL_CUT, C.decide(raw.copy(profitReturn9465 = proof(), requireProfitReturn9465 = true)).verdict)
    }

    @Test fun aHealthyComparableRunnerStillHolds() {
        assertEquals(C.Verdict.HOLD,
            C.decide(inputs().copy(profitReturn9465 = proof(60.0), requireProfitReturn9465 = true)).verdict)
    }

    @Test fun missingProfitProofDoesNotInventAProfitExit() {
        assertEquals(C.Verdict.HOLD, C.decide(inputs().copy(requireProfitReturn9465 = true)).verdict)
    }

    @Test fun missingProfitProofDoesNotDisableDistribution() {
        val i = inputs().copy(topHolderNetSellsPctOfBag = listOf(20.0), requireProfitReturn9465 = true)
        assertEquals(C.Verdict.DISTRIBUTION_EXIT, C.decide(i).verdict)
    }

    @Test fun theGrossWinnerLadderRetainsItsOriginalTrigger() {
        val i = inputs().copy(currentGainPct = 200.0, requireProfitReturn9465 = true)
        assertEquals(C.Verdict.LADDER_PARTIAL, C.decide(i).verdict)
        assertEquals(setOf(WinnerLadderExit6390.Rung.RUNG_3X), WinnerLadderExit6390.firedRungs(i.positionId))
        assertEquals(C.Verdict.HOLD, C.decide(i).verdict) // same rung cannot sell again
    }

    @Test fun existingCaptureCausePriorityIsPreserved() {
        val i = inputs().copy(topHolderNetSellsPctOfBag = listOf(20.0),
            profitReturn9465 = proof(), requireProfitReturn9465 = true)
        assertEquals(C.Verdict.FULL_CUT, C.decide(i).verdict)
    }

    private fun aem(high: Double, current: Double = 2.42, liquidity: Double = 1000.0) =
        A.evaluateExit(A.ExitProfile.MOONSHOT, 1.0, current, high, 1, 60, 0.0,
            liquidity, 1000.0, "NORMAL", 20.0, 100)

    @Test fun actualAemRequiresTheRawHighRatherThanASynthesizedEconomicPrice() {
        assertFalse(aem(1.64).shouldExit) // pre-repair caller manufactured this from the economic +64% peak
        assertEquals(A.ExitReason.TRAILING_STOP, aem(3.5).exitReason)
        assertFalse(aem(2.42).shouldExit)
    }

    @Test fun aemRawLossAndLiquiditySafetyRemainAvailable() {
        assertEquals(A.ExitReason.STOP_LOSS, aem(3.5, .5).exitReason)
        assertEquals(A.ExitReason.LIQUIDITY_EXIT, aem(3.5, liquidity = 100.0).exitReason)
    }

    @Test fun aBankLatchCannotImportAnOldDenominatorPeak() {
        val ts = token()
        MoonbagRunner7322.markBanked(ts.position.positionId, 10000.0)
        val p = proof(60.0)
        assertEquals(64.0, MoonbagRunner7322.bankedPeakFor9465(ts, p)!!, 0.0)
        assertEquals(MoonbagRunner7322.Action.HOLD_MOONBAG,
            MoonbagRunner7322.decide("MOONSHOT", "TRAILING_STOP", p.pnlPct, p.peakPct,
                MoonbagRunner7322.bankedPeakFor9465(ts, p)))
        assertEquals(MoonbagRunner7322.Action.PASS,
            MoonbagRunner7322.decide("MOONSHOT", "TRAILING_STOP", 20.0, 64.0,
                MoonbagRunner7322.bankedPeakFor9465(ts, p)))
        assertNull(MoonbagRunner7322.bankedPeakFor9465(ts, null))
        ts.position = ts.position.copy(isPaperPosition = true)
        assertEquals(10000.0, MoonbagRunner7322.bankedPeakFor9465(ts, null)!!, 0.0)
    }

    @Test fun netFundingDoesNotDeductTheSameExitCostTwice() {
        val bank = MoonbagRunner7322.Action.BANK_PARTIAL
        val keep = 1.0 - MoonbagRunner7322.bankFractionFor7791("MOONSHOT")
        assertEquals(MoonbagRunner7322.Action.PASS, MoonbagRunner7322.fundedAction8144(bank, 190.0, false, 4.0, keep))
        assertEquals(bank, MoonbagRunner7322.fundedAction8144(bank, 190.0, false, 0.0, keep))
        assertEquals(MoonbagRunner7322.Action.PASS, MoonbagRunner7322.fundedAction8144(bank, 100.0, false, 0.0, keep))
        assertEquals(MoonbagRunner7322.Action.PASS,
            MoonbagRunner7322.fundedAction8144(MoonbagRunner7322.Action.HOLD_MOONBAG, 190.0, false, 0.0, keep))
    }

    @Test fun moonbagSafetyAndGrossCaptureThresholdsAreUnchanged() {
        for (reason in listOf("RUG", "HARD_FLOOR", "MANUAL", "STOP_LOSS"))
            assertEquals(MoonbagRunner7322.Action.PASS,
                MoonbagRunner7322.decide("MOONSHOT", reason, 200.0, 220.0, 200.0))
        val tiers = MoonbagRunner7322.captureTiers("MOONSHOT", 25.0)
        assertEquals(listOf(100.0, 300.0, 1000.0), tiers)
        assertEquals(-1, MoonbagRunner7322.tierIndex(tiers, 99.9))
        assertEquals(0, MoonbagRunner7322.tierIndex(tiers, 100.0))
    }

    @Test fun serviceProfitBindingsKeepTheirRawSafetyBranchAndTypedFloorScope() {
        val bot = source("engine/BotService.kt")
        assertTrue(bot.contains("ExitRead9398.lockProfit9465(ts, pnlPctNow)"))
        assertTrue(bot.contains("val floorKey7392 = profit9465?.comparisonKey"))
        assertTrue(bot.contains("profitReturn9465 = profit9465"))
        assertTrue(bot.contains("requireProfitReturn9465 = !ts.position.isPaperPosition"))
        assertTrue(bot.contains("val profitDue9465 = !rawLossDue9465"))
        assertTrue(bot.contains("if (rawLossDue9465 || profitDue9465)"))
        assertTrue(bot.contains("val sweepNow9465 = if (ts.position.isPaperPosition) pnlPct else sweepProfit9465?.pnlPct ?: Double.NaN"))
        assertTrue(bot.contains("PositionPersistence.nativePeak9465(requireNotNull(entry9320.entryPriceUsd), recoveredHW)"))
    }

    @Test fun executorSafetyRunsBeforeTypedProfitAndUnknownCannotDeferItsTimeout() {
        val ex = source("engine/Executor.kt")
        val risk = ex.substring(ex.indexOf("    fun riskCheck("))
        assertTrue(risk.indexOf("if (gainPct <= -effectiveHardFloorPct)") < risk.indexOf("val riskProfit9465"))
        assertTrue(ex.contains("if (loss.isFinite() && gainPct <= loss && heldSecs >= 40.0) loss"))
        assertTrue(ex.contains("breakevenBreached9465(ts, price, feePct6952, riskProfit9465)"))
        assertTrue(ex.contains("else timeoutProfit9465?.peakPct ?: Double.NaN"))
        assertTrue(ex.contains("else timeoutProfit94652?.peakPct ?: Double.NaN"))
        assertTrue(ex.contains("MoonbagRunner7322.bankedPeakFor9465(ts, mbProfit9465)"))
    }

    @Test fun directGivebackDoesNotSilentlyChangeTheHistoricalLearnedVector() {
        val ex = source("engine/Executor.kt")
        val classify = ex.substring(ex.indexOf("    private fun classifyLiveExitIntent("))
        assertTrue(classify.contains("else classifyProfit9465?.pnlPct ?: Double.NaN"))
        assertTrue(classify.contains("unifiedExitSignalsFor(ts, rawPnlPct, maxOf(pos.peakGainPct, rawPnlPct))"))
        // 9465 deliberately leaves the learned recipe/coefficients unchanged; its versioned migration remains OPEN.
    }

    @Test fun pivotGeometryAndCommitUseTheProjectionWithoutChangingItsForecastKey() {
        val pivot = source("engine/HeldPositionPivotArbiter.kt")
        assertTrue(pivot.contains("switchAllowed8384(owner, from, target, current9465, peak9465"))
        assertTrue(pivot.contains("if (ts.position !== pos || !pos.isOpen"))
        assertTrue(pivot.contains("val drawFromPeak = if (peak9465 > 0.0) (peak9465 - current9465)"))
        assertTrue(pivot.contains("ForwardOutcomeModel.forecast(evidenceLane, score, quality, regime, edgePhase)"))
    }

    @Test fun rawNativeAemReceivesTheActualHistoricalPrice() {
        val h = source("engine/HoldingLogicLayer.kt")
        assertTrue(h.contains("position.highestPrice"))
        assertFalse(h.contains("position.entryPrice * (1.0 + position.peakGainPct / 100.0)"))
        val p = source("engine/truth/PositionDisplayTruth8078.kt")
        val window = p.substring(p.indexOf("internal data class ProfitScope9465"), p.indexOf("internal fun resetProfitWitnessForTest9465"))
        assertFalse(window.contains("LearningPersistence"))
        assertFalse(window.contains("PositionPersistence.save"))
        assertTrue(window.contains("MAX_PROFIT_WITNESSES_9465 = 2_000"))
    }

    @Test fun remainingOrdinaryProfitOwnersReadTheComparableWindow() {
        val profitability = source("engine/ProfitabilityLayer.kt")
        val life = source("engine/LifecycleStrategy.kt")
        val support = source("engine/truth/HoldSupport8964.kt")
        assertTrue(profitability.contains("PositionDisplayTruth8078.profitReturn9465(ts)"))
        assertTrue(life.contains("liveMilestoneExit9465(ts, pct(pos.entryPrice, ts.ref))"))
        assertTrue(life.contains("PositionDisplayTruth8078.profitReturn9465(ts)"))
        assertTrue(support.contains("profitReturn9465(ts, nowMs)"))
        assertTrue(support.contains("else profit9465!!.peakPct"))
        // The actual functions have before/after numeric controls; these bind those owners to their live callers.
    }

    @Test fun newPromotionAndCachedContinuationCannotImportAnotherReturnWindow() {
        val runner = source("engine/RunnerLive8153.kt")
        assertTrue(runner.contains("plan == RunnerPlan8153.Plan8153.SCALP && !e.promotedLatched"))
        assertTrue(runner.contains("grossPct = if (compare9465) profit9465?.pnlPct ?: Double.NaN else gross"))
        assertTrue(runner.contains("if (saved.comparisonKey != profit.comparisonKey) return false"))
        assertTrue(runner.contains("if (r60?.brokeStructure == true) RunnerPlan8153.Continuation8153.BROKEN"))
    }

    @Test fun nativeRawHistoryRequiresAnActualPriceWitnessAndMatchingEntry() {
        val raw = source("engine/ProfitExitTruth8163.kt")
        assertTrue(raw.contains("PositionDisplayTruth8078.verifiedRawHigh9465(ts, canonical.entryPriceUsd, nowMs)"))
        assertTrue(raw.contains("ExitReturnBasis9465.PRICE_RETURN"))
        val p = source("engine/truth/PositionDisplayTruth8078.kt")
        assertTrue(p.contains("val rawMark = v.markUsd.takeIf"))
        assertTrue(p.contains("sameDenominator(w.rawEntryUsd, canonicalEntryUsd)"))
        assertTrue(p.contains("if (cached != null && at < cached.observedAtMs) return"))
        assertFalse(p.contains("rawHighUsd = v.entryUsd * (1.0 + v.pnlPct"))
    }
}
