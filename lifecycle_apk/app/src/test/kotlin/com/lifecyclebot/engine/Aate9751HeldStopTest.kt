package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.HeldExitQuote8189 as Quotes
import com.lifecyclebot.engine.truth.MarkIdentityRepairAuthority7236 as Marks
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

internal fun heldStopSample9751(ts: TokenState, px: Double, at: Long): Quotes.Quote8189 {
    val p = ts.position
    val raw = BigDecimal.valueOf(p.qtyToken).movePointRight(6).toBigIntegerExact()
    val q = Quotes.Quote8189(px, at, raw, p.costSol * px / p.entryPrice,
        lotId9496 = p.positionId, openedAt9496 = p.entryTime, scale9496 = 6)
    Quotes.putForTest8189(ts.mint, q)
    return q
}

class Aate9751HeldStopTest {
    private val stop = StopMarkConfirm8418
    private val t = 1_000_000L
    private val hard = "COINEXIT_9452_HARD_STOP_R15_-24PCT"

    private fun withLot(check: (TokenState, LiveProfitFixture9465) -> Unit) {
        val ts = TokenState(mint = "fixture|stop9751", symbol = "TEST").apply {
            position = position.copy(positionId = "LIVE:$mint:open", entryTime = t - 60_000L, entryPrice = 1.0,
                isPaperPosition = false, qtyToken = 10.0, costSol = 1.0)
            lastPriceSource = "DEXSCREENER_BATCH"
            lastPrice = 0.76
            lastPriceUpdate = t
        }
        stop.resetForTest8419()
        try {
            LiveProfitFixture9465(ts).use { f -> f.loseQuote(); check(ts, f) }
        } finally {
            stop.resetForTest8419()
            Marks.invalidateExecutable8432(ts.mint)
        }
    }

    @Test fun smallBuyCannotRefuteASellOrConfirmAPhantom() = withLot { ts, _ ->
        val attempt = Marks.beginExecutable(ts.mint, t, 5_000L)!!
        assertTrue(Marks.publishExecutable(ts.mint, attempt, 0.99))
        assertEquals(stop.HOLD_AWAITING_9580, stop.stopVenueHold9580(ts, hard, t))
        heldStopSample9751(ts, 0.83, t + 100L)
        assertNull(stop.stopVenueHold9580(ts, hard, t + 101L))
        assertTrue(stop.sellsWithoutRouteQuote8706(ts, hard, t + 101L))
        val next = Marks.beginExecutable(ts.mint, t + 5_000L, 5_000L)!!
        assertTrue(Marks.publishExecutable(ts.mint, next, 0.55))
        heldStopSample9751(ts, 0.98, t + 5_000L)
        assertEquals(stop.HOLD_REFUTED_9580, stop.stopVenueHold9580(ts, hard, t + 5_001L))
        assertFalse(stop.sellsWithoutRouteQuote8706(ts, hard, t + 5_001L))
    }

    @Test fun partialReentryAgeAndIdentityAreBinding() = withLot { ts, f ->
        val q = heldStopSample9751(ts, 0.84, t)
        fun at(now: Long) = stop.heldStopQuote9751(ts, t, now)
        assertSame(q, at(t + 8_000L))
        assertNull(at(t + 8_001L))
        for (bad in listOf(q.copy(lotId9496 = ""), q.copy(lotId9496 = "old"), q.copy(positionId8521 = "old"),
            q.copy(observedAtMs = t - 1), q.copy(observedAtMs = t + 1), q.copy(openedAt9496 = t - 2),
            q.copy(scale9496 = 9), q.copy(source = "JUPITER_EXECUTABLE_QUOTE_7301"), q.copy(proceedsSol = null),
            q.copy(priceUsd = Double.NaN))) {
            Quotes.putForTest8189(ts.mint, bad)
            assertNull(bad.toString(), at(t))
        }
        Quotes.putForTest8189(ts.mint, q)
        f.confirmQuarter9499()
        assertNull(at(t))
        val after = q.copy(rawQty = q.rawQty - q.rawQty.shiftRight(2), proceedsSol = 0.63, observedAtMs = t + 1)
        Quotes.putForTest8189(ts.mint, after)
        assertSame(after, at(t + 1))
    }

    @Test fun twoOpeningClocksRequireAnAnswerAfterBothAndFeedbackBindsToThisLot() = withLot { ts, _ ->
        ts.position = ts.position.copy(entryTime = t - 2_000L)
        heldStopSample9751(ts, 0.97, t)
        assertNull("wrong canonical open", stop.heldStopQuote9751(ts, t, t))
        val q = Quotes.last8189(ts.mint)!!.copy(openedAt9496 = t - 60_000L,
            positionId8521 = ts.position.positionId, stopFeedback9743 = true, estimatedSellCostSol8521 = 0.0)
        Quotes.putForTest8189(ts.mint, q)
        assertEquals(false, stop.cachedSellQuoteVerdict8521(ts, -15.0, t))
        Quotes.putForTest8189(ts.mint, q.copy(observedAtMs = t - 2_001L))
        assertNull(stop.heldStopQuote9751(ts, t - 3_000L, t))
        Quotes.putForTest8189(ts.mint, q)
        ts.position = ts.position.copy(positionId = "LIVE:next")
        assertNull(stop.cachedSellQuoteVerdict8521(ts, -15.0, t))
    }

    @Test fun lossLineIsIndependentOfHowFarTheFirstPrintOvershotIt() {
        assertEquals(-15.0, stop.stopDepthPct8489(hard)!!, 0.0)
        assertEquals(-15.0, stop.stopDepthPct8489("COINEXIT_9452_HARD_STOP_R15_-17PCT")!!, 0.0)
        for (r in listOf(8.0, 11.25, 15.0, 15.625, 25.0)) {
            val a = CoinExit9452.decideLoss9456(-32.5, r)!!.first
            val b = CoinExit9452.decide9832(-32.5, 0.0, r, Double.NaN, false)!!.first
            assertEquals(a, b)
            assertEquals(-r, stop.stopDepthPct8489(a)!!, 0.0)
        }
        assertFalse(stop.venueRefutes8489(-10.0, stop.stopDepthPct8489(hard)))
        assertTrue(stop.venueRefutes8489(-5.4, stop.stopDepthPct8489(hard)))
        assertEquals(-25.0, stop.stopDepthPct8489("CATASTROPHIC_HARD_BACKSTOP_-25")!!, 0.0)
    }
}
