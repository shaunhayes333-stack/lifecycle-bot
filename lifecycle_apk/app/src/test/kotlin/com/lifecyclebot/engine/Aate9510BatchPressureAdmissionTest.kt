package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** The decision to start a research batch uses the heap state when its actual turn arrives. */
class Aate9510BatchPressureAdmissionTest {
    private fun queuedAdmission(paper: Boolean, name: String, pressureAtTurn: String, shouldDefer: Boolean) {
        val previous = RuntimeModeAuthority.current()
        val ownerInside = CountDownLatch(1)
        val releaseOwner = CountDownLatch(1)
        val ownerDone = CountDownLatch(1)
        val contenderDone = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val ran = AtomicInteger()
        val field = JobCost8813::class.java.getDeclaredField("heavyTurn9033").apply { isAccessible = true }
        val permit = field.get(JobCost8813) as Semaphore
        JobCost8813.resetForTest8813()
        JobCost8813.seedReadyForTest9043 = { true }
        JobCost8813.turnWaitForTest9043 = 5_000L
        JobCost8813.pressureForTest9033 = "NORMAL"
        RuntimeModeAuthority.publishConfig(paperMode = paper, autoTrade = false)
        val owner = Thread {
            try {
                JobCost8813.measureBackground8817("datasetSeed") {
                    ownerInside.countDown()
                    check(releaseOwner.await(5, TimeUnit.SECONDS))
                }
            } catch (t: Throwable) { failure.compareAndSet(null, t) }
            finally { ownerDone.countDown() }
        }
        val contender = Thread {
            try { JobCost8813.measureBackground8817(name) { ran.incrementAndGet() } }
            catch (t: Throwable) { failure.compareAndSet(null, t) }
            finally { contenderDone.countDown() }
        }
        try {
            owner.start()
            assertTrue("the first job owns the turn", ownerInside.await(5, TimeUnit.SECONDS))
            contender.start()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!permit.hasQueuedThreads() && System.nanoTime() < deadline) Thread.yield()
            assertTrue("the contender passed its NORMAL headroom check and is waiting for the actual turn", permit.hasQueuedThreads())
            assertEquals(0, ran.get())
            JobCost8813.pressureForTest9033 = pressureAtTurn
            releaseOwner.countDown()
            assertTrue(ownerDone.await(5, TimeUnit.SECONDS))
            assertTrue(contenderDone.await(5, TimeUnit.SECONDS))
            if (shouldDefer) {
                assertTrue("LIVE research must defer at the newer pressure: ${failure.get()}", failure.get() is JobCost8813.BatchDeferred9043)
                assertEquals("no research body may start before retry", 0, ran.get())
            } else {
                assertNull("unchanged PAPER/decision-seed/NORMAL admission", failure.get())
                assertEquals(1, ran.get())
            }
            assertEquals("the acquired turn is returned exactly once", 1, permit.availablePermits())
            assertFalse(permit.hasQueuedThreads())
            JobCost8813.pressureForTest9033 = "NORMAL"
            assertEquals("a deferred batch can retry without a leaked permit", 19,
                JobCost8813.measureBackground8817(name) { 19 })
            assertEquals(1, permit.availablePermits())
        } finally {
            JobCost8813.pressureForTest9033 = "NORMAL"
            releaseOwner.countDown()
            owner.join(5_000L)
            if (contender.state != Thread.State.NEW) contender.join(5_000L)
            RuntimeModeAuthority.publishConfig(previous.authority == RuntimeModeAuthority.Mode.PAPER, previous.autoTrade)
            JobCost8813.pressureForTest9033 = null
            JobCost8813.resetForTest8813()
        }
    }

    @Test fun queuedLiveResearchDefersWhenPressureBecomesHard() =
        queuedAdmission(paper = false, name = "researchScan9385", pressureAtTurn = "HARD", shouldDefer = true)

    @Test fun queuedLiveResearchDefersWhenPressureBecomesCritical() =
        queuedAdmission(paper = false, name = "authorityTable8887", pressureAtTurn = "CRITICAL", shouldDefer = true)

    @Test fun queuedPaperResearchKeepsItsExistingAdmission() =
        queuedAdmission(paper = true, name = "researchScan9385", pressureAtTurn = "HARD", shouldDefer = false)

    @Test fun mandatoryDecisionSeedStillRunsUnderLiveCriticalPressure() =
        queuedAdmission(paper = false, name = "datasetSeed", pressureAtTurn = "CRITICAL", shouldDefer = false)

    @Test fun normalAndSoftPressureKeepResearchAdmission() {
        queuedAdmission(paper = false, name = "researchScan9385", pressureAtTurn = "NORMAL", shouldDefer = false)
        queuedAdmission(paper = false, name = "researchScan9385", pressureAtTurn = "SOFT", shouldDefer = false)
    }
}
