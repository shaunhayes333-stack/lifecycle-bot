package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PriceAge8549
import org.junit.Assert.*
import org.junit.Test

class Aate9320PriceClockTest {
    private val now = 1_796_581_725_599L

    @Test fun knownFetchClockIsPreservedForFreshAndOldQuotes() {
        for (age in listOf(0L, 5_000L, 45_000L, 135_000L, 660_000L, 86_400_000L)) {
            val observed = PriceAge8549.pairEvidenceAt8549(now, age)
            assertEquals(now - age, observed)
            assertEquals(age, PriceAge8549.ageMs9019(observed, now))
        }
    }

    @Test fun unknownCacheAgeCannotCreateAFreshCanonicalObservation() {
        val observed = PriceAge8549.pairEvidenceAt8549(now, Long.MAX_VALUE)
        assertEquals(0L, observed)
        assertEquals(Long.MAX_VALUE, PriceAge8549.ageMs9019(observed, now))
    }

    @Test fun negativeCacheAgeCannotCreateAFreshCanonicalObservation() {
        assertEquals(0L, PriceAge8549.pairEvidenceAt8549(now, -1L))
        assertEquals(0L, PriceAge8549.pairEvidenceAt8549(now, Long.MIN_VALUE))
    }

    @Test fun impossibleClockDifferenceStaysUndatedWithoutOverflow() {
        assertEquals(0L, PriceAge8549.pairEvidenceAt8549(now, now + 1L))
        assertEquals(0L, PriceAge8549.pairEvidenceAt8549(0L, 0L))
        assertEquals(0L, PriceAge8549.pairEvidenceAt8549(-1L, 0L))
    }

    @Test fun aKnownOldPriceRemainsStaleUnderTheExistingPolicy() {
        val observed = PriceAge8549.pairEvidenceAt8549(now, 660_000L)
        val age = PriceAge8549.ageMs9019(observed, now)
        assertTrue(age > PriceAge8549.LIVE_STALE_MS_8549)
        assertTrue(age > PriceAge8549.LIVE_HOT_STALE_MS_8549)
    }
}
