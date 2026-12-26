package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.SellExecutionLocks
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class SellOwnershipClockTest {
    @Test fun repeatedCleanupCannotRemoveSuccessorOnSameTickOrClockRollback() {
        var now = 100_000L
        val book = SellExecutionLocks.Ownership { now }
        val mint = "ExactMint"
        repeat(1000) {
            assertTrue(book.tryAcquire(mint))
            val old = book.workerStamp(mint)!!
            assertTrue(book.releaseOwned7835(mint, old))
            if (it % 2 == 1) now--
            assertTrue(book.tryAcquire(mint))
            val stop = book.workerStamp(mint)!!
            assertNotEquals(old, stop)
            assertFalse(book.releaseOwned7835(mint, old))
            assertTrue(book.isLocked(mint))
            assertFalse(book.tryAcquire(mint))
            assertEquals(0L, book.ageMs(mint))
            assertTrue(book.releaseOwned7835(mint, stop))
        }
        assertEquals(0, book.heldCount())
    }

    @Test fun expiryUsesActualTimeRegardlessOfStampTraffic() {
        var now = 20_000L
        val book = SellExecutionLocks.Ownership { now }
        repeat(100) { assertTrue(book.tryAcquire("m")); book.release("m") }
        assertTrue(book.tryAcquire("m"))
        val old = book.workerStamp("m")!!
        now += SellExecutionLocks.DEFAULT_TTL_MS - 1
        assertFalse(book.tryAcquire("m"))
        assertEquals(59999L, book.ageMs("m"))
        now++
        assertTrue(book.tryAcquire("m"))
        assertFalse(book.releaseOwned7835("m", old))
        assertTrue(book.isLocked("m"))
        assertEquals(0L, book.forceRelease("m"))
        assertNull(book.ageMs("m"))
    }

    @Test fun reacquisitionCannotLendItsTokenToAnEarlierWorker() {
        val book = SellExecutionLocks.Ownership { 100L }
        val pool = Executors.newSingleThreadExecutor()
        try {
            assertTrue(book.tryAcquire("mint"))
            val old = book.workerStamp("mint")!!
            val next = pool.submit<Long> {
                book.forceRelease("mint")
                check(book.tryAcquire("mint"))
                book.workerStamp("mint")!!
            }.get(5, TimeUnit.SECONDS)
            assertNull(book.workerStamp("mint"))
            assertFalse(book.releaseOwned7835("mint", old))
            assertEquals(next, book.acquiredAtMs("mint"))
            assertTrue(book.releaseOwned7835("mint", next))
        } finally { pool.shutdownNow() }
    }
}
