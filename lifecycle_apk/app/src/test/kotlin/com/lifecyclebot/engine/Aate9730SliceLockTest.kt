package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.CloseLease
import com.lifecyclebot.engine.sell.SellExecutionLocks
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9730 — a partial sale hands the coin over to the stop behind it. */
class Aate9730SliceLockTest {
    private val mint = "SliceLock9730Mint"

    @After fun clean() {
        SellExecutionLocks.release(mint)
        CloseLease.release(mint, "TEST")
    }

    @Test fun `a slice frees its own lock and never the lock of the sale that followed it`() {
        assertTrue(SellExecutionLocks.tryAcquire(mint))
        val slice = SellExecutionLocks.acquiredAtMs(mint)
        assertNotNull(slice)
        assertTrue(SellExecutionLocks.releaseSlice9730(mint, slice))
        assertFalse(SellExecutionLocks.isLocked(mint))

        Thread.sleep(3)
        assertTrue("the stop takes the lock", SellExecutionLocks.tryAcquire(mint))
        assertFalse("the finished slice does not free it", SellExecutionLocks.releaseSlice9730(mint, slice))
        assertTrue(SellExecutionLocks.isLocked(mint))
        assertFalse(SellExecutionLocks.releaseSlice9730(mint, null))
        assertTrue(SellExecutionLocks.isLocked(mint))
    }

    @Test fun `an unsigned slice stands aside for a stop and for nothing else`() {
        assertFalse("no sale waits", SellExecutionLocks.sliceYieldsToStop9730(mint, "profit_lock_2.0x"))
        SellExecutionLocks.noteSale9730(mint, CloseLease.acquire(mint, "X", "TAKE_PROFIT")!!)
        assertFalse("a take-profit is not a stop", SellExecutionLocks.sliceYieldsToStop9730(mint, "profit_lock_2.0x"))
        CloseLease.release(mint, "TEST")
        assertFalse("the sale has ended", SellExecutionLocks.sliceYieldsToStop9730(mint, "profit_lock_2.0x"))
        SellExecutionLocks.noteSale9730(mint, CloseLease.acquire(mint, "X", "RAPID_CATASTROPHE_STOP")!!)
        assertTrue(SellExecutionLocks.sliceYieldsToStop9730(mint, "profit_lock_2.0x"))
        assertFalse("a stop's own slice goes on", SellExecutionLocks.sliceYieldsToStop9730(mint, "RAPID_CATASTROPHE_STOP"))
    }

    @Test fun `both slice paths free the lock in a finally and ask for a waiting stop before they sign`() {
        val src = listOf("src/main/kotlin", "app/src/main/kotlin").map { File("$it/com/lifecyclebot/engine/Executor.kt") }
            .first { it.isFile }.readText()
        for (door in listOf("private fun executeProfitLockSell(", "private fun requestPartialSellWithDelivery8527(")) {
            val body = src.substring(src.indexOf(door)).let { it.substring(0, it.indexOf("\n    }\n")) }
            val locked = body.substring(body.indexOf("SellExecutionLocks.tryAcquire("))
            assertEquals(door, 1, Regex("""\} finally \{ [^\n]*releaseSlice9730\(ts\.mint, """).findAll(locked).count())
            assertFalse("$door frees a lock it may not own", locked.contains("SellExecutionLocks.release(ts.mint)"))
            val send = locked.indexOf("sellSend8085(")
            val yields = locked.lastIndexOf("sliceYieldsToStop9730(", send)
            assertTrue(door, yields in 0 until send)
        }
        val lease = src.indexOf("CloseLease.acquireForLot(ts.mint")
        assertEquals("the one place a sale takes its lease", lease, src.lastIndexOf("CloseLease.acquireForLot(ts.mint"))
        assertTrue("and it hands that lease to the lock", src.indexOf("SellExecutionLocks.noteSale9730(ts.mint, lease)", lease) - lease in 1..900)
    }
}
