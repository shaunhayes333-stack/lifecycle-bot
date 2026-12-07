package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9320CyclicPriceClockTest {
    @Test fun futureUnknownAndNegativeSourceClocksRemainUnobserved() {
        assertNull(CyclicEntryPolicy8527.observedPriceAgeMs9320(10_001L, 10_000L))
        assertNull(CyclicEntryPolicy8527.observedPriceAgeMs9320(Long.MAX_VALUE, 10_000L))
        assertNull(CyclicEntryPolicy8527.observedPriceAgeMs9320(0L, 10_000L))
        assertNull(CyclicEntryPolicy8527.observedPriceAgeMs9320(-1L, 10_000L))
    }

    @Test fun actualSourceAgeAndExistingFreshnessBoundaryArePreserved() {
        assertEquals(0L, CyclicEntryPolicy8527.observedPriceAgeMs9320(10_000L, 10_000L))
        assertEquals(90_000L, CyclicEntryPolicy8527.observedPriceAgeMs9320(10_000L, 100_000L))
        assertEquals(90_001L, CyclicEntryPolicy8527.observedPriceAgeMs9320(10_000L, 100_001L))
        assertEquals(Long.MAX_VALUE - 1L, CyclicEntryPolicy8527.observedPriceAgeMs9320(1L, Long.MAX_VALUE))
    }

    @Test fun nativeEntryRingEntryAndHeldExitUseTheSameObservedClock() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/CyclicTradeEngine.kt").readText()
        val native = source.substringAfter("fun evaluateCandidate7542(").substringBefore("private fun cold8527(")
        val price = source.substringAfter("private fun resolveCyclicPrice(").substringBefore("suspend fun tick(")
        assertTrue(native.contains("CyclicEntryPolicy8527.observedPriceAgeMs9320(ts.lastPriceUpdate,System.currentTimeMillis())"))
        assertTrue(native.contains("age==null||age>90_000L"))
        assertTrue(native.contains("CandidateMarkFresh8094.ensureFresh8094(ts)"))
        assertTrue(price.contains("CyclicEntryPolicy8527.observedPriceAgeMs9320(ts.lastPriceUpdate, now)"))
        assertTrue(price.contains("ageMs != null && ageMs <= 90_000L"))
        assertTrue(price.contains("requireFresh && !fresh && !held7059"))
        assertTrue(price.contains("HELD_MARK_STALE_REFRESH_ONLY_7245"))
        assertFalse(native.contains("coerceAtLeast(0L)"))
        assertFalse(price.substringBefore("val fresh").contains("coerceAtLeast(0L)"))
    }
}
