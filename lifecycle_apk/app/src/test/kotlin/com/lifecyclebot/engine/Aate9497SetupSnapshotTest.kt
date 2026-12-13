package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SetupSnapshot9497
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9497SetupSnapshotTest {
    @Test fun repeatedAdmitsKeepExactHistoryAndNewestPendingEvenOnLateCommit() {
        val cache = SetupSnapshot9497()
        val row = doubleArrayOf(1797176125401.0,-4.234)
        val books = mapOf("X|\"a" to listOf(row))
        cache.freeze(books, mapOf("a" to "X|x|1"))()
        val first = cache.latest.get()!!
        repeat(100) { cache.freeze(books, mapOf("b" to "X|y|$it"))() }
        assertFalse(cache.latest.compareAndSet(first, null))
        assertEquals(1L, cache.rebuilds)
        val last = JSONObject(cache.latest.get()!!)
        assertEquals("X|y|99",last.getJSONObject("pending").getString("b"))
        assertFalse(last.getJSONObject("pending").has("a"))
        assertEquals(-4.234,last.getJSONObject("books").getJSONArray("X|\"a").getJSONArray(0).getDouble(1),0.0)
        row[1] = 27.5
        cache.invalidate()
        cache.freeze(books, emptyMap())()
        assertEquals(2L,cache.rebuilds)
        val next = cache.latest.get()!!
        assertEquals(27.5,JSONObject(next).getJSONObject("books").getJSONArray("X|\"a").getJSONArray(0).getDouble(1),0.0)
        assertTrue(cache.latest.compareAndSet(next,null))
    }

    @Test fun slowEncoderCannotRestoreAnAlreadyDrainedOldAdmission() {
        val cache = SetupSnapshot9497()
        val rows = mutableMapOf("mint" to "A")
        val old = cache.freeze(emptyMap(), rows)
        rows["mint"] = "B"
        val current = cache.freeze(emptyMap(), rows)
        rows.clear()
        current()
        val saved = cache.latest.getAndSet(null)!!
        assertEquals("B",JSONObject(saved).getJSONObject("pending").getString("mint"))
        old()
        assertNull(cache.latest.get())
    }

    @Test fun invalidHistoryCannotReplaceLastCompleteImage() {
        val cache = SetupSnapshot9497()
        cache.freeze(emptyMap(),emptyMap())()
        val first = cache.latest.get()
        cache.invalidate()
        try {
            cache.freeze(mapOf("a" to listOf(doubleArrayOf(1.0,Double.NaN))),emptyMap())()
            fail("invalid history was accepted")
        } catch (_: IllegalArgumentException) { }
        assertSame(first,cache.latest.get())
    }
}
