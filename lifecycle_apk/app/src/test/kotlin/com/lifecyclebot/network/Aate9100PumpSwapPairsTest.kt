package com.lifecyclebot.network

import org.junit.Assert.*
import org.junit.Test

class Aate9100PumpSwapPairsTest {
    @Test fun dominantStablePoolDoesNotHideTheParentSolMarket() {
        val parent = "SPCX"
        val sol = ChainLaunchFeed8179.WSOL_8179
        fun row(base: String, quote: String, addr: String, depth: Double) =
            DexPools8285.PoolRow8285(base, addr, "venue", quote, depth, 1.0, 1.0, 123L)
        val rows = listOf(row(parent, "USDC", "dominant", 2_600_000.0), row("child", parent, "child-pool", 22_000.0),
            row(parent, sol, "excluded", 800_000.0), row(parent, sol, "orca", 147_000.0),
            row(parent, sol, "meteora", 535_000.0), row(parent, sol, "raydium", 219_000.0))
        assertTrue(PumpSwapTape8307.independentSolPools9104(parent, "excluded", rows.take(1)).isEmpty())
        assertEquals(listOf("meteora", "raydium"), PumpSwapTape8307.independentSolPools9104(parent, "excluded", rows))
    }

    @Test fun normalizedAmountsKeepThePoolSignerSideAndTime() {
        // 40 USDC (6 decimals), 2000 base tokens (8 decimals), SOL at USD 80.
        val raw = PumpSwapEvent8191(true, 0.040, 200000.0, "signer", "pool", 1234)
        val priced = raw.inSol9100(8, 6, 1.0 / 80.0)!!
        assertEquals(0.5, priced.sol, 1e-12)
        assertEquals(2000.0, priced.tokens, 1e-10)
        assertEquals("signer", priced.user)
        assertEquals("pool", priced.pool)
        assertEquals(1234L, priced.tsSec)
        assertTrue(priced.isBuy)
    }

    @Test fun tokenQuoteUsesItsOwnDecimalsAndRequiresAnIndependentPrice() {
        val raw = PumpSwapEvent8191(false, 2.0, 20.0, "s", "p", 100)
        assertEquals(0.05, raw.inSol9100(6, 8, 0.0025)!!.sol, 1e-12)
        assertEquals(2.0, raw.inSol9100(6, 9, 1.0)!!.sol, 1e-12)
        assertNull(raw.inSol9100(6, -1, 1.0))
        assertNull(raw.inSol9100(6, 6, Double.NaN))
        assertNull(raw.inSol9100(6, 6, 0.0))
    }
}
