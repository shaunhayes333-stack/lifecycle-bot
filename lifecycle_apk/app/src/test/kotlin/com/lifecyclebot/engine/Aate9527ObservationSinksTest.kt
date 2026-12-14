package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ConcentratedPrice8418
import com.lifecyclebot.engine.truth.OnChainDepth8038
import com.lifecyclebot.network.PoolVirtualQuote8952
import org.junit.Assert.*
import org.junit.Test

class Aate9527ObservationSinksTest {
    @Test fun pairedPoolReadersCannotReplaceANewerSwapObservation() {
        val pool = "PairedPool9527".padEnd(32, '1')
        // Held base-mint read, newer stream event, then the delayed quote-mint pool read.
        PoolVirtualQuote8952.note8952(pool, 5_000_000_000.0, 2_000L)
        PoolVirtualQuote8952.note8952(pool, 11_000_000_000.0, 4_000L)
        PoolVirtualQuote8952.note8952(pool, 8_000_000_000.0, 2_500L)
        assertEquals(21.0, PoolVirtualQuote8952.effectiveSol8952(pool, 10.0)!!, 0.0)
    }

    @Test fun virtualReserveValidationUnitsNegativeValuesAndTimestampTiesArePreserved() {
        val pool = "VirtualRules9527".padEnd(32, '1')
        PoolVirtualQuote8952.note8952(pool, 5_000_000.0, 2_000L)
        assertEquals(55.0, PoolVirtualQuote8952.effectiveUnits9105(pool, 50.0, 6)!!, 0.0)
        PoolVirtualQuote8952.note8952(pool, Double.NaN, 8_000L)
        PoolVirtualQuote8952.note8952(pool, -3_000_000_000.0, 3_000L)
        assertEquals(7.0, PoolVirtualQuote8952.effectiveSol8952(pool, 10.0)!!, 0.0)
        PoolVirtualQuote8952.note8952(pool, Double.POSITIVE_INFINITY, 9_000L)
        PoolVirtualQuote8952.note8952(pool, -2_000_000_000.0, 3_000L)
        assertEquals(8.0, PoolVirtualQuote8952.effectiveSol8952(pool, 10.0)!!, 0.0)
        assertNull(PoolVirtualQuote8952.effectiveSol8952(pool, 1.0))
    }

    @Test fun concentratedPriceKeepsTheNewestFullMintAndItsPool() {
        val mint = "Concentrated9527-full-mint"
        val owner = OnChainDepth8038.RAYDIUM_CLMM_8418
        ConcentratedPrice8418.record8418(mint, 2e-6, owner, 2_000L, "new-held-pool")
        ConcentratedPrice8418.record8418(mint, 9e-6, owner, 1_000L, "old-analytics-pool")
        val price = ConcentratedPrice8418.fresh8418(mint, 5_000L, 2_001L)!!
        assertEquals(2_000L, price.atMs)
        assertEquals(2e-6, price.solPerCoin, 0.0)
        assertEquals("new-held-pool", price.pool)
        assertEquals("CHAIN_RAYDIUM_CLMM_SQRT_8418", price.source)
    }

    @Test fun invalidNewerStatePricesDoNotPoisonTheClockAndEqualTimestampsStillReplace() {
        val mint = "ConcentratedValidation9527-full-mint"
        val owner = OnChainDepth8038.ORCA_WHIRLPOOL_8418
        ConcentratedPrice8418.record8418(mint, 2e-6, owner, 2_000L, "first")
        for (invalid in listOf(Double.NaN, Double.POSITIVE_INFINITY, 0.0, -1.0))
            ConcentratedPrice8418.record8418(mint, invalid, owner, 8_000L, "invalid")
        ConcentratedPrice8418.record8418(mint, 3e-6, owner, 3_000L, "valid")
        ConcentratedPrice8418.record8418(mint, 4e-6, owner, 3_000L, "same-time")
        val price = ConcentratedPrice8418.fresh8418(mint, 5_000L, 3_001L)!!
        assertEquals(3_000L, price.atMs)
        assertEquals(4e-6, price.solPerCoin, 0.0)
        assertEquals("same-time", price.pool)
    }
}
