package com.lifecyclebot.v3.arb

import com.lifecyclebot.v3.scanner.SourceType
import com.lifecyclebot.v3.scoring.sourceScoreWithTiming
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AateSourceTimingFreshnessTest {
    private val registry = SourceTimingRegistry
    private val now = System.currentTimeMillis()
    private val mint = "timingA"
    private val other = "timingB"
    private val expired = now - 31 * 60_000L

    @Before @After fun reset() = registry.clear()

    private fun observation(source: String, at: Long, price: Double = 1.0, id: String = mint) =
        SourceSeenRecord(id, source, at, price, 3000.0, null)

    // Simulate records aging in place below the cleanup cap, without sleeping or
    // relying on the write path to admit an already expired observation.
    @Suppress("UNCHECKED_CAST")
    private fun seed(vararg entries: SourceSeenRecord) {
        val field = SourceTimingRegistry::class.java.getDeclaredField("firstSeen")
        field.isAccessible = true
        val cache = field.get(registry) as MutableMap<String, List<SourceSeenRecord>>
        cache[mint] = entries.toMutableList()
    }

    @Test fun expiredTrendingCannotPenalizeAnUnobservedSource() {
        seed(observation("DEX_TRENDING", expired))
        assertEquals(3, sourceScoreWithTiming(SourceType.DEX_TRENDING, mint).value)
        assertEquals(0, registry.getSourceCount(mint))
        assertTrue(registry.getRecords(mint).isEmpty())
        assertNull(registry.getFirstSeen(mint))
        assertNull(registry.getLatestSeen(mint))
        assertNull(registry.getPriceChangeSinceFirstSeen(mint, 2.0))
    }

    @Test fun expiredEarlySourceCannotConcealRealLateDiscovery() {
        seed(observation("PUMP_FUN_NEW", expired), observation("DEX_TRENDING", now - 5000L))
        assertEquals(-12, sourceScoreWithTiming(SourceType.DEX_TRENDING, mint).value)
        assertEquals("DEX_TRENDING", registry.getFirstSeen(mint)?.source)
        assertEquals(1, registry.getSourceCount(mint))
        assertNull(registry.getVenueLagMs(mint))
    }

    @Test fun expiredSourceCanBeObservedAgainAndFreshFirstPriceStaysFixed() {
        seed(observation("PUMP_FUN_NEW", expired))
        registry.record(observation("PUMP_FUN_NEW", now - 5000L, 2.0))
        registry.record(observation("PUMP_FUN_NEW", now - 4000L, 3.0))
        assertEquals(50.0, registry.getPriceChangeSinceFirstSeen(mint, 3.0)!!, 0.0)
        assertEquals(1, registry.getSourceCount(mint))
        assertEquals(8, sourceScoreWithTiming(SourceType.PUMP_FUN_NEW, mint).value)
    }

    @Test fun futureOrMissingTimeCannotClaimEarlyDiscovery() {
        registry.record(observation("PUMP_FUN_NEW", now + 120_000L))
        registry.record(observation("RAYDIUM_NEW_POOL", 0L))
        registry.record(observation("DEX_TRENDING", now - 2000L))
        assertEquals(1, registry.getSourceCount(mint))
        assertEquals(-15, registry.getSourceTimingPenalty(mint).first)
    }

    @Test fun currentEarlyLateAndMixedSourceRulesRemainMintLocal() {
        registry.record(observation("DEX_TRENDING", now - 80_000L))
        registry.record(observation("PUMP_FUN_NEW", now - 2000L, id = other))
        assertEquals(-15, registry.getSourceTimingPenalty(mint).first)
        assertEquals(0, registry.getSourceTimingPenalty(other).first)
        registry.record(observation("PUMP_FUN_NEW", now - 10_000L))
        assertEquals(70_000L, registry.getVenueLagMs(mint))
        assertEquals(-8, registry.getSourceTimingPenalty(mint).first)
        registry.cleanup()
        assertEquals(2, registry.getSourceCount(mint))
        assertEquals(1, registry.getSourceCount(other))
    }
}
