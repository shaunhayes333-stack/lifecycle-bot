package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SellLane9511
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * 14 Dec 20:45 Brisbane (5.0.9510): CHROME (EoyU9N) armed its profit floor at +14.75 % (mark 20:45:07.767 - 10 s), its
 * floor sale decided at mark 1797245107211 (-7.04 %), the executor reserved it at 1797245110294 and it landed at
 * 1797245112313 for -22.87 %. The report's leg read decided->call 0.0 s because the sale carried no decision time.
 * These tests check the decision clock and that a live exit sale starts while the shared IO pool is full. They do not
 * claim a different fill price.
 */
class Aate9511DecisionToLandingTest {
    private val chromeReason = "COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_1797245107211_5"
    private val chromeDecided = 1797245107211L
    private val chromeReserved = 1797245110294L
    private val chromeLanded = 1797245112313L

    @Test
    fun chromeFloorSaleCarriesItsOwnDecision() {
        val offeredAt = chromeDecided + 80L
        assertEquals(chromeDecided, SellLane9511.decidedAt9511(chromeReason, offeredAt))
        // Measured from the decision, the reported 0.0 s decided->call is 3.08 s and decision -> landing is 5.1 s.
        assertEquals(3_083L, chromeReserved - SellLane9511.decidedAt9511(chromeReason, offeredAt))
        assertEquals(5_102L, chromeLanded - SellLane9511.decidedAt9511(chromeReason, offeredAt))
        assertTrue(chromeLanded - SellLane9511.decidedAt9511(chromeReason, offeredAt) > 5_000L)
    }

    @Test
    fun otherExitsDecideWhenOffered() {
        val now = 1797245109952L
        assertEquals(now, SellLane9511.decidedAt9511("COINEXIT_9452_HARD_STOP_R15_-16PCT", now))
        assertEquals(now, SellLane9511.decidedAt9511("MODE_EXIT_STOP_7744_GRADUATION_POST_GRAD", now))
        // A floor trigger older than a minute, or one from the future, is not this sale's decision.
        assertEquals(now, SellLane9511.decidedAt9511(SellLane9511.PROFIT_FLOOR_PREFIX_9511 + (now - 61_000L) + "_5", now))
        assertEquals(now, SellLane9511.decidedAt9511(SellLane9511.PROFIT_FLOOR_PREFIX_9511 + (now + 1L) + "_5", now))
        assertEquals(now, SellLane9511.decidedAt9511(SellLane9511.PROFIT_FLOOR_PREFIX_9511 + "x_5", now))
    }

    @Test
    fun liveSaleStartsWhileTheSharedIoPoolIsFull() {
        val scope = CoroutineScope(SupervisorJob())
        val lane = SellLane9511(name = "AATE-LiveSell-9511-test")
        val release = CountDownLatch(1)
        val busy = CountDownLatch(64)
        try {
            // Fill every Dispatchers.IO thread with blocking work, as wedged provider reads do.
            repeat(256) { scope.launch(Dispatchers.IO) { busy.countDown(); release.await(20, TimeUnit.SECONDS) } }
            assertTrue(busy.await(5, TimeUnit.SECONDS))
            val ioStarted = CountDownLatch(1)
            scope.launch(Dispatchers.IO) { ioStarted.countDown() }
            val laneStarted = CountDownLatch(1)
            val stamped = AtomicLong()
            lane.launch(scope, chromeReason, chromeDecided + 80L, { stamped.set(it) }, {}) { laneStarted.countDown(); true }
            assertTrue("the lane sale starts at once", laneStarted.await(1, TimeUnit.SECONDS))
            assertFalse("the old IO launch is still queued", ioStarted.await(300, TimeUnit.MILLISECONDS))
            assertEquals(chromeDecided, stamped.get())
            release.countDown()
            assertTrue(ioStarted.await(5, TimeUnit.SECONDS))
        } finally {
            release.countDown()
            scope.cancel()
            lane.close9511()
        }
    }

    @Test
    fun aSaleNotAppliedWithdrawsItsDecision() {
        val scope = CoroutineScope(SupervisorJob())
        val lane = SellLane9511(name = "AATE-LiveSell-9511-test")
        try {
            val withdrawn = CountDownLatch(1)
            val kept = CountDownLatch(1)
            lane.launch(scope, "COINEXIT_9452_HARD_STOP_R15_-23PCT", 1L, {}, { withdrawn.countDown() }) { false }
            lane.launch(scope, chromeReason, chromeDecided, {}, { kept.countDown() }) { true }
            assertTrue(withdrawn.await(2, TimeUnit.SECONDS))
            assertFalse(kept.await(300, TimeUnit.MILLISECONDS))
            assertTrue(lane.statusLine9511().contains("launched=2 started=2 notApplied=1"))
        } finally {
            scope.cancel()
            lane.close9511()
        }
    }

    @Test
    fun quantiles() {
        assertEquals(null, SellLane9511.quantile9511(emptyList(), 0.5))
        assertEquals(3L, SellLane9511.quantile9511(listOf(5L, 1L, 3L), 0.5))
        assertEquals(5L, SellLane9511.quantile9511(listOf(5L, 1L, 3L), 0.9))
    }
}
