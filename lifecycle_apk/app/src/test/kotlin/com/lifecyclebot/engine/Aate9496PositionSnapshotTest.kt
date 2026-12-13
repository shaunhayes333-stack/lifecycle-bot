package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class Aate9496PositionSnapshotTest {
    @Test fun pollingAndContentChanges() {
        var reads = 0
        val cache = PositionSnapshot9496 {
            reads++
            if (it == "broken") error("decode failure")
            mapOf("id" to it)
        }
        val first = cache.read("Aa")
        repeat(1000) { assertSame(first, cache.read(String(charArrayOf('A','a')))) }
        assertEquals(1, reads)
        assertEquals("Aa".hashCode(), "BB".hashCode())
        assertEquals("BB", cache.read("BB")["id"])
        repeat(2) {
            try { cache.read("broken"); fail("must never return a prior holding") } catch (_: IllegalStateException) {}
        }
        assertTrue(cache.read(null).isEmpty())
        assertEquals("BB", cache.read("BB")["id"])
        assertEquals(5, reads)
        assertEquals("Aa", first["id"])
    }

    @Test fun writersCannotChangeAnEarlierView() {
        val map = mutableMapOf("mint" to 1)
        val cache = PositionSnapshot9496 { map }
        val first = cache.read("one")
        map["mint"] = 2
        assertEquals(1, first["mint"])
        try { (first as MutableMap)["mint"] = 3; fail("writable") } catch (_: UnsupportedOperationException) {}
        assertEquals(2, cache.read("two")["mint"])
    }

    @Test fun slowOlderDecodeCannotAnswerTheNextRead() {
        val started = CountDownLatch(1)
        val go = CountDownLatch(1)
        val cache = PositionSnapshot9496 {
            if (it == "old") { started.countDown(); check(go.await(5, TimeUnit.SECONDS)) }
            mapOf("id" to it)
        }
        val slow = FutureTask { cache.read("old") }
        Thread(slow).start()
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertEquals("new", cache.read("new")["id"])
        } finally { go.countDown() }
        assertEquals("old", slow.get(5, TimeUnit.SECONDS)["id"])
        assertEquals("new", cache.read("new")["id"])
    }
}
