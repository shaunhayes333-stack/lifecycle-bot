package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.CortexEntrySeal8395
import com.lifecyclebot.engine.cortex.CortexCandidateReadHandoff9865
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Aate9865CandidateHandoffTest {
    data class Read(val label: String, val at: Long)
    private val k = "mint|PAPER|MOONSHOT"
    @Test fun eitherPublicationOrderPreservesExactRead() {
        val seals = CortexEntrySeal8395<Read>()
        val h = CortexCandidateReadHandoff9865(seals, Read::at)
        val a = Read("A", 10_000)
        h.record(k, 1, a, 10_000)
        assertTrue(h.publish(k, 1, 10_001).hasRead)
        assertEquals(a, seals.resolve(k, 1).read)
        assertFalse(h.publish(k, 2, 10_001).hasRead)
        assertEquals(CortexCandidateReadHandoff9865.Arrival.FILLED, h.record(k, 2, Read("B", 10_002), 10_002))
        assertEquals("B", seals.resolve(k, 2).read?.label)
        assertEquals(a, seals.resolve(k, 1).read)
    }
    @Test fun concurrentPublishAndCompleteCannotStrandRead() {
        val pool = Executors.newFixedThreadPool(2)
        try {
            repeat(300) { i ->
                val seals = CortexEntrySeal8395<Read>()
                val h = CortexCandidateReadHandoff9865(seals, Read::at)
                val barrier = CyclicBarrier(2)
                val a = Read("exact-$i", 10_000)
                val x = pool.submit { barrier.await(); h.record(k, 1, a, 10_001) }
                val y = pool.submit { barrier.await(); h.publish(k, 1, 10_001) }
                x.get(2, TimeUnit.SECONDS); y.get(2, TimeUnit.SECONDS)
                assertEquals(a, seals.resolve(k, 1).read)
            }
        } finally { pool.shutdownNow() }
    }
    @Test fun neverBorrowsOtherVersionOrMode() {
        val s = CortexEntrySeal8395<Read>()
        val h = CortexCandidateReadHandoff9865(s, Read::at)
        h.record(k, 1, Read("A", 10_000), 10_000)
        h.publish(k, 2, 10_001)
        h.publish("mint|LIVE|MOONSHOT", 1, 10_001)
        assertNull(s.resolve(k, 2).read)
        assertNull(s.resolve("mint|LIVE|MOONSHOT", 1).read)
        h.publish(k, 1, 10_001)
        assertEquals("A", s.resolve(k, 1).read?.label)
    }
    @Test fun staleOrLateReadIsNotASeal() {
        val s = CortexEntrySeal8395<Read>()
        val h = CortexCandidateReadHandoff9865(s, Read::at)
        h.record(k, 1, Read("stale", 1), 1)
        assertFalse(h.publish(k, 1, 40_000).hasRead)
        assertEquals(CortexCandidateReadHandoff9865.Arrival.TOO_LATE, h.record(k, 1, Read("late", 46_000), 46_000))
        assertNull(s.resolve(k, 1).read)
        assertFalse(h.publish(k, 2, 40_000, Read("future", 41_000)).hasRead)
    }
    @Test fun boundedStagingAndFirstReadWins() {
        val s = CortexEntrySeal8395<Read>()
        val h = CortexCandidateReadHandoff9865(s, Read::at, cap=4)
        repeat(5) { h.record(k, it+1L, Read("first-$it", 10_000), 10_000) }
        assertEquals(4, h.stagedCountForTest9865())
        h.record(k, 5, Read("replacement", 10_001), 10_001)
        h.publish(k, 5, 10_002)
        assertEquals("first-4", s.resolve(k, 5).read?.label)
    }
}
