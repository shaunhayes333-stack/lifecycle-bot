package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Positions
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger

class Aate9864PaperRunnerBankAndIntentTest {
    @Test fun oneUntouchedPaperQuarterOnlyAndAfterCostQuoteMustMeetArm() {
        val now = System.currentTimeMillis()
        val mint = "Bank9864" + System.nanoTime() + "pump"
        val id = "PAPER:$mint:9864"
        val raw = BigInteger.valueOf(100_000_000L)
        assertEquals(Positions.MutateResult.APPLIED, Positions.openPosition(
            idempotencyKey = "BUY:$id", positionId = id, mint = mint, symbol = "BANK",
            lane = "SHITCOIN", runId = "test", entryCostSol = 1.0, openedQtyRaw = raw, tokenDecimals = 6,
            feesSol = 0.02, paperMode = false, modeOverride = "paper", entryPriceUsd = 1.0,
            entryPriceSource = "TEST"))
        val ts = TokenState(mint, lastPrice = 2.0, lastPriceUpdate = now, lastPriceSource = "PUMP_PORTAL_TRADE_WS_7278",
            position = Position(qtyToken = 100.0, entryTime = now - 1000L, entryPrice = 1.0, costSol = 1.0,
                isPaperPosition = true, tradingMode = "SHITCOIN", positionId = id))
        val offers = mutableListOf<Pair<Double, String>>()
        PaperRunnerBank9864.offer(ts, ts.lastPrice, now) { _, f, why -> offers += f to why }
        PaperRunnerBank9864.offer(ts, ts.lastPrice, now + 1L) { _, f, why -> offers += f to why }
        assertEquals(1, offers.size)
        val (f, why) = offers.single()
        assertEquals(0.25, f, 0.0)
        assertTrue(PaperRunnerBank9864.valid(ts, why, f, now))
        assertFalse(PaperRunnerBank9864.valid(ts, why, 1.0, now))
        assertFalse(PaperRunnerBank9864.valid(ts, why + "fake", f, now))
        val quarter = raw.shiftRight(2)
        assertFalse(PaperRunnerBank9864.validateQuote(ts, why, f, raw, quarter, 0.25, 0.4, 0.01, 0L, now))
        assertFalse(PaperRunnerBank9864.validateQuote(ts, why, f, raw, quarter, 0.25, 0.4, 0.01, now - 5001L, now))
        // +28% gross but <25% net after entry and exit fees.
        assertFalse(PaperRunnerBank9864.validateQuote(ts, why, f, raw, quarter, 0.25, 0.32, 0.01, now, now))
        assertTrue(PaperRunnerBank9864.validateQuote(ts, why, f, raw, quarter, 0.25, 0.4, 0.01, now, now))
        assertFalse(PaperRunnerBank9864.validateQuote(ts, why, f, raw, raw, 1.0, 2.0, 0.02, now, now))
        assertTrue(CoinExit9452.ownReason9452(why))
        assertFalse(RunnerPlan8153.scalpPartialHeld8153(RunnerPlan8153.Plan8153.RUNNER_PROMOTED, true, why, 30.0))
        assertEquals(Positions.MutateResult.APPLIED, Positions.partialSell("BANK:$id", id, quarter, 0.4, 0.25, 0.01, false))
        assertFalse(PaperRunnerBank9864.valid(ts, why, f, now + 1L))
        ts.lastPriceUpdate = now + 6000L
        PaperRunnerBank9864.offer(ts, 2.0, now + 6000L) { _, n, w -> offers += n to w }
        assertEquals("canonical sold quantity prevents another bank even before facade updates", 1, offers.size)
    }

    @Test fun bankEconomicsDoNotInventWinner() {
        assertFalse(PaperRunnerBank9864.netMeetsArm9864(0.30, 0.25, 0.0, 0.0))
        assertTrue(PaperRunnerBank9864.netMeetsArm9864(0.3125, 0.25, 0.0, 0.0))
        assertFalse(PaperRunnerBank9864.netMeetsArm9864(0.3125, 0.25, 0.005, 0.0))
        assertFalse(PaperRunnerBank9864.netMeetsArm9864(0.40, 0.25, 0.005, 0.10))
        assertTrue(PaperRunnerBank9864.netMeetsArm9864(0.40, 0.25, 0.005, 0.01))
        assertFalse(PaperRunnerBank9864.netMeetsArm9864(Double.NaN, 0.25, 0.005, 0.0))
    }

