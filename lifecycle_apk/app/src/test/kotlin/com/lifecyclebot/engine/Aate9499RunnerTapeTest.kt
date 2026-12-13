package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterBirthRequests9499
import com.lifecyclebot.engine.truth.HunterBirthRequests9499.Result
import com.lifecyclebot.engine.truth.RunnerTapeClock9499
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class Aate9499RunnerTapeTest {
    @Test fun unansweredLaunchTimeCanRetryWithoutBorrowingAnotherMintsSlot() {
        val b = HunterBirthRequests9499()
        assertEquals(Result.FIRST, b.claim("pumpA", 100L))
        assertEquals(Result.PACED, b.claim("pumpB", 2099L))
        assertEquals(Result.FIRST, b.claim("pumpB", 2100L))
        assertEquals(Result.WAIT, b.claim("pumpA", 60099L))
        assertEquals(Result.RETRY, b.claim("pumpA", 60100L))
        assertEquals(Result.PACED, b.claim("pumpC", 60100L))
        b.resolved("pumpA")
        b.resolved("pumpA")
        assertTrue(b.line().contains("waitingTracked=1 retries=1 recovered=1"))
    }

    @Test fun parallelPrintsCannotExceedTheGlobalRequestPace() {
        val b = HunterBirthRequests9499()
        val n = AtomicInteger()
        val gate = CountDownLatch(1)
        val workers = List(12) { i -> thread {
            gate.await()
            if (b.claim("mint$i", 1000L) == Result.FIRST) n.incrementAndGet()
        } }
        gate.countDown()
        workers.forEach { it.join() }
        assertEquals(1, n.get())
    }

    @Test fun lateTradeCanMoveTheLowWithoutErasingTheRunnerClose() {
        val bar = doubleArrayOf(0.0, 1.0, 1.0, 1.0, 1.0, 0.0, 0.0, 0.0, 0.0)
        val clock = RunnerTapeClock9499()
        clock.begin(2000L)
        clock.trade(bar, 2000L, 1.0, true, 0.5)
        clock.trade(bar, 9000L, 4.0, true, 0.75)
        clock.trade(bar, 4000L, 0.7, false, 0.25)
        clock.trade(bar, 1000L, 0.9, true, 1.0)
        assertArrayEquals(doubleArrayOf(0.0, 0.9, 4.0, 0.7, 4.0, 3.0, 1.0, 2.25, 0.25), bar, 0.0)
    }

    @Test fun staleHighCannotManufactureARunnerAndRestartCannotRewriteTheOpen() {
        val bar = doubleArrayOf(0.0, 1.0, 1.5, 0.9, 1.1, 3.0, 2.0, 0.5, 0.1)
        val clock = RunnerTapeClock9499()
        clock.restore(8500L)
        clock.trade(bar, 1200L, 6.0, true, 2.0)
        assertEquals(1.0, bar[1], 0.0)
        assertEquals(6.0, bar[2], 0.0)
        assertEquals(1.1, bar[4], 0.0)
        clock.trade(bar, 9100L, 1.2, true, 2.0)
        assertEquals(1.2, bar[4], 0.0)
    }
}
