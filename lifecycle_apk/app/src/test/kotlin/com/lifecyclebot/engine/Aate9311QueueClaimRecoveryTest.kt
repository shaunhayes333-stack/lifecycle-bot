package com.lifecyclebot.engine

import android.content.Context
import com.lifecyclebot.engine.sell.SellRouteVenueProbe8144
import com.lifecyclebot.engine.sell.StopLatencyCore8153
import com.lifecyclebot.engine.truth.LpPull8926
import com.lifecyclebot.network.SolanaWallet
import io.github.novacrypto.base58.Base58
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Saturate the actual production queues. No task under test reaches SQLite, a provider or a transaction sender. */
class Aate9311QueueClaimRecoveryTest {
    @Suppress("UNCHECKED_CAST")
    private fun <T> field(owner: Any, name: String): T =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner) as T

    private fun full(lane: ThreadPoolExecutor, test: () -> Unit) {
        assertTrue("test starts with an empty queue", lane.queue.isEmpty())
        val started = CountDownLatch(lane.corePoolSize)
        val release = CountDownLatch(1)
        val done = CountDownLatch(lane.corePoolSize)
        repeat(lane.corePoolSize) {
            lane.execute {
                started.countDown()
                try { check(release.await(15, TimeUnit.SECONDS)) }
                finally { done.countDown() }
            }
        }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            repeat(lane.queue.remainingCapacity()) { lane.execute {} }
            assertEquals(0, lane.queue.remainingCapacity())
            test()
        } finally {
            // All workers are held above. Remove the unstarted test requests before allowing any worker to continue.
            lane.queue.clear()
            release.countDown()
            assertTrue(done.await(5, TimeUnit.SECONDS))
        }
    }

    @Test fun metadataOverflowReleasesTheMintAndNextLookupCanQueueIt() {
        val context = mock(Context::class.java)
        `when`(context.applicationContext).thenReturn(context)
        val ctor = TokenMetaCache::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }
        val owner = ctor.newInstance(context)
        val lane = field<ThreadPoolExecutor>(owner, "diskLoader7979")
        val claims = field<MutableSet<String>>(owner, "diskLoadsInFlight7979")
        val request = TokenMetaCache::class.java.getDeclaredMethod("requestDiskLoad7979", String::class.java)
            .apply { isAccessible = true }
        val mint = "metadata-rejection-test-mint"
        try {
            full(lane) {
                repeat(2) {
                    request.invoke(owner, mint)
                    assertFalse("a refused disk read must not permanently hide this mint's stored facts", mint in claims)
                }
                lane.queue.poll() // one filler leaves; the blocked worker is still held
                request.invoke(owner, mint)
                assertTrue("the same mint can retry after capacity returns", mint in claims)
                val queued = lane.queue.size
                request.invoke(owner, mint)
                assertEquals("an accepted read still deduplicates", queued, lane.queue.size)
                assertEquals(0L, owner.diskLoads7979())
            }
        } finally {
            claims.clear()
            lane.shutdownNow()
            assertTrue(lane.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test fun lpMonitoringOverflowCannotDisableAPoolsNextScheduledRead() {
        val owner = LpPull8926
        owner.resetForTest8926()
        val lane = field<Lazy<ThreadPoolExecutor>>(owner, "exec\$delegate").value
        val claims = field<MutableSet<String>>(owner, "inFlight")
        val mint = "lp-rejection-test-mint"
        val pool = "lp-rejection-test-pool"
        val at = 1_000_000L
        try {
            full(lane) {
                assertNull(owner.check8926(mint, pool, at))
                assertFalse("overflow is not a permanently outstanding pool read", pool in claims)
                lane.queue.poll()
                val withOneSpace = lane.queue.size
                assertNull(owner.check8926(mint, pool, at + 9_999L))
                assertEquals("retain the normal ten-second cadence", withOneSpace, lane.queue.size)
                assertNull(owner.check8926(mint, pool, at + 10_000L))
                assertTrue("the pool retries on its next scheduled read", pool in claims)
                assertEquals(withOneSpace + 1, lane.queue.size)
                assertNull("a queued read cannot invent a withdrawal", owner.check8926(mint, pool, at + 10_001L))
            }
        } finally { owner.resetForTest8926() }
    }

    @Test fun metadataWorkerStartFailureAfterEnqueueRemovesOnlyItsUnstartedTask() {
        val context = mock(Context::class.java)
        `when`(context.applicationContext).thenReturn(context)
        val ctor = TokenMetaCache::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }
        val owner = ctor.newInstance(context)
        val lane = field<ThreadPoolExecutor>(owner, "diskLoader7979")
        val claims = field<MutableSet<String>>(owner, "diskLoadsInFlight7979")
        val request = TokenMetaCache::class.java.getDeclaredMethod("requestDiskLoad7979", String::class.java)
            .apply { isAccessible = true }
        val mint = "metadata-worker-failure-mint"
        val originalFactory = lane.threadFactory
        val originalCore = lane.corePoolSize
        // Reach the zero-worker post-enqueue branch deterministically. A production core worker can
        // time out between execute's initial worker count and its post-enqueue replacement check.
        lane.corePoolSize = 0
        val unrelated = Runnable { error("unrelated fixture must remain unstarted") }
        assertTrue(lane.queue.offer(unrelated))
        lane.threadFactory = java.util.concurrent.ThreadFactory { throw IllegalStateException("controlled worker creation failure") }
        try {
            request.invoke(owner, mint) // preserve the metadata owner's existing best-effort failure behavior
            assertFalse("a failed worker start releases the mint", mint in claims)
            assertEquals("remove only the failed metadata load", listOf(unrelated), lane.queue.toList())
            assertEquals(0L, owner.diskLoads7979())
            assertSame(unrelated, lane.queue.poll())
            lane.threadFactory = originalFactory
            lane.corePoolSize = originalCore
            full(lane) {
                lane.queue.poll()
                request.invoke(owner, mint)
                assertTrue("the same mint can retry after worker recovery", mint in claims)
                val queued = lane.queue.size
                request.invoke(owner, mint)
                assertEquals(queued, lane.queue.size)
            }
        } finally {
            lane.shutdownNow()
            claims.clear()
            assertTrue(lane.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test fun saturatedPrewarmQueueReleasesTheActualVenueOwnersClaim() {
        val owner = SellRouteVenueProbe8144
        owner.resetForTest8144()
        // The earlier emergency-priority test deliberately leaves sleepers on the shared production lane.
        // Exercise the production factory in isolation so this test neither drains nor waits on unrelated work.
        val lane = StopLatencyCore8153.newBackgroundLane9311()
        val wallet = mock(SolanaWallet::class.java)
        val mint = "venue-rejection-test-mint"
        try {
            full(lane) {
                repeat(2) { assertFalse(owner.refreshAhead8153(wallet, mint, 1_000_000L, 12_000L, lane)) }
                lane.queue.poll()
                assertTrue("the rejected mint remains available for a later warm read",
                    owner.refreshAhead8153(wallet, mint, 1_000_001L, 12_000L, lane))
                assertFalse("the queued read retains its single owner",
                    owner.refreshAhead8153(wallet, mint, 1_000_002L, 12_000L, lane))
                assertEquals(com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Venue8144.UNKNOWN,
                    owner.cached8144(mint, 1_000_002L))
            }
        } finally {
            owner.resetForTest8144()
            lane.shutdownNow()
            assertTrue(lane.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test fun echoOverflowKeepsTheSameSignedTransactionRetryableWithoutSendingOnCaller() {
        // Public deterministic fixture seed only; this wallet never signs or sends anything in this test.
        val owner = SolanaWallet(Base58.base58Encode(ByteArray(32) { (it + 1).toByte() }), "http://127.0.0.1:9")
        val lane = field<ThreadPoolExecutor>(owner, "echo8009")
        val claims = field<MutableSet<String>>(owner, "echoing8009")
        val inFlight = field<MutableMap<String, Pair<String, Boolean>>>(owner, "inFlight8009")
        val request = SolanaWallet::class.java.getDeclaredMethod("echoSend8009",
            String::class.java, String::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        val signature = "same-signed-transaction-test"
        val bytes = "unchanged-signed-byte-fixture"
        inFlight[signature] = bytes to false
        try {
            full(lane) {
                repeat(2) {
                    request.invoke(owner, signature, bytes, false)
                    assertFalse("a dropped echo cannot suppress all later rebroadcasts", signature in claims)
                    assertEquals("queue pressure cannot erase or replace transaction ownership", bytes to false, inFlight[signature])
                }
                lane.queue.poll()
                request.invoke(owner, signature, bytes, false)
                assertTrue(signature in claims)
                val queued = lane.queue.size
                request.invoke(owner, signature, bytes, false)
                assertEquals("one echo at a time for the same signature", queued, lane.queue.size)
            }
        } finally {
            claims.clear()
            lane.shutdownNow()
            assertTrue(lane.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test fun echoWorkerStartFailureReleasesItsClaimAndPreservesTheOriginalFailure() =
        checkEchoWorkerStartFailure9311(coreWorkers = 2)

    @Test fun echoWorkerStartFailureAfterEnqueueRemovesOnlyItsUnstartedTask() =
        checkEchoWorkerStartFailure9311(coreWorkers = 0)

    private fun checkEchoWorkerStartFailure9311(coreWorkers: Int) {
        val owner = SolanaWallet(Base58.base58Encode(ByteArray(32) { (it + 1).toByte() }), "http://127.0.0.1:9")
        val lane = field<ThreadPoolExecutor>(owner, "echo8009")
        val claims = field<MutableSet<String>>(owner, "echoing8009")
        val inFlight = field<MutableMap<String, Pair<String, Boolean>>>(owner, "inFlight8009")
        val request = SolanaWallet::class.java.getDeclaredMethod("echoSend8009",
            String::class.java, String::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        val signature = "same-signed-transaction-worker-failure"
        val bytes = "unchanged-signed-byte-fixture"
        inFlight[signature] = bytes to false
        val originalFactory = lane.threadFactory
        val originalCore = lane.corePoolSize
        lane.corePoolSize = coreWorkers
        val unrelated = if (coreWorkers == 0) Runnable { error("unrelated fixture must remain unstarted") } else null
        if (unrelated != null) assertTrue(lane.queue.offer(unrelated))
        val failure = IllegalStateException("controlled worker creation failure")
        lane.threadFactory = java.util.concurrent.ThreadFactory { throw failure }
        try {
            val thrown = try {
                request.invoke(owner, signature, bytes, false)
                null
            } catch (wrapped: java.lang.reflect.InvocationTargetException) { wrapped.cause }
            assertSame("unexpected submit errors retain their original propagation", failure, thrown)
            assertFalse("a failed thread start cannot permanently occupy the echo claim", signature in claims)
            assertEquals("remove only the failed echo, preserving unrelated queued work",
                listOfNotNull(unrelated), lane.queue.toList())
            assertEquals(bytes to false, inFlight[signature])
            if (unrelated != null) assertSame(unrelated, lane.queue.poll())
            lane.threadFactory = originalFactory
            lane.corePoolSize = originalCore
            full(lane) {
                lane.queue.poll()
                request.invoke(owner, signature, bytes, false)
                assertTrue("the same signed transaction remains retryable", signature in claims)
                assertEquals(bytes to false, inFlight[signature])
            }
        } finally {
            // Cancel before restoring/starting workers: a failing assertion must not accidentally run
            // the deliberately unstarted transaction fixture while the test is cleaning up.
            lane.shutdownNow()
            claims.clear()
            assertTrue(lane.awaitTermination(5, TimeUnit.SECONDS))
        }
    }
}