    @Test fun bankDoesNotTakePriorityOverActualHardRiskOrConsumeRunnerTail() {
        val bank = PaperRunnerBank9864.PREFIX + "1_1"
        val base = ExitTruthArbiter8144.Inputs8144("", "DIAMOND_HANDS_RUNNER", true, 350.0, false,
            300.0, 3.0, 1.0, continuationConfirmed = true)
        val intents = listOf(ExitTruthArbiter8144.Intent8144(bank, 0.25))
        assertEquals(0.25, ExitTruthArbiter8144.decide8144(intents, base).act!!.fraction, 0.0)
        val stop = ExitTruthArbiter8144.Intent8144("RUNNER_HARD_STOP_7967_-81PCT", 1.0)
        assertEquals(stop, ExitTruthArbiter8144.decide8144(intents + stop, base).act)
        assertEquals(bank, ExitTruthArbiter8144.decide8144(intents, base).act!!.reason)
    }

    @Test fun repeatedIntentWaitsStrongerRiskWinsAndUnsignedRefusalRetries() {
        var inFlight = true
        val book = ExitTruthArbiter8144.TicketBook8144(inFlight = { inFlight })
        val m = "bankRisk9864"
        val peak = "RUNNER_PEAK_CAPTURE_7980_350PK_130PCT"
        val stop = "RUNNER_HARD_STOP_7967_-81PCT"
        val rug = "LIQUIDITY_PULLED"
        assertTrue(book.claimProtectiveIntent9864(m, 1L, peak, 0.0, 1000L))
        assertFalse(book.claimProtectiveIntent9864(m, 1L, peak, 0.0, 1001L))
        assertTrue(book.claimProtectiveIntent9864(m, 1L, stop, 0.0, 1002L))
        assertFalse(book.claimProtectiveIntent9864(m, 1L, peak, 0.0, 1003L))
        assertTrue(book.admit8144(m, 1L, stop, 0.0, 1004L)) // same execution reentry
        assertTrue(book.consumeTick8144(m, 1L, 1L, stop, 0.0, 1005L))
        assertFalse(book.consumeTick8144(m, 1L, 2L, stop, 0.0, 1006L))
        assertTrue(book.consumeTick8144(m, 1L, 3L, rug, 0.0, 1007L))
        assertFalse(book.consumeTick8144(m, 1L, 4L, stop, 0.0, 1008L))
        inFlight = false
        assertTrue(book.claimProtectiveIntent9864(m, 1L, rug, 0.0,
            1007L + ExitTruthArbiter8144.CLAIM_GRACE_MS_8144 + 1L))
    }

    @Test fun exactQuoteAndAfterCostChecksPrecedePartialCommitAndNoFullEscalation() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val partial = ex.substringAfter("private fun requestPartialSellWithDelivery8527(")
        assertTrue(partial.indexOf("PaperRunnerBank9864.valid(ts, reason, sellPercentage)") in 1 until partial.indexOf("fullExitFromPartialDoor8769"))
        assertTrue(partial.contains("if (!bank9499 && !paperBank9864) profitEscalated8189"))
        assertTrue(partial.indexOf("PaperRunnerBank9864.validateQuote(") in 1 until partial.indexOf("CanonicalPaperPartialOperation6510.commit("))
        assertTrue(partial.contains("else if (paperBank9864) reason"))
        val spike = File("src/main/kotlin/com/lifecyclebot/engine/SpikeCapture7943.kt").readText()
        assertTrue(spike.contains("PaperRunnerBank9864.offer(ts, px, nowMs, sell)"))
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("!executor.rapidProfitHeld9864(ts)"))
        assertTrue(ex.contains("runnerDoctrineHolds8584(ts, \"RAPID_INSTANT_PROFIT_CAPTURE_4301\", null)"))
    }
}
