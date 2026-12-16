package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.MarkAuthorityInvalidLatch6499
import com.lifecyclebot.engine.truth.MarkIdentityExecutionGate7230
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 5.0.9538 regressions reproduced from the accepted 5.0.9537 runtime capture. */
class Aate9538CombinedExitRepairTest {

    @Test
    fun `DNA lane escape uses automatic clean live terminal evidence only`() {
        val auto = com.lifecyclebot.data.Trade(
            side = "SELL", mode = "live", sol = 0.05, price = 1.0, ts = 1L,
            reason = "RAPID_TRAILING_STOP", originalExitReason = "RAPID_TRAILING_STOP",
        )
        val manual = auto.copy(reason = "MANUAL", originalExitReason = "MANUAL")
        val normalizedManual = auto.copy(reason = "WIN", originalExitReason = "USER_SELL")
        val paper = auto.copy(mode = "paper")
        val partial = auto.copy(side = "PARTIAL_SELL")

        assertTrue(StrategyTelemetry.automaticCleanLiveTerminalRow9538(auto))
        assertFalse(StrategyTelemetry.automaticCleanLiveTerminalRow9538(manual))
        assertFalse(StrategyTelemetry.automaticCleanLiveTerminalRow9538(normalizedManual))
        assertFalse(StrategyTelemetry.automaticCleanLiveTerminalRow9538(paper))
        assertFalse(StrategyTelemetry.automaticCleanLiveTerminalRow9538(partial))

        val executor = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertEquals(2, "computeAutomaticCleanLiveTerminalLeaderboard".toRegex().findAll(executor).count())
        assertFalse(executor.contains("computeLeaderboard(environment = null, includePartials = false, limit = 2_500)"))

        val telemetry = File("src/main/kotlin/com/lifecyclebot/engine/StrategyTelemetry.kt").readText()
        assertTrue(telemetry.contains("mixed-mode operator/accounting view"))
        assertFalse(telemetry.contains("sorted by mean PnL% — matches the decision path"))
    }

    @Test fun partialRefusalReceiptsStayOutsideThePinnedArtBudget() {
        val executor = executorSource()
        val body = executor.substringAfter("private fun requestPartialSellWithDelivery8527(")
            .substringBefore("private fun rehydratePositionFromSubTraders(")
        assertTrue(executor.contains("private fun rejectPartial9539("))
        assertTrue(executor.contains("): Unit {\n        receipt6566?.invoke(PartialSellReceipt6566("))
        assertFalse(executor.contains(") = receipt6566?.invoke(PartialSellReceipt6566("))
        assertTrue(body.contains("return rejectPartial9539(receipt6566, \"SHARE_BUDGET_OR_TICKET_8502\")"))
        assertTrue(body.contains("return rejectPartial9539(receipt6566, \"RUNNER_BANK_FRACTION_MISMATCH_9499\")"))
    }
    private fun executorSource() = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()

    @Test fun dualConfirmedSixXBankIsAnExact95PercentSliceWithFivePercentTail() {
        val reason = RunnerExitContract8136.QUICK_RUNNER_6X_BANK_REASON_9538
        assertTrue(RunnerDoctrine8584.ownExit8630(reason))
        assertEquals(0.95, RunnerExitContract8136.budgetedFraction8136(
            0.95, 1.0, RunnerExitContract8136.RUNNER_RESIDUAL_SHARE_8136, reason), 0.0)
        assertEquals(0.05, 1.0 - RunnerExitContract8136.QUICK_RUNNER_6X_BANK_FRACTION_9538, 1e-12)

        // The exemption is exact. A generic discretionary 95% request still
        // leaves the established 20% original runner reserve.
        assertEquals(0.80, RunnerExitContract8136.budgetedFraction8136(
            0.95, 1.0, RunnerExitContract8136.RUNNER_RESIDUAL_SHARE_8136, "TAKE_PROFIT_95PCT"), 1e-12)

        val quick = executorSource().substringAfter("} else if (bothConfirm6x) {")
            .substringBefore("// V5.0.4585")
        assertTrue(quick.contains("requestPartialSell("))
        assertTrue(quick.contains("QUICK_RUNNER_6X_BANK_FRACTION_9538"))
        assertTrue(quick.contains("reportSixXBankReceipt9539(ts, it)"))
        assertFalse(quick.contains("doSell(ts, \"QUICK_RUNNER_6X_BANK_95PCT\""))

        // 5.0.9539 moved the receipt formatting out of runManageOnly to stay
        // inside the pinned ART verifier budget. Pin both halves of the
        // contract: the exact slice callback above and the confirmed-finality
        // condition here. A request is never reported as banked before its
        // applied, non-terminal partial receipt exists.
        val receipt = executorSource().substringAfter("private fun reportSixXBankReceipt9539(")
            .substringBefore("fun runManageOnly(")
        assertTrue(receipt.contains("receipt.applied && !receipt.terminal"))
        assertTrue(receipt.contains("QUICK_RUNNER_6X_BANK_CONFIRMED_9538"))
        assertTrue(receipt.contains("QUICK_RUNNER_6X_BANK_REFUSED_9538"))
    }

