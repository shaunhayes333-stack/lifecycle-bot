package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.truth.CandidateMarkFresh8094
import com.lifecyclebot.engine.truth.LaunchPeak9476
import org.junit.Assert.*
import org.junit.Test

class Aate9476LaunchPeakTest {
    private val now = 1_796_500_000_000L
    private val limit = CandidateMarkFresh8094.FRESH_MS_8094
    private fun bar(at: Long, price: Double) = Candle(at, price, 0.0, 0.0, 0.0)
    private fun vote(price: Double, at: Long, vararg bars: Candle): Double {
        val w = LaunchPeak9476.read(price, at, bars.toList(), now)
        return w.ratio(w.session, now)
    }

    @Test fun anOldHistoryHighCannotResurrectAMissingCurrentPrice() {
        val stale = bar(now - limit - 1, 15.0)
        assertTrue(vote(0.0, 0, bar(now - 30000, 10.0), stale).isNaN())
        assertTrue(vote(15.0, stale.ts, bar(now - 30000, 10.0)).isNaN())
        assertEquals(1.0, vote(15.0, now - limit, bar(now - 30000, 10.0)), 0.0)
    }

    @Test fun validNewerCandleWinsWithoutUsingIterationOrderOrFuturePrices() {
        val old = bar(now - 3000, 20.0)
        val next = bar(now - 15, 10.0)
        val future = bar(now + 1, 400.0)
        assertEquals(0.5, vote(20.0, old.ts, next, future, old), 0.0)
        assertEquals(0.5, vote(0.0, 0, old, next), 0.0)
        assertTrue(vote(400.0, now + 1, old).isNaN())
        assertTrue(vote(9.0, next.ts, next, old).isNaN())
    }

    @Test fun incompleteAndSyntheticBarsDoNotWitnessTheCurrentHigh() {
        val old = bar(now - 60000, 4.0)
        val open = bar(now - 1000, 6.0).copy(intervalMs8521 = 60000L)
        assertTrue(vote(0.0, 0, old, open, bar(now, 7.0).copy(synthetic = true)).isNaN())
        assertEquals(1.0, vote(0.0, 0, old, open.copy(intervalMs8521 = 1000L)), 0.0)
    }

    @Test fun repeatedOnePrintIsNotAComparisonAndARealHighSurvivesWindowChurn() {
        val one = LaunchPeak9476.read(10.0, now - 1, emptyList(), now)
        assertTrue(one.ratio(one.session.merge(one.session), now).isNaN())
        val later = LaunchPeak9476.read(8.0, now, emptyList(), now)
        val merged = one.session.merge(later.session)
        assertEquals(0.8, later.ratio(merged, now), 0.0)
        assertTrue(one.ratio(merged, now).isNaN())
        val different = LaunchPeak9476.read(11.0, now, emptyList(), now)
        assertTrue(different.ratio(merged.merge(different.session), now).isNaN())
        val equal = LaunchPeak9476.read(10.0, now, emptyList(), now)
        assertEquals(1.0, equal.ratio(one.session.merge(equal.session), now), 0.0)
    }
}
