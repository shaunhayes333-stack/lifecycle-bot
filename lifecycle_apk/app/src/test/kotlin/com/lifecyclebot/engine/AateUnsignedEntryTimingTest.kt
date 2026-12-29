package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.TokenFacts
import com.lifecyclebot.engine.truth.TradePlan7739
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AateUnsignedEntryTimingTest {
    private val seal = 1_800_000_000_000L
    private val approved = ExecutableOpenGate.ExecutionIntent(
        "attempt", "candidate", 7L, "asset", "LIVE", "MOONSHOT", "BUY", true, 1L, 0.025, seal, "TEST",
        finalDecision6613 = ExecutableOpenGate.CanonicalFinalDecision6613.BUY, fdgDecisionId6613 = "decision",
        expiresAtMs6613 = seal + 45_000L, executableMarkTimestampMs6613 = seal - 500L,
    )

    private fun finalRead(elapsedMs: Long, current: ExecutableOpenGate.ExecutionIntent? = approved, quote: Long? = null) =
        EntryContinuity8418.afterStageRefusal("asset", approved, current, quote, seal + elapsedMs)

    @Test fun orderInsideBothWindowsStillSignsEvenIfTheFirstLaneReadWasEarlier() {
        // The clock starts with approval even if the first lane read was over 30 seconds earlier.
        assertNull(finalRead(3_100L))
        assertNull(finalRead(3_100L, approved.copy(approvalClass7525 = "LIVE"), seal + 300L))
        assertNull(finalRead(30_000L, quote = seal + 10_000L))
    }

    @Test fun waitingForPrintsCannotRenewTheTicketOrOutliveItsQuote() {
        assertNull(finalRead(29_999L, quote = seal + 10_000L))
        assertEquals(EntryContinuity8418.PREFIX + DecisionWindow9145.LATE_9145, finalRead(30_001L))
        assertEquals("ENTRY_EXECUTABLE_QUOTE_STALE_8521", finalRead(29_999L, quote = seal + 9_998L))
        assertEquals("ENTRY_EXECUTABLE_QUOTE_STALE_8521", finalRead(1L, quote = 0L))
    }

    @Test fun previousLegApprovalIsInsufficientIfTheCurrentTicketChanged() {
        assertNull(finalRead(200L))
        assertEquals(EntryContinuity8418.PREFIX + "APPROVAL_GONE", finalRead(201L, null))
        for (other in listOf(approved.copy(candidateVersion = 8L), approved.copy(createdAt = seal + 1L),
                approved.copy(mode = "PAPER"), approved.copy(fdgAllowed = false), approved.copy(resolvedSize = 0.02))) {
            assertEquals(EntryContinuity8418.PREFIX + "STRATEGY", finalRead(201L, other))
        }
    }

    @Test fun onlyAnObservedChangeOnTheSealedMintCanInvalidateItsLaneZone() {
        val coin = TokenState(mint = "TimingFixturepump", symbol = "T", lastMcap = 3_990.0)
        val ticket = approved.copy(mint = coin.mint)
        fun review() = EntryContinuity8418.updatedLaneRefusal(coin, ticket, seal + 3_100L)
        fun observed(cap: Double, at: Long = seal + 1L, rank: Int = TokenFacts.Rank.CHAIN) {
            coin.facts8551[TokenFacts.Field.MCAP_USD] = TokenFacts.Fact(cap, "CURVE_RESERVES_7951", rank, at)
        }
        assertNull(review())
        observed(3_990.0)
        assertNull(review())
        observed(501_000.0)
        assertEquals("ENTRY_ZONE_ABOVE_LANE_MAX_9627:MOONSHOT", review())
        observed(1_999.0)
        assertEquals("ENTRY_ZONE_PUMP_LAUNCH_BELOW_FLOOR_9673", review())
        observed(501_000.0, seal - 1L)
        assertNull(review())
        observed(501_000.0, seal + 3_101L)
        assertNull(review())
        observed(501_000.0, rank = TokenFacts.Rank.RESTORE)
        assertNull(review())
        observed(Double.NaN)
        assertNull(review())
        assertEquals(EntryContinuity8418.PREFIX + "MINT", EntryContinuity8418.updatedLaneRefusal(coin, approved, seal + 3_100L))
    }

    @Test fun aBaseUsesItsOwnAcceptanceAndExtensionWithoutAnotherCoinsLosses() {
        val bars = List(4) { TradePlan7739.Bar(1L + it, 95.0, 100.0, 90.0, 99.0) } +
            listOf(TradePlan7739.Bar(5L, 103.0, 105.0, 103.0, 104.0),
                TradePlan7739.Bar(6L, 104.0, 106.0, 103.0, 105.0))
        val tier = TradePlan7739.tierFor(3_990.0)
        assertEquals("NO_RETEST_IN_CHOP", TradePlan7739.baseBreakout(bars, tier, true).why)
        assertEquals(TradePlan7739.Setup.BASE_BREAKOUT, TradePlan7739.baseBreakout(bars, tier, false).setup)
        fun last(close: Double) = bars.dropLast(1) + bars.last().copy(close = close, high = maxOf(106.0, close), low = minOf(103.0, close))
        assertEquals("NO_ACCEPTANCE", TradePlan7739.baseBreakout(last(99.0), tier, false).why)
        assertEquals("EXTENDED_PAST_BASE", TradePlan7739.baseBreakout(last(120.0), tier, false).why)
        val read = File("src/main/kotlin/com/lifecyclebot/engine/truth/TradePlan7739.kt").readText()
            .substringAfter("fun readForEntry7837(").substringBefore("\n    }")
        assertFalse(read.contains("RegimeDetector"))
        assertTrue(read.contains("chop = false"))
    }

    @Test fun aFailedBaseCannotHideAnUnretracedImpulseOnAYoungCoin() {
        val plan = TradePlan7739
        val bars = List(4) { TradePlan7739.Bar(1L + it, 95.0, 100.0, 90.0, 99.0) } +
            listOf(TradePlan7739.Bar(5L, 112.0, 116.0, 111.0, 114.0),
                TradePlan7739.Bar(6L, 114.0, 120.0, 113.0, 115.0))
        val tier = plan.tierFor(5_000.0)
        for (oldChop in listOf(true, false)) {
            val read = plan.analyze(bars, tier, oldChop, 4, 1, 3)
            assertNull(read.setup)
            assertEquals(if (oldChop) "NO_PULLBACK_YET" else "BASE_BREAKOUT_REWARD_UNDER_2R", read.why)
            assertEquals("UNRETRACED_IMPULSE", plan.currentStageWait8849(read, bars, tier, 3, 7L))
            assertNull(plan.currentStageWait8849(read, bars, tier, 3, 120_007L))
        }
        val mild = bars.dropLast(1) + bars.last().copy(high = 116.0)
        val read = plan.analyze(mild, tier, false, 4, 1, 3)
        assertEquals("BASE_BREAKOUT_REWARD_UNDER_2R", read.why)
        assertNull(plan.currentStageWait8849(read, mild, tier, 3, 7L))
    }

    @Test fun walletStillGuardsDuplicatesAfterPreparationWithoutAnotherBlockingLookup() {
        val code = File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText()
        val prepare = code.substringAfter("fun prepareUnsignedBuy(").substringBefore("\n    }")
        assertTrue(prepare.indexOf("ensureLedgerDurable8085()") in 0 until prepare.indexOf("guardDuplicate8085(intent)"))
        assertTrue(prepare.indexOf("guardDuplicate8085(intent)") in 0 until prepare.indexOf("intent.buyLookupDone = true"))
        val guard = code.substringAfter("private fun guardDuplicate8085(").substringBefore("\n    }")
        assertTrue(guard.indexOf("unresolvedFor(intent.mint, intent.side)") in 0 until guard.indexOf("!intent.buyLookupDone"))
        assertTrue(guard.contains("if (intent.side != \"BUY\" || !intent.buyLookupDone || tx9852.isEmpty())"))
        assertTrue(guard.indexOf("scheduleResolve8085(prev.signature)") in 0 until guard.indexOf("throw DuplicateOrderPrevented8085("))
        val sign = code.substringAfter("private fun signTracked8085(").substringBefore("\n    }")
        assertTrue(sign.indexOf("guardDuplicate8085(intent, tx9852)") in 0 until sign.indexOf("signSerializedTransaction6649("))
    }

    @Test fun lastChecksFollowRouteAndStageWorkOnAllUnsignedEntryPaths() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        fun ordered(vararg tokens: String) {
            var at = -1
            for (token in tokens) {
                at = source.indexOf(token, at + 1)
                assertTrue(token, at >= 0)
            }
        }
        ordered("private fun buySend8085(", "wallet.prepareUnsignedBuy(buyIntent)", "recheck()?.let", "fresh8521(tx.executionQuote8521", "SignedTxLedger8085.intend(")
        ordered("private fun tryMeteoraDbcBuy9119(", "requireSellable8736(", "wallet.prepareUnsignedBuy(buyIntent)", "afterSellProofRefusal(ts, intent8198, quoteStarted)",
            "DispatchRefused9043(it)", "SignedTxLedger8085.intend(")
        ordered("private fun tryRaydiumBuy7325(", "sendObserver8397 = { send ->", "wallet.prepareUnsignedBuy(buyIntent)", "RAYDIUM_FINAL_SIGN", "preBroadcastStageRefusal8850(",
            "afterStageRefusal(ts, intent8198, quoteStarted8521)", "DispatchRefused9043(it)", "observe8397(submission8397, send)")
        ordered("private fun tryPumpPortalBuy(", "wallet.prepareUnsignedBuy(buyIntent)", "preBroadcastStageRefusal8850(", "PUMP_CURVE_FINAL_SIGN", "if (submission8397 != null)",
            "afterStageRefusal(ts, approved)", "DispatchRefused9043(it)", "SignedTxLedger8085.intend(")
    }
}
