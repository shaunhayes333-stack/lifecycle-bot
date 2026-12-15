package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TokenFacts
import org.junit.Assert.*
import org.junit.Test

class Aate9562RunnerDepthWakeTest {
    @Test fun onlyNewAcceptedChainDepthCanRescheduleAWatchedRunner() {
        val now = 100_000L
        val current = TokenFacts.Fact(1_500.0, "CHAIN_VAULT_8038", TokenFacts.Rank.CHAIN, now - 100L)
        assertTrue(MovingTokenRecheck8847.depthWake9562(true, current, now, now))
        assertFalse(MovingTokenRecheck8847.depthWake9562(false, current, now, now))
        assertFalse(MovingTokenRecheck8847.depthWake9562(true, current.copy(value = 40.0), now, now))
        assertFalse(MovingTokenRecheck8847.depthWake9562(true, current.copy(rank = TokenFacts.Rank.PROVIDER), now, now))
        assertFalse(MovingTokenRecheck8847.depthWake9562(true, current.copy(observedAtMs = now - 3_000L), now, now))
        assertFalse(MovingTokenRecheck8847.depthWake9562(true, current, now - 20_000L, now))
        assertFalse(MovingTokenRecheck8847.depthWake9562(true, current, now + 100L, now))
    }

    @Test fun successfulDepthStillNeedsFreshPriceAndIndependentMovement() {
        val now = 100_000L
        val current = TokenFacts.Fact(1_500.0, "CHAIN_VAULT_8038", TokenFacts.Rank.CHAIN, now)
        assertTrue(MovingTokenRecheck8847.depthWake9562(true, current, now, now))
        fun due(priceAt: Long, buyers: Int, net: Double) = MovingTokenRecheck8847.due8847(
            1.0, priceAt, current.value, 8_000.0, Double.NaN, null, buyers, 70.0, net, 0L, now)
        assertFalse(due(now, 0, 1.0))
        assertFalse(due(now - 30_000, 3, 1.0))
        assertFalse(due(now, 3, -1.0))
        assertTrue(due(now, 3, 1.0))
    }
}
