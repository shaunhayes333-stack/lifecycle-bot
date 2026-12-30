package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.truth.CandleCoverage8284
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450 as Snapshots
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import com.lifecyclebot.engine.truth.HeldExitQuote8189
import com.lifecyclebot.engine.truth.ProtectiveExitScheduler6450 as Scheduler
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class AateLotExitAuthorityTest {
    private val exit = CoinExit9452
    private val locks = RebuyLockout8019
    private val plays = RunnerPlay8018

    @Test fun aOneWayDriftDoesNotCreateAnInstantMicroStop() {
        val seed = exit.seed9832(listOf(1.0, 1.000001, 1.000002), 1.0)
        assertTrue(seed.isNaN())
        val initial = exit.risk9832(emptyList(), seed)
        assertNull(exit.decideLoss9456(-1.0, initial))
        assertEquals(1.0, exit.decideLoss9456(-24.0, initial)!!.second, 0.0)
        assertEquals(initial, exit.pricedRisk(0.001, 1.3, 0), 0.0)
        assertEquals(1.3, exit.pricedRisk(0.001, 1.3, 3), 0.0)
        val own = exit.risk9832(listOf(-0.1, -2.0, -1.0), seed)
        assertEquals(4.35, exit.keepStop9727(initial, own, -1.0, false), 1e-9)
        assertEquals(4.35, exit.keepStop9727(own, 19.0, -1.0, false), 1e-9)
        assertNull(exit.decideLoss9456(64.6, own))
        assertTrue(RunnerBank9499.quarter(BigInteger.valueOf(400), 100))
        assertFalse(RunnerBank9499.quarter(BigInteger.valueOf(400), 101))
    }

    @Test fun onlyClosedContiguousMatchingBarsCanSeedTheFrozenLiveLot() {
        val ts = TokenState("verified-lot")
        val window = CoinExit9452.EntryWindow(ts.mint, 270_000L, 1.0, "venue")
        fun bar(n: Int, px: Double, pool: String = "venue") = CandleCoverage8284.tag8284(
            Candle(n * 60_000L, px, 0.0, 0.0, 0.0, highUsd = px, lowUsd = px, openUsd = px, intervalMs8521 = 60_000L),
            CandleCoverage8284.Quality8284.TRADE_OHLCV, "trades", pool)
        val bars = listOf(bar(1, 1.0), bar(2, 0.9), bar(3, 1.1), bar(4, 99.0))
        ts.history.addAll(bars)
        val seed = exit.entrySeed(ts, window)!!
        assertEquals(25.0, seed, 1e-9)
        assertNull(exit.entrySeed(ts, window.copy(mint = "other")))
        assertNull(exit.entrySeed(ts, window.copy(pool = "other")))
        assertNull(exit.entrySeed(ts, window.copy(entryTime = 420_000L)))
        ts.history[1] = bars[1].copy(synthetic = true)
        assertNull(exit.entrySeed(ts, window))
        ts.history[1] = bar(2, 0.9, "other")
        assertNull(exit.entrySeed(ts, window))
        ts.history.clear()
        val prior = Snapshots.decodeSnapshot("{}", "id")
        assertNull(prior.entryStopSeedPct)
        val snap = prior.copy(mint = window.mint, mode8090 = "LIVE", entryStopSeedPct = seed)
        val restored = Snapshots.decodeSnapshot(Snapshots.encodeSnapshot(snap).toString(), "id")
        assertEquals(seed, exit.frozenSeed(restored, window.mint, "id", paper = false)!!, 0.0)
        assertNull(exit.frozenSeed(restored, window.mint, "replacement", paper = false))
        // V5.0.9892 (R922): a paper lot reads its own PAPER seal; neither mode reads the other's
        assertNull(exit.frozenSeed(restored.copy(mode8090 = "PAPER"), window.mint, "id", paper = false))
        assertEquals(seed, exit.frozenSeed(restored.copy(mode8090 = "PAPER"), window.mint, "id", paper = true)!!, 0.0)
        assertNull(exit.frozenSeed(restored, window.mint, "id", paper = true))
        // no sealed seed: the lot's own closed pre-entry bars, once; nothing is not a seed
        assertEquals(seed, exit.lotSeed9892(seed) { 99.0 }, 0.0)
        assertEquals(12.5, exit.lotSeed9892(null) { 12.5 }, 0.0)
        assertTrue(exit.lotSeed9892(null) { null }.isNaN())
        assertTrue(exit.lotSeed9892(null) { -1.0 }.isNaN())
    }

    @Test fun schedulerUsesTheMatchedQuoteAndBothDispatchersRequireTheSameLiveLot() {
        val raw = BigInteger.TEN
        val q = HeldExitQuote8189.Quote8189(1.0, 9_800L, raw, 1.0, positionId8521 = "p",
            estimatedSellCostSol8521 = 0.11, lotId9496 = "p")
        val quote = Scheduler.comparedQuote(q, "p", raw, 9_000L, 10_000L)!!
        assertEquals(0.89, quote.net, 1e-9)
        assertEquals(200L, quote.ageMs)
        assertNull(Scheduler.comparedQuote(q.copy(lotId9496 = "other"), "p", raw, 9_000L, 10_000L))
        assertNull(Scheduler.comparedQuote(q, "p", BigInteger.ONE, 9_000L, 10_000L))
        assertNull(Scheduler.comparedQuote(q, "p", raw, 9_900L, 10_000L))
        val latch = Scheduler.Latch("p", 10_000L, Scheduler.TriggerKind.STOP_LOSS, quote.gross,
            10_000L, quote.ageMs, 0.9, quote.net)
        for (suffix in listOf("", "_RISKCLOCK")) {
            val reason = "PROTECTIVE_EXIT_STOP_LOSS_6450$suffix"
            assertTrue(exit.matchingStopLatch(reason, "p", 1_000L, 10_001L, latch))
            assertFalse(exit.matchingStopLatch(reason, "replacement", 1_000L, 10_001L, latch))
            assertFalse(exit.matchingStopLatch(reason, "p", 1_000L, 10_001L, null))
        }
    }

    @Test fun lossesFollowTheLotAcrossLateReplayAndRapidReentry() {
        val t = System.currentTimeMillis() - 900_000L
        val mint = "rapid-lot-$t"
        locks.onClose8019(mint, t, -2.0, "TIME_EXIT", "a")
        locks.onClose8019(mint, t + 800_000L, -2.0, "TIME_EXIT", "a")
        assertNull(locks.refusal8019(mint, t + 810_000L))
        locks.onClose8019(mint, t + 100_000L, -2.0, "TIME_EXIT", "b")
        assertEquals("REPEAT_LOSER_8022", locks.refusal8019(mint, t + 820_000L))
        val loss = RebuyLockout8019.Loss(t, "LIVE:mint,slot|id")
        assertEquals(loss, RebuyLockout8019.Loss.decode(loss.encode()))
        assertEquals("", RebuyLockout8019.Loss.decode(t.toString())!!.positionId)
    }

    @Test fun aFinalSaleSliceCannotTurnAPositionIntoALoser() {
        val last = Trade("SELL", "live", 0.4, 1.0, 3000L, pnlSol = -0.1, entryCostSol = 1.0,
            entryRawQty = BigInteger.TEN, canonicalConsumedRaw = BigInteger.valueOf(7))
        assertTrue(TradeHistoryStore.rebuyReturnPct(last, BigInteger.TEN).isNaN())
        val resumed = last.copy(entryRawQty = last.canonicalConsumedRaw, reason = "LIVE_SELL_FINALIZED_FROM_SIG_7362",
            mint = "exact-sale", positionId = "first-lot")
        assertTrue(TradeHistoryStore.rebuyReturnPct(resumed, BigInteger.TEN).isNaN())
        assertTrue(TradeHistoryStore.rebuyReturnPct(resumed, null).isNaN())
        assertEquals(-10.0, TradeHistoryStore.rebuyReturnPct(resumed, resumed.entryRawQty), 1e-9)
        assertFalse(locks.stoppedLoss8529(-0.3, "UNDERWATER_TIME_STOP_7739_0PCT"))
        assertFalse(locks.stoppedLoss8529(-0.3, "COINEXIT_9452_STOP_FLOOR_TRAIL"))
        assertTrue(locks.stoppedLoss8529(-0.3, "COINEXIT_9452_HARD_STOP_R3_-4PCT"))
    }

    @Test fun aCachedPriceCannotBorrowAPostSaleDecisionClock() {
        val close = 100_000L
        val now = close + 4_000L
        val mint = "basis-clock-$now"
        plays.noteLiveClose(mint, close)
        fun start(decision: Long, price: Long) = ForwardReturnLabeler7731.runnerStart(decision, price, now)
        assertNull(start(0L, now))
        assertNull(start(now, now + 1L))
        assertNull(start(now + 1L, now))
        assertNull(start(now, 0L))
        assertFalse(plays.issueTicket8397(mint, now, 0, start(close + 1_000L, close - 2_000L)))
        assertFalse(plays.issueTicket8397(mint, now, 0, start(close - 1L, close + 1_000L)))
        assertFalse(plays.issueTicket8397(mint, now, 0, start(close + 1L, close)))
        assertTrue(plays.issueTicket8397(mint, now, 0, start(close + 1_000L, close + 10L)))
        assertEquals(close + 10L, plays.ticketRunStart8681(mint, now)!!)
    }

    @Test fun onlyAFreshPostSaleRunCanReopenAndCapacityStillBinds() {
        val t = System.currentTimeMillis()
        val mint = "new-run-$t"
        assertTrue(plays.issueTicket8397(mint, t, 0, t - 60_000L))
        locks.onClose8019(mint, t + 1, -12.0, "HARD_STOP", "lot")
        assertFalse(plays.ticketActive8018(mint, t + 2))
        assertEquals("BIG_LOSER_8130", locks.refusal8019(mint, t + 2))
        assertFalse(plays.issueTicket8397(mint, t + 3, 0, t + 1))
        assertFalse(plays.issueTicket8397(mint, t + 3, 2, t + 2))
        assertTrue(plays.issueTicket8397(mint, t + 3, 0, t + 2))
        assertNull(locks.refusal8019(mint, t + 4))
        assertEquals("BIG_LOSER_8130", locks.refusal8019(mint, t + 180_004L))
    }
}
