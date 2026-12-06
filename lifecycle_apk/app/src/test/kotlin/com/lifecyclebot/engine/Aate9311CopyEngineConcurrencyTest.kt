package com.lifecyclebot.engine

import android.content.ContextWrapper
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** Actual CopyTradeEngine callback and wallet record owner. No network or sender is invoked. */
class Aate9311CopyEngineConcurrencyTest {
    private val wallet = "W".repeat(44)
    private val mint = "M".repeat(44)

    private fun context(): ContextWrapper = CopyContext9311()

    @Test fun concurrentDuplicateFeedsDispatchOneCandidateAndKeepOriginalEventClock() {
        val calls = AtomicInteger()
        val observed = AtomicLong()
        val engine = CopyTradeEngine(context(), { _, _, _, at ->
            observed.set(at)
            calls.incrementAndGet()
            SmartMoneyBridgeHealth7422.Disposition.CANDIDATE_CREATED
        }, {}, { false }, CopyPreferences9311().prefs)
        engine.addWallet(wallet, "tracked")
        val start = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val before = System.currentTimeMillis()
        val workers = List(24) {
            thread {
                try { start.await(); engine.onSwapDetected(mint, wallet, 0.1, true) }
                catch (t: Throwable) { failure.compareAndSet(null, t) }
            }
        }
        start.countDown()
        workers.forEach { it.join(5_000); assertFalse(it.isAlive) }
        failure.get()?.let { throw AssertionError("copy worker failed", it) }
        assertEquals(1, calls.get())
        assertTrue(observed.get() in before..System.currentTimeMillis())
    }

    @Test fun aSlowSignalCallbackCannotOverwriteNewlyRecordedTradeOutcomes() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val engine = CopyTradeEngine(context(), { _, _, _, _ ->
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            SmartMoneyBridgeHealth7422.Disposition.CANDIDATE_CREATED
        }, {}, { false }, CopyPreferences9311().prefs)
        engine.addWallet(wallet, "tracked")
        val signal = thread {
            try { engine.onSwapDetected(mint, wallet, 0.1, true) }
            catch (t: Throwable) { failure.set(t) }
        }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            repeat(20) { i ->
                engine.recordCanonicalResult9311("LIVE:race:$i", CopyEntryEvidence9311(wallet, mint, 1L, i + 1L, 1L, "LIVE", 1L), 0.05)
            }
        } finally { release.countDown(); signal.join(5_000) }
        assertFalse(signal.isAlive)
        failure.get()?.let { throw AssertionError("copy worker failed", it) }
        val record = engine.getWallets().single()
        assertEquals(20, record.totalCopied)
        assertEquals(20, record.wins)
        assertEquals(1.0, record.totalPnlSol, 1e-12)
        assertTrue(record.lastSeenMs > 0)
    }

    @Test fun aStoppedCallbackIsNotReportedAsCandidateCreated() {
        val created = SmartMoneyBridgeHealth7422.count(SmartMoneyBridgeHealth7422.Disposition.CANDIDATE_CREATED)
        val stopped = SmartMoneyBridgeHealth7422.count(SmartMoneyBridgeHealth7422.Disposition.RUNTIME_STOPPED)
        val engine = CopyTradeEngine(context(), { _, _, _, _ ->
            SmartMoneyBridgeHealth7422.Disposition.RUNTIME_STOPPED
        }, {}, { false }, CopyPreferences9311().prefs)
        engine.addWallet(wallet, "tracked")
        engine.onSwapDetected(mint, wallet, 0.1, true)
        assertEquals(created, SmartMoneyBridgeHealth7422.count(SmartMoneyBridgeHealth7422.Disposition.CANDIDATE_CREATED))
        assertEquals(stopped + 1, SmartMoneyBridgeHealth7422.count(SmartMoneyBridgeHealth7422.Disposition.RUNTIME_STOPPED))
    }
}
