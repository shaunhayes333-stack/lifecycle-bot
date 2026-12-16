package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FeatureKind8283
import com.lifecyclebot.engine.truth.FeatureRevision8283
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AateAuditFeatureRevisionOrderTest {
    @Test fun delayedPublishersNeverMoveTheObservedWatermarkBackward() {
        val mint = "AUDIT_FEATURE_SOURCE_TIME_" + System.nanoTime()
        val first = FeatureRevision8283.advance8283(mint, setOf(FeatureKind8283.PRICE), 12_000L)
        val second = FeatureRevision8283.advance8283(mint, setOf(FeatureKind8283.TAPE), 11_000L)
        assertTrue(second > first)
        assertEquals(12_000L, FeatureRevision8283.advancedAt8283(mint))
        assertEquals(first, FeatureRevision8283.kindRevision8283(mint, FeatureKind8283.PRICE))
        assertEquals(second, FeatureRevision8283.kindRevision8283(mint, FeatureKind8283.TAPE))
    }

    @Test fun concurrentWritersLeaveTheNewestPublishedRevisionInstalled() {
        val mint = "AUDIT_FEATURE_WRITE_ORDER_" + System.nanoTime()
        val pool = Executors.newFixedThreadPool(5)
        val start = CountDownLatch(1)
        try {
            val results = (0 until 5).map { worker ->
                pool.submit<Long> {
                    check(start.await(5, TimeUnit.SECONDS))
                    var latest = 0L
                    repeat(400) {
                        val kind = FeatureKind8283.values()[worker]
                        latest = maxOf(latest, FeatureRevision8283.advance8283(mint, setOf(kind), 12_000L + it))
                    }
                    latest
                }
            }
            start.countDown()
            val last = results.map { it.get(8, TimeUnit.SECONDS) }.maxOrNull()!!
            assertEquals(last, FeatureRevision8283.revision8283(mint))
            assertEquals(12_399L, FeatureRevision8283.advancedAt8283(mint))
        } finally {
            pool.shutdownNow()
        }
    }
}
