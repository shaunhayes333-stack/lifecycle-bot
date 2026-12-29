package com.lifecyclebot.engine

import com.lifecyclebot.network.WalletTokenReadGate8268
import com.lifecyclebot.network.WalletTokenReadWorker9874
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class Aate9874WalletWireOwnershipTest {
    @Test fun timedOutWaiterDoesNotInterruptTheOneWireOwnerOrReleaseItsLease() {
        val owner = "9874-wallet-" + System.nanoTime()
        val started = CountDownLatch(1)
        val answer = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val cancelled = AtomicBoolean(false)
        val reads = AtomicInteger(0)
        val units = Executors.newSingleThreadExecutor()
        try {
            val first = units.submit<String> {
                check(WalletTokenReadGate8268.begin(owner) == null)
                val wire = WalletTokenReadWorker9874.submit {
                    try {
                        reads.incrementAndGet()
                        started.countDown()
                        check(answer.await(5, TimeUnit.SECONDS))
                        "real SPL snapshot"
                    } catch (e: InterruptedException) {
                        cancelled.set(true); throw e
                    } finally {
                        WalletTokenReadGate8268.finish(owner, !cancelled.get())
                        finished.countDown()
                    }
                }
                wire.await()
            }
            assertTrue(started.await(2, TimeUnit.SECONDS))
            try {
                first.get(50, TimeUnit.MILLISECONDS)
                fail("waiter should time out before provider")
            } catch (_: TimeoutException) { first.cancel(true) }
            assertEquals("IN_FLIGHT", WalletTokenReadGate8268.begin(owner))
            assertEquals(1, reads.get())
            assertFalse(cancelled.get())
            answer.countDown()
            assertTrue(finished.await(2, TimeUnit.SECONDS))
            assertFalse(cancelled.get())
            assertNull(WalletTokenReadGate8268.begin(owner))
            WalletTokenReadGate8268.finish(owner, true)
        } finally { answer.countDown(); units.shutdownNow() }
    }

    @Test fun failedTransportStaysIndeterminateAndReleasesLease() {
        val owner = "9874-failed-" + System.nanoTime()
        assertNull(WalletTokenReadGate8268.begin(owner))
        val wire = WalletTokenReadWorker9874.submit<String> {
            try { throw IllegalStateException("RPC failure") }
            finally { WalletTokenReadGate8268.finish(owner, false) }
        }
        try { wire.await(); fail("RPC failure cannot become empty wallet") }
        catch (e: IllegalStateException) { assertEquals("RPC failure", e.message) }
        assertEquals("BACKOFF", WalletTokenReadGate8268.begin(owner))
    }

    @Test fun productionLeaseEndsInWireWorkerAndFreshReadCannotUseSecondTtlCache() {
        val s = java.io.File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText()
        val strict = s.substringAfter("private fun sharedTokenRead8307(").substringBefore("private fun readTokenAccountsOnWire8268(")
        assertTrue(strict.contains("WalletTokenReadWorker9874.submit {"))
        assertTrue(strict.contains("return wire9874.await()"))
        val wire = s.substringAfter("private fun readTokenAccountsOnWire8268(").substringBefore("fun getTokenAccountsWithDecimalsBounded(")
        assertFalse(wire.contains("WalletAccountCache.snapshot(ttlMs"))
        assertTrue(wire.contains("expectedGeneration = walletReadGeneration"))
    }
}
