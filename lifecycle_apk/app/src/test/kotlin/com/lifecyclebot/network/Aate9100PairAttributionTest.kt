package com.lifecyclebot.network

import com.lifecyclebot.engine.truth.MintSupply8418
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

class Aate9100PairAttributionTest {
    @Test fun onlyFreshEventsWithVerifiedPairAndDecimalsCanBeConverted() {
        val base = "Bq8t7KDUF6iABDCywSLRWV9JU69TjT79qb5PLqe5pump"
        val quote = "C7LySzSkWge4mXbB9eW3jtnZJEYC9bRKSoiCA3ukpump"
        val pool = "38zYTqHjmUEXdi1Gds4spETwXDimGQDYjurbdUdKrNpG"
        val now = 1795976096000L
        val ev = PumpSwapEvent8191(true, 0.002, 1000.0, "wallet", pool, now / 1000)
        try {
            PumpSwapTape8307.clearForTest8307()
            QuoteTruth8952.resetForTest8952()
            MintSupply8418.resetForTest8418()
            assertNull(PumpSwapTape8307.pricedSwap9100(ev, now))
            PumpSwapTape8307.noteVerifiedPair9100(pool, base, quote, now)
            PumpSwapTape8307.noteVerifiedPair9100(pool, quote, base, now)
            assertEquals(base, PumpSwapTape8307.mintForPool8307(pool))
            assertEquals(quote, PumpSwapTape8307.quoteForPool9100(pool))
            for (mint in listOf(base, quote)) MintSupply8418.accept8418(MintSupply8418.Supply8418(
                mint, BigInteger.TEN.pow(15), 6, 123L, now, MintSupply8418.Source8418.MINT_ACCOUNT), false)
            QuoteTruth8952.noteNonSol8952(quote, QuoteTruth8952.PUMP, 0.005, now)
            assertEquals(0.01, PumpSwapTape8307.pricedSwap9100(ev, now)!!.sol, 1e-12)
            assertNull(PumpSwapTape8307.pricedSwap9100(ev, now + 60000))
        } finally {
            PumpSwapTape8307.clearForTest8307()
            QuoteTruth8952.resetForTest8952()
            MintSupply8418.resetForTest8418()
        }
    }
}
