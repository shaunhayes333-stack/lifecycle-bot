package com.lifecyclebot.engine.truth

import org.junit.Assert.*
import org.junit.Test

class ReceiptRetryCacheTest {
    @Test fun evictionAllowsRecheckAndDoesNotDeclareSuccess() {
        val cache = ReceiptRetryCache()
        for (id in 1L..10000L) cache.defer(id, 0) { 100L }
        assertEquals(512, cache.size())
        assertTrue(cache.ready(1, 1))
        assertFalse(cache.ready(10000, 99))
        assertTrue(cache.ready(10000, 100))
    }

    @Test fun eachRowBacksOffIndependentlyAndResets() {
        val cache = ReceiptRetryCache(2)
        cache.defer(2, 0) { 10L }
        repeat(6) { cache.defer(1, 0) { it * 10L } }
        assertTrue(cache.ready(2, 10))
        assertFalse(cache.ready(1, 39))
        assertTrue(cache.ready(1, 40))
        cache.forget(1)
        assertTrue(cache.ready(1, 1))
        cache.clear()
        assertEquals(0, cache.size())
    }
}
