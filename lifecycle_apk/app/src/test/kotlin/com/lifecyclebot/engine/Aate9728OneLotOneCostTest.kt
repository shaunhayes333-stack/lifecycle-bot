package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AccountingIntegrity7948
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.EconomicEventSchema6464
import com.lifecyclebot.engine.truth.FastLaneRetry9054
import com.lifecyclebot.engine.truth.JsonRows9728
import com.lifecyclebot.util.IdleThreads9728
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.math.BigInteger
import java.util.concurrent.Semaphore
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** V5.0.9728 — a live lot has one cost; idle pools hold no threads; a repeat look needs news; a heap hold is counted once. */
class Aate9728OneLotOneCostTest {
    private val reset = { EconomicEventSchema6464.resetForTest(); CanonicalPositionAuthority6441.resetForTest() }
    @Before fun before() = reset()
    @After fun after() = reset()
    private val qty = BigInteger.valueOf(29_951_965_329L)

    private fun open(pid: String, cost: Double) = assertEquals(CanonicalPositionAuthority6441.MutateResult.APPLIED,
        CanonicalPositionAuthority6441.openPosition("open-$pid", pid, "Mint9728$pid", "T", "MOONSHOT", "run", cost, qty, 6, 0.0, false,
            modeOverride = "live", entryPriceUsd = 0.0001, entryPriceSource = "ONCHAIN_COST_8024"))
    private fun buy(pid: String, cost: Double, q: BigInteger = qty, key: String = "buy_live_tx_$pid") = assertTrue(
        EconomicEventSchema6464.recordBuy("live", pid, "Mint9728$pid", "T", key, cost, q, 0.0001, 0.000773, 6, 6, lane = "MOONSHOT"))
    private fun cost(pid: String) = CanonicalPositionAuthority6441.getPosition(pid)!!.entryCostSol

    /** The 8bYVQ sequence: the wallet's fee-inclusive cost stands in the lot, the signed receipt says what the swap paid. */
    @Test fun theLotsCostIsItsSignedBuysCostWhoeverWroteLast() {
        open("P1", 0.050917245); buy("P1", 0.050144228)
        assertTrue(CanonicalPositionAuthority6441.settleCostToReceipt9728("P1"))
        assertEquals(0.050144228, cost("P1"), 0.0)
        assertEquals(0.000773, CanonicalPositionAuthority6441.getPosition("P1")!!.feesSol, 0.0)
        assertFalse("settled once", CanonicalPositionAuthority6441.settleCostToReceipt9728("P1"))
    }

    @Test fun nothingIsSettledWithoutOneExactReceipt() {
        open("P2", 0.0509)
        assertFalse("no saved buy", CanonicalPositionAuthority6441.settleCostToReceipt9728("P2"))
        buy("P2", 0.0501, qty - BigInteger.TEN)
        assertFalse("another quantity", CanonicalPositionAuthority6441.settleCostToReceipt9728("P2"))
        assertEquals(0.0509, cost("P2"), 0.0)
        open("P3", 0.0509).also { buy("P3", 0.03, key = "a"); buy("P3", 0.02, key = "b") }
        assertFalse("a top-up", CanonicalPositionAuthority6441.settleCostToReceipt9728("P3"))
    }

    /** A process killed inside the grace: the lot is asked again after the restart and gets its one buy; a lot older than the log does not. */
    @Test fun aRestartStillOwesTheLotItsBuy() {
        AccountingIntegrity7948.resetForTest7948()
        open("P4", 0.05)
        val lot = CanonicalPositionAuthority6441.getPosition("P4")!!
        val late = lot.openedAtMs + 2 * AccountingIntegrity7948.GRACE_MS_7948
        AccountingIntegrity7948.resetForTest7948()
        assertEquals("forgotten with the process", 0, AccountingIntegrity7948.sweepMissingReceipts9727(late) { "SIG9728" })
        AccountingIntegrity7948.owedAfterRestart9728(listOf(lot), lot.openedAtMs + 1, lot.openedAtMs)
        assertEquals("may have left the log", 0, AccountingIntegrity7948.sweepMissingReceipts9727(late) { "SIG9728" })
        AccountingIntegrity7948.owedAfterRestart9728(listOf(lot), 0L, lot.openedAtMs)
        assertEquals(1, AccountingIntegrity7948.sweepMissingReceipts9727(late) { "SIG9728" })
        AccountingIntegrity7948.owedAfterRestart9728(listOf(lot), 0L, late)
        assertEquals("once", 0, AccountingIntegrity7948.sweepMissingReceipts9727(late * 2) { "SIG9728" })
    }

