package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Aate9302DecisionCycleQueueTest {
    private val key = DecisionCycleQueue9302.Key("FullCaseSensitiveMintpump", 10L, false)

    @Test fun concurrentSignalsRetainOneFreshPassWithTheLatestReason() {
        val q = DecisionCycleQueue9302()
        val first = q.enter(key, "SUPERVISOR") as DecisionCycleQueue9302.Lease
        assertSame(DecisionCycleQueue9302.Coalesced, q.enter(key, "LAUNCH_PRINTS_8942_20"))
        assertSame(DecisionCycleQueue9302.Coalesced, q.enter(key, "CHAIN_ANSWER_8957"))
        assertTrue(q.pendingMints(10L, false, 8).isEmpty())
        val wake = q.finish(first)!!
        assertEquals("CHAIN_ANSWER_8957", wake.origin)
        assertTrue(q.isPending(key, wake.id))
        val replay = q.enter(key, "SUPERVISOR") as DecisionCycleQueue9302.Lease
        assertTrue(replay.replayed)
        assertFalse(q.isPending(key, wake.id))
        assertNull(q.finish(replay))
        assertTrue(q.pendingMints(10L, false, 8).isEmpty())
    }

    @Test fun anExpiredWakeDoesNotLoseThePendingRequestOrRequireAPollingThread() {
        val q = DecisionCycleQueue9302()
        val first = q.enter(key, "FIRST") as DecisionCycleQueue9302.Lease
        q.enter(key, "FRESH_PRINT")
        val wake = q.finish(first)!!
        // The bounded fast-lane retry never claims it. A later supervisor still sees exactly this mint.
        repeat(3) { assertEquals(listOf(key.mint), q.pendingMints(10L, false, 8)) }
        assertTrue(q.isPending(key, wake.id))
        val replay = q.enter(key, "SUPERVISOR") as DecisionCycleQueue9302.Lease
        assertTrue(replay.replayed)
        assertNull(q.finish(replay))
    }

    @Test fun routinePollsNeitherManufactureAReplayLoopNorOverwriteAFreshPrint() {
        val q = DecisionCycleQueue9302()
        val first = q.enter(key, "FIRST") as DecisionCycleQueue9302.Lease
        assertSame(DecisionCycleQueue9302.Coalesced, q.enter(key, "SUPERVISOR", retainIfBusy=false))
        assertNull(q.finish(first))
        val second = q.enter(key, "FIRST") as DecisionCycleQueue9302.Lease
        q.enter(key, "FRESH_PRINT")
        q.enter(key, "SUPERVISOR", retainIfBusy=false)
        assertEquals("FRESH_PRINT", q.finish(second)!!.origin)
    }

    @Test fun canonicalOpenClearsAnUnneededEntryWakeWithoutStealingActiveWork() {
        val q = DecisionCycleQueue9302()
        val active = q.enter(key, "ENTRY") as DecisionCycleQueue9302.Lease
        q.enter(key, "FRESH_PRINT")
        q.clearPendingForOpen(key)
        assertSame(DecisionCycleQueue9302.Coalesced, q.enter(key, "POLL", retainIfBusy=false))
        assertNull(q.finish(active))
        val next = q.enter(key, "NEXT") as DecisionCycleQueue9302.Lease
        q.enter(key, "PRINT")
        val wake = q.finish(next)!!
        q.clearPendingForOpen(key)
        assertFalse(q.isPending(key, wake.id))
        assertTrue(q.pendingMints(10L, false, 8).isEmpty())
    }

    @Test fun modeGenerationAndFullAssetIdentityAreIndependent() {
        val q = DecisionCycleQueue9302()
        val leases = listOf(key, key.copy(paper=true), key.copy(generation=11L), key.copy(mint=key.mint.lowercase()))
            .map { q.enter(it, "PRINT") }
        assertTrue(leases.all { it is DecisionCycleQueue9302.Lease })
        leases.forEach { assertNull(q.finish(it as DecisionCycleQueue9302.Lease)) }
    }

    @Test fun staleCompletionCannotReleaseAnotherWorkersLease() {
        val q = DecisionCycleQueue9302()
        val old = q.enter(key, "FIRST") as DecisionCycleQueue9302.Lease
        q.enter(key, "SECOND")
        val oldWake = q.finish(old)!!
        val current = q.enter(key, "REPLAY") as DecisionCycleQueue9302.Lease
        q.enter(key, "LATEST")
        assertNull(q.finish(old))
        assertFalse(q.isPending(key, oldWake.id))
        assertTrue(q.pendingMints(10L, false, 8).isEmpty())
        assertEquals("LATEST", q.finish(current)!!.origin)
    }

    @Test fun capacityFallsBackToExistingWorkAndPruningNeverStealsAnActiveLease() {
        val q = DecisionCycleQueue9302(capacity=1)
        val active = q.enter(key, "FIRST") as DecisionCycleQueue9302.Lease
        q.enter(key, "NEXT")
        q.pruneIdle(11L, true, emptySet())
        assertSame(DecisionCycleQueue9302.Untracked, q.enter(key.copy(generation=11L), "NEW_RUNTIME"))
        val wake = q.finish(active)!!
        assertTrue(q.isPending(key, wake.id))
        q.pruneIdle(11L, true, emptySet())
        assertFalse(q.isPending(key, wake.id))
        assertTrue(q.enter(key.copy(generation=11L), "NEW_RUNTIME") is DecisionCycleQueue9302.Lease)
        assertTrue(q.statusLine().contains("untrackedAtCapacity=1"))
    }

    @Test fun slowWorkDoesNotHoldTheQueueLockAndOneOfSimultaneousRequestsOwnsThePass() {
        val q = DecisionCycleQueue9302()
        val pool = Executors.newFixedThreadPool(4)
        val start = CountDownLatch(1)
        try {
            val requests = (1..4).map { n -> pool.submit<DecisionCycleQueue9302.Entry> {
                assertTrue(start.await(2, TimeUnit.SECONDS))
                q.enter(key, "SIGNAL_$n")
            } }
            start.countDown()
            val entries = requests.map { it.get(2, TimeUnit.SECONDS) }
            assertEquals(1, entries.count { it is DecisionCycleQueue9302.Lease })
            assertEquals(3, entries.count { it === DecisionCycleQueue9302.Coalesced })
            val separate = pool.submit<DecisionCycleQueue9302.Entry> { q.enter(key.copy(mint="AnotherFullMint"), "OTHER") }
                .get(2, TimeUnit.SECONDS)
            assertTrue(separate is DecisionCycleQueue9302.Lease)
            val first = entries.filterIsInstance<DecisionCycleQueue9302.Lease>().single()
            assertNotNull(q.finish(first))
            assertNull(q.finish(separate as DecisionCycleQueue9302.Lease))
        } finally { pool.shutdownNow() }
    }
}
