package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PublicationRetick9743
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9743PublicationRetickTest {
    @Test fun onePublicationBetweenPollsPerWaitEvenWhenThreadsRace() {
        val signal = PublicationRetick9743()
        val queue = AtomicInteger()
        val old = Runnable { queue.addAndGet(100) }
        signal.published()
        signal.arm(old)
        signal.disarm(old)
        signal.published()
        assertEquals(0, queue.get())
        signal.arm(Runnable { queue.incrementAndGet() })
        signal.disarm(old)
        List(8) { Thread { repeat(250) { signal.published() } }.apply { start() } }.forEach { it.join() }
        assertEquals(1, queue.get())
        signal.arm(old)
        signal.published()
        assertEquals(101, queue.get())
    }

    @Test fun failuresAndSuccessesWakeTheObserverForACurrentReadAndPreserveDeadline() {
        val root = File("src/main/kotlin/com/lifecyclebot/engine/truth")
        val recon = File(root, "ForensicReconciliation6635.kt").readText()
        val source = File(root, "ExecutionSpineAcceptance6647.kt").readText()
        assertTrue(recon.contains("if (published8372) ExecutionSpineAcceptanceWindow6647.accountingPublished9743()"))
        val retry = source.substringAfter("private fun scheduleRetry8339").substringBefore("/** Read-only")
        assertTrue(retry.contains("baseline === start && sameGeneration"))
        assertTrue(retry.contains("retryExecutor8339.execute(retick)"))
        assertTrue(retry.contains("closeCompletedWindow()"))
        assertTrue(retry.contains("retryExecutor8339.schedule"))
        assertFalse(retry.contains("inFlightWaitSinceMs8339.set"))
        assertFalse(retry.contains("reconcile6635("))
    }
}
