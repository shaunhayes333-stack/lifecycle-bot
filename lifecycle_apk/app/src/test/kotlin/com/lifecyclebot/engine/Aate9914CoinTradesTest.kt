package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CoinTrades9914
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9914 (R605) — one read of a coin's own stored trades with time, price, SOL, side and wallet, bounded, oldest first. */
class Aate9914CoinTradesTest {
    @Test fun rowsComeBackOldestFirstWithTheirSideSizeAndWallet() {
        val old = CoinTrades9914.source9914
        try {
            CoinTrades9914.source9914 = { _, _, rows ->
                // the store answers newest first, as its query orders
                val t = longArrayOf(3_000L, 2_000L, 1_000L)
                for (i in t.indices) { rows.t[i] = t[i]; rows.p[i] = t[i] / 1e9; rows.sol[i] = i + 0.5; rows.buy[i] = i != 1; rows.wallet[i] = "w$i" }
                rows.n = 3; rows.reverse(); 3
            }
            val rows = CoinTrades9914.Rows9914(10)
            assertEquals(3, CoinTrades9914.read9914("m9914", 0L, rows))
            assertArrayEquals(longArrayOf(1_000L, 2_000L, 3_000L), rows.t.copyOf(3))
            assertEquals("w2", rows.wallet[0]); assertEquals("w0", rows.wallet[2])
            assertTrue(rows.buy[0]); assertTrue(!rows.buy[1])
            assertEquals(2.5, rows.sol[0], 0.0)
            CoinTrades9914.source9914 = { _, _, _ -> throw IllegalStateException("store down") }
            assertEquals(-1, CoinTrades9914.read9914("m9914", 0L, rows))
            assertEquals(0, rows.n); assertNull(rows.wallet[0])
        } finally { CoinTrades9914.source9914 = old }
    }

    @Test fun oneReadIsBoundedWhateverTheCallerAsks() {
        assertEquals(CoinTrades9914.MAX_ROWS_9914, CoinTrades9914.Rows9914(1_000_000).cap)
        assertEquals(1, CoinTrades9914.Rows9914(0).cap)
        assertTrue(CoinTrades9914.ROWS_SQL_9914.contains("WHERE m=? AND t>=?") && CoinTrades9914.ROWS_SQL_9914.endsWith("ORDER BY t DESC LIMIT ?"))
    }
}
