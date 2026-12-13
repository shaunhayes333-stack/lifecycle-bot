package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CandidateMarkFresh8094
import com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401
import org.junit.Assert.*
import org.junit.Test

class Aate9476LaunchOwnerTest {
    @Test fun phaseCacheCannotRenewAnExpiredQuoteOrHideTheNextDrop() {
        val now = System.currentTimeMillis()
        val ts = TokenState(("P03Window9476" + System.nanoTime()).padEnd(40, 'A') + "pump")
        ts.history.addLast(Candle(now - 30000, 5.0, 0.0, 0.0, 0.0))
        ts.history.addLast(Candle(now - 20000, 10.0, 0.0, 0.0, 0.0))
        fun vote(at: Long) = LaunchPhaseAuthority7401.snapshot(ts, at, 60000L).currentVsRecentPeak
        assertTrue(vote(now).isNaN())
        ts.lastPrice = 10.0
        ts.lastPriceUpdate = now - CandidateMarkFresh8094.FRESH_MS_8094
        assertEquals(1.0, vote(now), 0.0)
        assertTrue(vote(now + 1).isNaN())
        ts.lastPriceUpdate = now + 2
        ts.lastPrice = 6.0
        assertEquals(0.6, vote(now + 2), 0.0)
        ts.history.addLast(Candle(now + 3, 9.0, 0.0, 0.0, 0.0))
        assertEquals(0.9, vote(now + 3), 0.0)
    }
}
