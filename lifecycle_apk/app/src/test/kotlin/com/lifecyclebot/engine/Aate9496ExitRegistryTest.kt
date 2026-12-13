package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as P
import com.lifecyclebot.engine.truth.CanonicalPriceMarkRegistry6522 as Registry
import com.lifecyclebot.engine.truth.CanonicalMarkPurpose6570 as Purpose
import com.lifecyclebot.engine.truth.HeldExitQuote8189 as Q
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9496ExitRegistryTest {
    @Test fun aNewerSpotAndAnOlderExitRemainIndependent() {
        val mint = "9o3iDgNPnZTMF8GcXKxzFTxRqme9mJw5WF7RnXtMpump"
        val now = System.currentTimeMillis()
        val raw = BigInteger("63331990605")
        val p = P.Position("p9496", "live", mint, "T", "QUALITY", "r", now - 90000L, .05, raw, raw,
            0.0, 0.0, 0.0, 0.0, 6, 6, P.Lifecycle.OPEN, now - 90000L, "")
        val q = Q.Quote8189(.0008246, now - 3000L, raw, .049, lotId9496 = p.positionId,
            openedAt9496 = p.openedAtMs, scale9496 = 6)
        Registry.resetForTest()
        try {
            assertTrue(Registry.publishRepairedExitEconomic7418(mint, .0008247, "HELD_HOT_EXECUTABLE_SELL_QUOTE_7876",
                true, now - 74000L, raw, p.positionId))
            assertTrue(Registry.publishRepairedExitEconomic7418(mint, .0008317, "LOCKED_VENUE_POOL", true, now - 1000L))
            assertFalse(Q.refreshExact9496(q, p.copy(positionId = "reentry"), now))
            assertFalse(Q.refreshExact9496(q, p.copy(remainingQtyRaw = raw - BigInteger.ONE), now))
            assertFalse(Q.refreshExact9496(q.copy(observedAtMs = now - 21000L), p, now))
            assertEquals(now - 74000L, Registry.get(mint, Purpose.EXIT_ECONOMIC)!!.timestampMs)
            assertTrue(Q.refreshExact9496(q, p, now))
            val result = Registry.get(mint, Purpose.EXIT_ECONOMIC)!!
            assertEquals(p.positionId, result.exitPositionId)
            assertEquals(raw, result.exitQuantityRaw)
            assertEquals(q.observedAtMs, result.timestampMs)
            assertEquals(now - 1000L, Registry.get(mint, Purpose.HELD_INDICATIVE)!!.timestampMs)
            assertFalse(Q.refreshExact9496(q, p, now))
            assertNull(Registry.get(mint, Purpose.EXECUTABLE_ENTRY_QUOTE))
        } finally { Registry.resetForTest() }
    }
}