    @Test fun anIdlePoolEndsItsThreadsAndKeepsItsOrder() {
        val pool = IdleThreads9728.single { r -> Thread(r, "idle-9728").apply { isDaemon = true } } as ThreadPoolExecutor
        assertTrue(pool.allowsCoreThreadTimeOut())
        assertEquals(1, pool.maximumPoolSize)
        pool.setKeepAliveTime(20, TimeUnit.MILLISECONDS)
        val order = java.util.Collections.synchronizedList(ArrayList<Int>())
        (0 until 50).map { i -> pool.submit { order.add(i) } }.forEach { it.get(5, TimeUnit.SECONDS) }
        assertEquals((0 until 50).toList(), order)
        val until = System.nanoTime() + 5_000_000_000L
        while (pool.poolSize > 0 && System.nanoTime() < until) Thread.sleep(5)
        assertEquals(0, pool.poolSize)
        assertEquals(7, pool.submit<Int> { 7 }.get(5, TimeUnit.SECONDS))
        val fixed = ThreadPoolExecutor(1, 1, 0L, TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue<Runnable>())
        IdleThreads9728.release(fixed)
        assertTrue(fixed.allowsCoreThreadTimeOut())
        fixed.shutdown(); pool.shutdown()
    }

    @Test fun theSecondLookNeedsNewsUnlessTheFirstReachedTheLanes() {
        PassInputs9414.completed9414("M9728a", "FAST_LANE_OTHER", 11L, "NO_PAIR_9217")
        assertTrue(PassInputs9414.nothingNew9728("M9728a", 11L))
        assertFalse(PassInputs9414.nothingNew9728("M9728a", 12L))
        assertFalse(PassInputs9414.nothingNew9728("M9728a", null))
        PassInputs9414.completed9414("M9728a", "FAST_LANE_OTHER", 11L, null)
        assertFalse(PassInputs9414.nothingNew9728("M9728a", 11L))
        assertFalse(PassInputs9414.nothingNew9728("M9728b", 11L))
    }

    @Test fun aRequestTheHeapHoldsIsCountedOnceHoweverOftenItLooks() = runBlocking {
        var now = 0L
        val retry = FastLaneRetry9054(Semaphore(2), null, { now }, { now += it * 1_000_000L })
        var held = 5
        retry.heapHolds9350 = { held-- > 0 }
        val slots = Semaphore(4)
        assertTrue(retry.acquire("PUMP_PORTAL_WS", slots, 60_000_000_000L) { true })
        assertEquals(1L, retry.heapHeld9728.get())
        assertEquals(3, slots.availablePermits())
        retry.release("PUMP_PORTAL_WS", slots)
        assertEquals(4, slots.availablePermits())
    }

    @Test fun rowsWrittenThroughOneBufferReadBackAsRows() {
        val w = java.io.StringWriter()
        val rows = JsonRows9728(w)
        rows.row { put("m", "a\"b"); put("n", 1.5) }
        rows.row { put("m", "c"); put("n", 2L) }
        rows.end()
        val a = JSONArray(w.toString())
        assertEquals(2, rows.count); assertEquals(2, a.length())
        assertEquals("a\"b", a.getJSONObject(0).getString("m")); assertEquals(1.5, a.getJSONObject(0).getDouble("n"), 0.0)
        assertEquals("c", a.getJSONObject(1).getString("m")); assertEquals(2L, a.getJSONObject(1).getLong("n"))
        val none = java.io.StringWriter(); JsonRows9728(none).end()
        assertEquals("[]", none.toString())
    }
}
