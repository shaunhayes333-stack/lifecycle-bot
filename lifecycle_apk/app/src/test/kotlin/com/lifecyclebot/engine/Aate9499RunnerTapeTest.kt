package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterBirthRequests9499
import com.lifecyclebot.engine.truth.HunterBirthRequests9499.Result
import com.lifecyclebot.engine.truth.RunnerTapeClock9499
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import com.lifecyclebot.network.*
import com.lifecyclebot.engine.truth.RunnerHunter9230

class Aate9499RunnerTapeTest {
    @Test fun namedQuoteCanBeReviewedWithoutModelAuthorityOrMayhem() {
        val q = QuoteTruth8952
        val h = RunnerHunter9230
        val now = 1798215300000L
        q.resetForTest8952(); PumpMints9105.resetForTest9105(); MayhemMark9726.resetForTest()
        try {
            // Real base / quote identities from APK 9736. Times and receipt injections are controlled, not fills.
            for ((mint, quote) in listOf(
                "HTZMw8Mc9eEPD3xVmqrWgpguoNEmRdAzFVmrZm6Qpump" to "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh",
                "HRgXGXuijXhtHZDcuv5mWLkD1tKxGfJ2fGFN5ApUPzts" to "SPCXxcqXj6e5dJDVNovHN8744zkbhM2bYudU45BimGb",
                "5b5prUum7FHfEhbsAkv2Y5SLxNu8xsg9p6PNhJ2kpump" to "pumpCmXqMfrsAkQ5r49WcJnRayYRqmXz6ae8H7H9Dfn")) {
                PumpMints9105.confirm9105(mint, "PROGRAM_CREATE", now)
                q.notePair9106(mint,quote)
                assertFalse(h.marketForReview(mint,true,now))
                q.noteQuoteMint9105(quote,mint,1.0,true,now)
                assertTrue(mint,h.marketForReview(mint,true,now))
                assertFalse(h.marketForReview(mint,true,now-1))
                assertFalse(h.marketForReview(mint,true,now+60001))
                assertFalse(h.marketForReview(mint,false,now))
                MayhemMark9726.note(mint,true,now)
                assertFalse(h.marketForReview(mint,true,now))
            }
            val noSuffix = "2bvMWLRWQonFQznxzUwgBHRiNooo2zrLZndtWzLiETCH"
            assertFalse(h.marketForReview(noSuffix,false,now))
            PumpMints9105.confirm9105(noSuffix,"PROGRAM_CREATE",now)
            assertTrue(h.marketForReview(noSuffix,false,now))
        } finally { q.resetForTest8952(); PumpMints9105.resetForTest9105(); MayhemMark9726.resetForTest() }
    }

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

    @Test fun freshConsecutiveBuyingSchedulesOneReviewWithoutMintingAPick() {
        val q = com.lifecyclebot.engine.truth.RunnerReview9499()
        val a = doubleArrayOf(0.0, 54.55, 80.26, 37.82, 74.16, 62.0, 27.0, 36.4, 19.9)
        val b = doubleArrayOf(10.0, 70.35, 118.4, 68.6, 110.94, 53.0, 22.0, 34.3, 25.4)
        val e = requireNotNull(q.signal("mint", 1000, a, b, 21000))
        assertEquals(21000L, e.close)
        assertFalse(q.claim(e, 20999))
        assertTrue(q.claim(e, 21000))
        assertFalse(q.claim(e, 23000))
        assertFalse(q.claim(e.copy(mint = "other"), 21999))
        assertTrue(q.claim(e.copy(mint = "other"), 22000))
        assertNull(q.signal("m", 1000, a, b, 26001))
        assertNull(q.signal("m", 1000, a, b.copyOf().apply { this[0] = 20.0 }, 31000))
        for ((i,v) in listOf(1 to 120.0, 4 to 80.26, 5 to 2.0, 6 to 54.0, 7 to 24.9, 8 to Double.NaN)) {
            assertNull(q.signal("mint", 1000, a, b.copyOf().apply { this[i] = v }, 21000))
        }
        val lateA = a.copyOf().apply { this[0] = 110.0 }
        val lateB = b.copyOf().apply { this[0] = 120.0 }
        assertNull(q.signal("m", 1000, lateA, lateB, 131000))
        assertTrue(q.report().contains("cycleStarts=0"))
    }
}
