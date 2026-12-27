package com.lifecyclebot.perps

import org.junit.Assert.*
import org.junit.Test

class Aate9774CryptoQueueRegressionTest {
    private val punch = "NV2RYH954cTJ3ckFUpvfqaQXU4ARqqDH3562nFSpump"

    @Test fun missingPaperBasisAllowsFreshEvidenceWithoutCompletingTheAsset() {
        val reason = "CRYPTO_PAPER_ENTRY_BASIS_UNOBSERVED_7275"
        val token = DynamicAltTokenRegistry.DynToken(punch, "PUNCH", "PUNCH", "solana",
            price = 0.000515, priceObservedAtMs8372 = 1L)
        val next = token.copy(priceObservedAtMs8372 = 70_000L)
        assertTrue(CryptoAltTrader.retryableEntryWait8870(reason))
        assertTrue(CryptoAltTrader.retryableEntryWait8870("CRYPTO_LIVE_PRICE_REFRESH_WAIT_8870"))
        assertFalse(CryptoAltTrader.retryableEntryWait8870("CANONICAL_BLOCKED:SAFETY_REFUSED_8136"))
        assertFalse(CryptoAltTrader.retryableEntryWait8870("CANONICAL_BLOCKED:LIVE_NON_POSITIVE_EXPECTANCY_7828"))
        try {
            assertTrue(DynamicAltTokenRegistry.markEvaluationStarted6567(token))
            assertFalse(DynamicAltTokenRegistry.markEvaluationStarted6567(next))
            assertTrue(DynamicAltTokenRegistry.releaseEvaluationForRetry7418(token, reason))
            assertTrue(DynamicAltTokenRegistry.markEvaluationStarted6567(next))
        } finally {
            DynamicAltTokenRegistry.releaseEvaluationForRetry7418(next, "TEST_DONE")
        }
    }

    @Test fun onlyAnExactFreshSolanaObservationCanSaveTheFirstLiveRead() {
        val row = DynamicAltTokenRegistry.DynToken(punch, "PUNCH", "PUNCH", "solana",
            price = 0.000515, priceObservedAtMs8372 = 85_000L)
        fun ready(tok: DynamicAltTokenRegistry.DynToken?) = CryptoAltTrader.sharedBasisReady9774(punch, tok, 100_000L)
        assertTrue(ready(row))
        assertTrue(ready(row.copy(priceObservedAtMs8372 = 100_000L)))
        assertFalse(ready(null))
        assertFalse(ready(row.copy(chainId = "ethereum")))
        assertFalse(ready(row.copy(tokenAddress = punch.lowercase())))
        for (stamp in listOf(0L, 84_999L, 100_001L))
            assertFalse(ready(row.copy(priceObservedAtMs8372 = stamp)))
        for (price in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY))
            assertFalse(ready(row.copy(price = price)))
    }

    @Test fun specialistRefreshRetainsTheFirstAttemptWithoutAliasingAnotherSetup() {
        val mint = "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh"
        fun bluechip(price: Double, at: Long) = CryptoAltTrader.AltSignal(
            PerpsMarket.DYN, PerpsDirection.LONG, 105, 100, price, 1.0, emptyList(), emptyMap(),
            dynMint = mint, dynChainId = "solana", dynAssetKey = "solana|$mint",
            strategy7803 = "DESK_BLUECHIP", signalAtMs9774 = at)
        val clock = CryptoSignalClock9774()
        val first = bluechip(50135.8119, 100L)
        val retry = bluechip(first.price, 90_100L)
        val reprice = retry.copy(price = 50139.0, priceObservedAtMs8870 = 90_300L)
        val newSetup = bluechip(reprice.price, 90_100L)
        fun key(s: CryptoAltTrader.AltSignal) =
            CryptoSignalClock9774.Key(1L, mint, s.strategy7803, s.direction.name, s.clockRevision9774)
        assertEquals(0L, reprice.candidateVersion7803)
        assertTrue(first.clockRevision9774 > 0)
        assertEquals(key(first), key(reprice))
        assertNotEquals(key(reprice), key(newSetup))
        assertEquals(100L, clock.record(key(first), first.signalAtMs9774, 100L, true, false))
        assertEquals(100L, clock.record(key(retry), retry.signalAtMs9774, 90_100L, true, false))
        assertEquals(90_100L, clock.record(key(newSetup), newSetup.signalAtMs9774, 90_100L, true, false))
        assertEquals(100L, clock.record(key(reprice), reprice.signalAtMs9774, 92_000L, false, true))
    }
}
