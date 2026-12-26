package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.HeldExitQuote8189
import com.lifecyclebot.engine.truth.MarkIdentityRepairAuthority7236
import com.lifecyclebot.engine.truth.ProtectiveExitScheduler6450
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.math.BigInteger

class AateStopProbeFreshnessTest {
    private val cache = MarkIdentityRepairAuthority7236
    private val stops = StopMarkConfirm8418
    private val mint = "fixture|stop-probe" // cannot be routed
    private val id = "LIVE:$mint:fixture"
    private val t = 1_000_000L
    private val hard = "CATASTROPHIC_HARD_BACKSTOP_-25"
    private fun live() = TokenState(mint = mint, symbol = "TEST").apply {
        position = position.copy(isPaperPosition = false, positionId = id, entryPrice = 1.0,
            entryTime = t - 20_000L, qtyToken = 10.0, costSol = 1.0)
        lastPriceSource = "DEXSCREENER_BATCH"
        lastPrice = 0.34
        lastPriceUpdate = t
    }

    private var fixture: LiveProfitFixture9465? = null

    @Before @After fun reset() {
        fixture?.close()
        fixture = null
        stops.resetForTest8419()
        cache.invalidateExecutable8432(mint)
    }

    // Keep the old generic cache controls. Only a bound sell answers the stop.
    private fun sell(ts: TokenState, price: Double, at: Long) {
        if (fixture == null) fixture = LiveProfitFixture9465(ts)
        heldStopSample9751(ts, price, at)
    }

    @Test fun aLateAnswerCannotRewriteTheStartOfTheFall() {
        val prior = cache.beginExecutable(mint, t - 1, 5_000L)!!
        val ts = live()
        assertNull(stops.stopVenueHold9580(ts, hard, t))
        assertTrue(cache.publishExecutable(mint, prior, 0.99))
        assertEquals(t - 1, cache.executableSnapshot7301(mint, t + 500L)!!.tsMs)
        assertNull(stops.stopVenueHold9580(ts, hard, t + 500L))
        assertTrue(stops.sellsWithoutRouteQuote8706(ts, hard, t + 500L))
    }

    @Test fun aFreshRefutationStillHoldsButTheGenericMinuteCannotHoldACollapse() {
        val ts = live()
        cache.recordExecutableForTest8419(mint, 0.98, t)
        sell(ts, 0.98, t)
        assertEquals(stops.HOLD_REFUTED_9580, stops.stopVenueHold9580(ts, hard, t))
        assertFalse(stops.sellsWithoutRouteQuote8706(ts, hard, t + 8_000L))
        assertNotNull("generic mark remains cached", cache.executableSnapshot7301(mint, t + 8_001L))
        assertNull(stops.stopVenueHold9580(ts, hard, t + 8_001L))
        assertTrue(stops.sellsWithoutRouteQuote8706(ts, hard, t + 8_001L))
        ts.lastPrice = 0.72
        assertFalse("a single off-pool wick still waits", stops.sellsWithoutRouteQuote8706(ts, hard, t + 8_002L))
    }

    @Test fun twoOwnPoolMarksCanActAfterTheProbeExpiresOnTheBbvUePath() {
        // BBVUEYXs…:66824:14. Normalized +48 s close before the +49 s buy,
        // then +70, +78, +79 and +80 s closes. The stale probe and pool
        // attribution are test inputs, not reconstructed historical quotes.
        val ts = live().apply {
            position = position.copy(entryPrice = 1.391)
            lastPriceSource = "PUMP_PORTAL_TRADE_WS_7278"
        }
        fun checkAt(second: Long, close: Double): String? {
            ts.lastPriceUpdate = t + (second - 70L) * 1_000L
            ts.lastPrice = close
            return stops.stopVenueHold9580(ts, hard, ts.lastPriceUpdate)
        }
        cache.recordExecutableForTest8419(mint, 1.36, t)
        sell(ts, 1.36, t)
        assertEquals(stops.HOLD_REFUTED_9580, checkAt(70, 0.83925))
        assertEquals(stops.HOLD_REFUTED_9580, checkAt(78, 0.93476))
        assertEquals(stops.HOLD_AWAITING_9580, checkAt(79, 1.0157))
        assertNull(checkAt(80, 0.95470))
        assertTrue(stops.sellsWithoutRouteQuote8706(ts, hard, t + 10_000L))
    }

    @Test fun theFiveSecondRecheckCannotBeOverwrittenOrRevivedAfterInvalidation() {
        val slow = cache.beginExecutable(mint, t, 5_000L)!!
        assertNull(cache.beginExecutable(mint, t + 4_999L, 5_000L))
        val refresh = cache.beginExecutable(mint, t + 5_000L, 5_000L)!!
        assertTrue(cache.publishExecutable(mint, refresh, 0.67))
        assertFalse(cache.publishExecutable(mint, slow, 0.99))
        assertEquals(0.67, cache.executableSnapshot7301(mint, t + 5_010L)!!.priceUsd, 0.0)
        assertNull(cache.executableSnapshot7301(mint, t + 4_999L))
        val stale = cache.beginExecutable(mint, t + 10_000L, 5_000L)!!
        cache.invalidateExecutable8432(mint)
        val retry = cache.beginExecutable(mint, t + 10_000L, 5_000L)!!
        assertFalse(cache.publishExecutable(mint, stale, 0.99))
        assertTrue(cache.publishExecutable(mint, retry, 0.65))
    }

    @Test fun theRiskClockLineSurvivesAnUnansweredRouteCheck() {
        val reason = "PROTECTIVE_EXIT_CATASTROPHE_6450_RISKCLOCK"
        val ts = live()
        val scheduler = ProtectiveExitScheduler6450
        scheduler.latchTrigger(id, ProtectiveExitScheduler6450.TriggerKind.CATASTROPHE, 0.89, thresholdPrice8521 = 0.9076)
        try {
            // mew's -6.85% read confirms the latched -9.24% but would refute a generic -15%.
            cache.recordExecutableForTest8419(mint, 0.9315, t)
            sell(ts, 0.9315, t)
            assertNull(stops.stopVenueHold9580(ts, reason, t))
            assertTrue(stops.sellsWithoutRouteQuote8706(ts, reason, t + 1))
            assertFalse("named depth still wins", stops.sellsWithoutRouteQuote8706(ts, hard, t + 2))
            cache.recordExecutableForTest8419(mint, 0.98, t + 3)
            sell(ts, 0.98, t + 3)
            assertFalse(stops.sellsWithoutRouteQuote8706(ts, reason, t + 3))
            assertTrue(stops.sellsWithoutRouteQuote8706(ts, "DEV_DUMP_PUSH_100PCT_8008", t + 3))
            ts.position = ts.position.copy(isPaperPosition = true)
            assertTrue(stops.sellsWithoutRouteQuote8706(ts, reason, t + 3))
        } finally {
            val now = System.currentTimeMillis()
            val q = HeldExitQuote8189.Quote8189(1.0, now, BigInteger.TEN, 1.0,
                positionId8521 = id, estimatedSellCostSol8521 = 0.0, lotId9496 = id)
            scheduler.invalidateQuotedLoss8521(id, BigInteger.TEN, q, now, now)
        }
    }
}
