package com.lifecyclebot.network

import org.junit.Assert.*
import org.junit.Test

class Aate9100PumpSwapPairsTest {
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
