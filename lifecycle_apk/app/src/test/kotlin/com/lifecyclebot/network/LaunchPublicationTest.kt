package com.lifecyclebot.network

import com.lifecyclebot.engine.truth.HeardClock9075
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class LaunchPublicationTest {
    private val launches = LaunchTraded9726
    private val clock = HeardClock9075
    private val now = 1_700_000_000_000L
    private val mint = "A".repeat(40)
    @Before fun before() { launches.resetForTest(); clock.resetForTest9075() }
    @After fun after() { launches.resetForTest(); clock.resetForTest9075() }

    // Block a single empty map bin. This holds the launch just before it publishes the wait.
    private fun overlap(action: () -> Unit) {
        val field = launches.javaClass.getDeclaredField("waiting").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val waiting = field.get(launches) as ConcurrentHashMap<String, Long>
        val publish = FutureTask { launches.launched(mint, false, now) }
        val finish = FutureTask { action() }
        val writer = Thread(publish)
        val reader = Thread(finish)
        fun awaitBlockOrEnd(t: Thread) {
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (t.isAlive && t.state != Thread.State.BLOCKED && System.nanoTime() < until) Thread.yield()
            assertTrue(t.state == Thread.State.BLOCKED || !t.isAlive)
        }
        waiting.compute(mint) { _, _ ->
            writer.start()
            awaitBlockOrEnd(writer)
            reader.start()
            awaitBlockOrEnd(reader)
            null
        }
        publish.get(3, TimeUnit.SECONDS)
        finish.get(3, TimeUnit.SECONDS)
    }

    @Test fun firstTradeCannotBeLostWhileTheWaitIsBeingPublished() {
        clock.heard9075(mint, now, "CREATE")
        overlap { launches.traded(mint, now + 1L) }
        launches.launched(mint, false, now + 2L)
        assertFalse(launches.line(), launches.untraded(mint, now + 3L))
        assertTrue(launches.line(), launches.line().contains("tradedLater=1"))
        var calls = 0
        clock.nudge9079 = { calls++; it.finish9321(false) }
        clock.sweep9075(now + 1_100L)
        assertEquals(1, calls)
        assertEquals(8_900L, clock.strictBudgetRemaining9642(mint, now + 1_100L))
    }

    @Test fun quietStreamAndOtherMintsStayIndependent() {
        launches.launched(mint, false, now)
        assertFalse(launches.untraded(mint, now))
        launches.traded("other", now)
        assertTrue(launches.untraded(mint, now + 10_000L))
        assertFalse(launches.untraded(mint, now + 10_001L))
        launches.expired(mint)
        assertEquals("untradedLaunches9726{waiting=0 tradedLater=0 neverTraded=1}", launches.line())
    }

    @Test fun resettingClockFixturesDoesNotCarryABanCountIntoAnotherRun() {
        clock.heard9075(mint, now, "CREATE")
        clock.banned9726(mint, now + 1)
        assertTrue(clock.line9075(now+2).contains("mayhemClosed9726=1"))
        clock.resetForTest9075()
        assertTrue(clock.line9075(now+3).contains("mayhemClosed9726=0"))
    }
}
