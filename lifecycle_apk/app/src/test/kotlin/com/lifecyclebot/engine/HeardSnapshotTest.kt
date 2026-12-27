package com.lifecyclebot.engine.truth

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class HeardSnapshotTest {
    @Test fun oneMintCannotAppearAsBothPendingAndDone() {
        val clock = HeardClock9075
        val t = 1700000000000L
        clock.resetForTest9075()
        try {
            val first = "a".repeat(40)
            val second = "b".repeat(40)
            clock.heard9075(first, t, "PRINT")
            clock.heard9075(second, t, "PRINT")
            clock.decided9075(first, t + 2000, t)
            val field = clock.javaClass.getDeclaredField("rings").apply { isAccessible = true }
            val ring = (field.get(clock) as Map<*, *>).getValueForTest("PRINT")
            val query = FutureTask { clock.acceptanceReport9075(t + 12000).line }
            val reader = Thread(query, "snapshot-test")
            synchronized(ring) {
                reader.start()
                val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                while (reader.state != Thread.State.BLOCKED && System.nanoTime() < until) Thread.yield()
                assertEquals(Thread.State.BLOCKED, reader.state)
                // Publish the second decision while the report is waiting to read the ring.
                clock.decided9075(second, t + 11000, t)
            }
            val row = query.get(3, TimeUnit.SECONDS)
            assertTrue(row, row.contains("ALL n=2 within5s=50%"))
            assertTrue(row, row.contains("heardUnder10s9508{n=2 within10s=50% passed=1 failed=1 lateDecided=1 never=0 waitingPast10s=0"))
        } finally { clock.resetForTest9075() }
    }
    private fun Map<*, *>.getValueForTest(name: String): Any = checkNotNull(this[name])
}
