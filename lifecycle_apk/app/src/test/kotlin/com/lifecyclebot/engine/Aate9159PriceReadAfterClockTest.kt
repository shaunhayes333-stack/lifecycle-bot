package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.PriceAge8549
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9159 — a price the admission reads now, observed after its cycle's clock (a chain ping that just landed), is 0 s old,
 * not unknown: 1 Dec 20:57 every olderOrUnknown decision was unknown and seenAfterClock9019 was 0 of 10,413.
 */
class Aate9159PriceReadAfterClockTest {
    private fun obs(v: Double, at: Long, a: String = "mint9159") = ObservedPriceIdentity8871.Observation(a, v, at)

    @Test fun aChainPriceLandedAfterTheClockIsFresh() {
        val clock = 200_000L
        // the chain read landed 4 s after the cycle read its clock
        val at = ObservedPriceIdentity8871.observedAtLiveRead9159(obs(1.0, 204_000L), clock)
        assertEquals(204_000L, at)
        assertEquals(0L, PriceAge8549.ageMs9019(at, clock))
        assertFalse("not stale on the hot 15 s bar", CandidateAdmission8136.priceStale8136(PriceAge8549.ageMs9019(at, clock), hotLaunch = true, live = true))
        // the frozen-snapshot rule is unchanged: the same price is undated there
        assertEquals(0L, ObservedPriceIdentity8871.observedAt(obs(1.0, 204_000L), clock))
        assertTrue("so it was PRICE_STALE before", CandidateAdmission8136.priceStale8136(PriceAge8549.ageMs9019(0L, clock), hotLaunch = false, live = true))
    }

    @Test fun theIdentityRuleStillHolds() {
        val clock = 200_000L
        assertEquals("an old price stays old", 150_000L, ObservedPriceIdentity8871.observedAtLiveRead9159(obs(1.0, 150_000L), clock))
        assertEquals("a different value cannot retime it", 150_000L,
            ObservedPriceIdentity8871.observedAtLiveRead9159(obs(1.0, 150_000L), clock, obs(2.0, 203_000L)))
        assertEquals("another asset cannot retime it", 150_000L,
            ObservedPriceIdentity8871.observedAtLiveRead9159(obs(1.0, 150_000L), clock, obs(1.0, 203_000L, "other")))
        assertEquals("the same asset and value can", 203_000L,
            ObservedPriceIdentity8871.observedAtLiveRead9159(obs(1.0, 150_000L), clock, obs(1.0, 203_000L)))
        assertEquals("not a credible time beyond 60 s ahead", 0L,
            ObservedPriceIdentity8871.observedAtLiveRead9159(obs(1.0, clock + PriceAge8549.AHEAD_MAX_MS_9019 + 1L), clock))
        assertEquals(0L, ObservedPriceIdentity8871.observedAtLiveRead9159(obs(0.0, 199_000L), clock))
        assertEquals(0L, ObservedPriceIdentity8871.observedAtLiveRead9159(obs(1.0, 0L), clock))
    }

    @Test fun theAheadLimitIsPriceAgesOwn() {
        assertEquals(PriceAge8549.AHEAD_MAX_MS_9019, ObservedPriceIdentity8871.AHEAD_MAX_MS_9159)
    }

    @Test fun theAdmissionUsesTheLiveReadRule() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(src.contains("val observedAt = com.lifecyclebot.engine.ObservedPriceIdentity8871.observedAtLiveRead9159("))
        assertTrue(src.contains("PriceAge8549.ageMs9019(inputTime9067, nowMs) in 0L..5_000L"))
        val cortex = File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText()
        assertFalse("the Cortex frozen reads keep the frozen rule", cortex.contains("observedAtLiveRead9159"))
    }
}
