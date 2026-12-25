package com.lifecyclebot.engine

import com.lifecyclebot.util.SharedClock9730
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** V5.0.9730 — background timers share one clock and behave as the single-thread schedulers they replace. */
class Aate9730SharedClockTest {
    @Test fun `a lane runs one task at a time in the order given, under its own name and priority`() {
        val lane = SharedClock9730.lane("lane-order", Thread.MIN_PRIORITY)
        val order = Collections.synchronizedList(ArrayList<Int>())
        val inside = AtomicInteger(); val most = AtomicInteger(); val done = CountDownLatch(200)
        var name = ""; var priority = 0
        repeat(200) { n ->
            lane.execute {
                most.accumulateAndGet(inside.incrementAndGet()) { a, b -> maxOf(a, b) }
                order += n
                name = Thread.currentThread().name; priority = Thread.currentThread().priority
                inside.decrementAndGet()
                done.countDown()
            }
        }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals((0 until 200).toList(), order.toList())
        assertEquals(1, most.get())
        assertEquals("lane-order", name)
        assertEquals(Thread.MIN_PRIORITY, priority)
    }

    @Test fun `a blocked lane delays no other lane and a failing task does not end its lane`() {
        val slow = SharedClock9730.lane("lane-slow"); val quick = SharedClock9730.lane("lane-quick")
        val hold = CountDownLatch(1); val ran = CountDownLatch(1)
        slow.execute { hold.await(10, TimeUnit.SECONDS) }
        quick.execute { throw IllegalStateException("a task") }
        quick.schedule({ ran.countDown() }, 20, TimeUnit.MILLISECONDS)
        assertTrue(ran.await(3, TimeUnit.SECONDS))
        hold.countDown()
        assertEquals(7, quick.submit(Callable { 7 }).get(3, TimeUnit.SECONDS))
    }

    @Test fun `a repeating task repeats, stops when cancelled and stops when it throws`() {
        val lane = SharedClock9730.lane("lane-repeat")
        val three = CountDownLatch(3); val runs = AtomicInteger()
        val f = lane.scheduleWithFixedDelay({ runs.incrementAndGet(); three.countDown() }, 0, 10, TimeUnit.MILLISECONDS)
        assertTrue(three.await(3, TimeUnit.SECONDS))
        assertTrue(f.cancel(false))
        lane.submit(Callable { 1 }).get(3, TimeUnit.SECONDS)
        val after = runs.get()
        Thread.sleep(80)
        assertEquals(after, runs.get())

        val thrown = AtomicInteger()
        lane.scheduleAtFixedRate({ thrown.incrementAndGet(); throw IllegalStateException("once") }, 0, 5, TimeUnit.MILLISECONDS)
        Thread.sleep(80)
        assertEquals(1, thrown.get())
    }

    @Test fun `a cancelled one-shot never runs and a closed lane refuses work`() {
        val lane = SharedClock9730.lane("lane-cancel")
        val ran = AtomicInteger()
        assertTrue(lane.schedule({ ran.incrementAndGet() }, 60, TimeUnit.MILLISECONDS).cancel(false))
        lane.schedule({ ran.incrementAndGet() }, 60, TimeUnit.MILLISECONDS)
        lane.shutdownNow()
        assertTrue(lane.awaitTermination(1, TimeUnit.SECONDS))
        Thread.sleep(120)
        assertEquals(0, ran.get())
        assertFalse(try { lane.execute { }; true } catch (_: RejectedExecutionException) { false })
    }

    @Test fun `a cancelled task leaves the clock's queue at once`() {
        val lane = SharedClock9730.lane("lane-queue")
        assertTrue(SharedClock9730.dropsCancelled(lane))
        val before = SharedClock9730.waitingCount()
        val due = (0 until 500).map { lane.schedule({ }, 10, TimeUnit.MINUTES) }
        assertTrue(SharedClock9730.waitingCount() >= before + 400)
        due.forEach { it.cancel(false) }
        assertTrue(SharedClock9730.waitingCount() < before + 100)
    }

    @Test fun `forty idle timers hold no thread each`() {
        val fired = CountDownLatch(40)
        repeat(40) { n -> SharedClock9730.lane("lane-many-$n").scheduleWithFixedDelay({ fired.countDown() }, n * 3L, 60_000, TimeUnit.MILLISECONDS) }
        assertTrue(fired.await(5, TimeUnit.SECONDS))
        assertTrue("workers=${SharedClock9730.workerCount()}", SharedClock9730.workerCount() < 20)
        assertEquals(0, Thread.getAllStackTraces().keys.count { it.name.startsWith("lane-many-") && it.state == Thread.State.RUNNABLE })
    }
}
