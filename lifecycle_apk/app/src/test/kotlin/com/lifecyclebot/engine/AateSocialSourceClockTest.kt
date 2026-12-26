package com.lifecyclebot.engine

import com.lifecyclebot.network.DexScreenerSocialSource as Source
import org.junit.Assert.*
import org.junit.Test

class AateSocialSourceClockTest {
    @Test fun distinctCaseNeverSuppliesAnotherMintsObservation() {
        val mint = "SoCiaLTest11111111111111111111111111"
        val other = "soCiaLTest11111111111111111111111111"
        Source.observePair8809(mint, 3, 70.0)
        assertNull(Source.peek7895(other))
        Source.observePair8809(other, 0, 0.0)
        assertEquals(70.0, Source.peek7895(mint)!!.boostTotal, 0.0)
        assertEquals(0.0, Source.peek7895(other)!!.boostTotal, 0.0)
    }

    @Test fun readsAndSmallerObservationsCannotRenewAHigh() {
        val mint = "clock-test-boost"
        val at = 100_000L
        Source.observePairAt(mint, 3, 70.0, at)
        Source.observePairAt(mint, 2, 0.0, at + 1000L)
        val seen = Source.peek7895(mint, at + 2000L)!!
        assertEquals(3.0, seen.links()!!, 0.0)
        assertEquals(70.0, seen.boostTotal, 0.0)
        assertEquals(listOf(at, at), Source.mentions("COIN", seen).map { it.ts })
        assertNull(Source.peek7895(mint, at - 1L))
        assertNull(Source.peek7895(mint, at + 1_800_000L))
        Source.observePairAt(mint, 0, 0.0, at + 1_800_001L)
        val zero = Source.peek7895(mint, at + 1_800_002L)!!
        assertEquals(0.0, zero.boostTotal, 0.0)
        assertEquals(0.0, zero.links()!!, 0.0)
    }

    @Test fun orderAnswerAndSocialReadHaveIndependentAges() {
        val s = Source.Social(10.0, 1, true, 12_345L, 1, 1L, 2L, 3L, 4L, 12_345L)
        val paid = s.current(1_900_000L)
        assertEquals(1, paid.dexPaid)
        assertFalse(paid.socialObserved())
        assertTrue(paid.boostTotal.isNaN())
        assertNull(paid.links())
        assertTrue(Source.mentions("COIN", paid).isEmpty())
        val expired = s.current(12_345L + 6L * 60 * 60_000L)
        assertEquals(-1, expired.dexPaid)
        assertEquals(0L, expired.paidAtMs)
    }
}