    @Test fun rejectedPaperIdentityCannotRatchetPeakOrExcursionAuthority() {
        MarkIdentityExecutionGate7230.clearForTest()
        val mint = "PaperPeak9538${System.nanoTime()}"
        val ts = TokenState(mint = mint, symbol = "CARDS", position = Position(
            qtyToken = 1_000.0,
            entryPrice = 0.001,
            entryTime = 1L,
            costSol = 0.05,
            peakGainPct = 10.0,
            isPaperPosition = true,
            positionId = "PAPER:$mint:9538",
        ))
        MarkIdentityExecutionGate7230.suppressMint7243(mint, "IDENTITY_BROKEN_9538_TEST")
        assertNull(PositionDisplayTruth8078.ratchetPeak8080(ts, 802.4, "TEST_9538"))
        assertEquals(10.0, ts.position.peakGainPct, 0.0)

        assertTrue(MarkIdentityExecutionGate7230.markRepairedUsable7243(mint))
        assertEquals(25.0, PositionDisplayTruth8078.ratchetPeak8080(ts, 25.0, "TEST_9538")!!, 0.0)
        assertEquals(25.0, ts.position.peakGainPct, 0.0)

        MarkAuthorityInvalidLatch6499.mark(mint, "MARK_INVALID_9538_TEST")
        assertNull(PositionDisplayTruth8078.ratchetPeak8080(ts, 40.0, "TEST_9538"))
        assertEquals(25.0, ts.position.peakGainPct, 0.0)
        MarkAuthorityInvalidLatch6499.clear(mint)
    }

    @Test fun paperCloseStateBeginsOnlyAtThePaperSellBoundary() {
        val body = executorSource().substringAfter("internal fun doSell(")
            .substringBefore("private fun moonbagWouldAct7349(")
        val guard = body.indexOf("PaperPositionCloseAuthority.preSellGuard")
        val settleHold = body.indexOf("shouldDelayPaperSoftLossExit")
        val moonbag = body.indexOf("moonbagGate7322(ts, reason, wallet, walletSol)")
        val stamp = body.indexOf("PaperPositionCloseAuthority.markCloseRequested")
        val settle = body.indexOf("return paperSell(ts, reason, tradeId")
        assertTrue(guard >= 0 && settleHold > guard)
        assertTrue(moonbag > settleHold && stamp > moonbag && settle > stamp)
        assertEquals("only the actual paper-settlement boundary may stamp CLOSE_REQUESTED", 1,
            Regex("PaperPositionCloseAuthority\\.markCloseRequested").findAll(body).count())
        assertFalse(body.substring(0, stamp).contains("releaseDeferredRequest7330"))
    }

    @Test fun onePositionCensusAnswersExactMintAndFamilyWithoutChangingSemantics() {
        val census = listOf(
            UnifiedPositionRegistry.OpenSnapshot("mint-a", "Luisa", "TREASURY"),
            UnifiedPositionRegistry.OpenSnapshot("mint-b", "OTHER", "MOONSHOT"),
        )
        val both = UnifiedPositionRegistry.conflictInCensus9538(census, "mint-b", "LUISA-2")
        assertTrue(both.exactMint)
        assertTrue(both.family)
        assertEquals("LUIS", both.familyRoot)
        assertEquals(2, both.censusSize)

        val excluded = UnifiedPositionRegistry.conflictInCensus9538(census, "mint-b", "LUISA-2", excludeLane = "TREASURY")
        assertTrue(excluded.exactMint)
        assertFalse(excluded.family)

        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
            .substringAfter("// V5.0.9538 — one union census")
            .substringBefore("// FATAL SUPPRESSION")
        assertEquals(1, Regex("entryConflict9538\\(").findAll(bot).count())
        assertFalse(bot.contains("isMintHeldAnywhere("))
        assertFalse(bot.contains("isFamilyHeldAnywhere("))
    }
}
