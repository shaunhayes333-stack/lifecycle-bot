package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class Aate9311CopyHandoffTest {
    private val t0 = 1_790_000_000_000L
    private val n0 = 10_000_000_000L
    private val mint = "A".repeat(44)

    @Test fun schedulingOrWaitingForDataDoesNotConsumeTheEvent() {
        val q = CopySignalHandoff9311()
        val event = q.offer(mint, "wallet", 4, false, t0, t0, n0)!!
        repeat(20) { assertEquals(event, q.peek(mint, 4, false, n0 + it)) }
        assertEquals(listOf(mint), q.pendingMints(4, false, 8, n0 + 1_000))
        assertEquals(event, q.acknowledge(mint, 4, false, n0 + 2_000))
        assertNull(q.acknowledge(mint, 4, false, n0 + 3_000))
    }

    @Test fun concurrentPipelineOwnersAcknowledgeExactlyOnce() {
        val q = CopySignalHandoff9311()
        q.offer(mint, "wallet", 4, false, t0, t0, n0)
        val start = CountDownLatch(1)
        val claimed = AtomicInteger()
        val workers = List(32) {
            thread {
                start.await()
                if (q.acknowledge(mint, 4, false, n0 + 1_000) != null) claimed.incrementAndGet()
            }
        }
        start.countDown()
        workers.forEach { it.join(2_000); assertFalse(it.isAlive) }
        assertEquals(1, claimed.get())
    }

    @Test fun aNewObservationCannotExtendAnUnservedWindow() {
        val q = CopySignalHandoff9311()
        val first = q.offer(mint, "first", 4, false, t0, t0, n0)!!
        val again = q.offer(mint, "second", 4, false, t0 + 59_000, t0 + 59_000, n0 + 59_000_000_000L)
        assertEquals(first, again)
        assertEquals(t0, again!!.observedAtMs)
        assertNull(q.peek(mint, 4, false, n0 + 60_000_000_000L))
    }

    @Test fun arrivalDelayUsesRemainingWindowAndNotANewMinute() {
        val q = CopySignalHandoff9311()
        val event = q.offer(mint, "wallet", 4, false, t0, t0 + 50_000, n0)!!
        assertEquals(n0 + 10_000_000_000L, event.expiresAtNs)
        assertNull(q.peek(mint, 4, false, n0 + 10_000_000_000L))
        assertNull(q.offer(mint, "wallet", 4, false, t0, t0 + 60_000, n0))
        assertNull(q.offer(mint, "wallet", 4, false, t0 + 1, t0, n0))
    }

    @Test fun staleGenerationAndModeCannotClaimOrEraseAReplacement() {
        val q = CopySignalHandoff9311()
        q.offer(mint, "old", 4, true, t0, t0, n0)
        val next = q.offer(mint, "new", 5, false, t0 + 1, t0 + 1, n0 + 1_000)!!
        q.acknowledge(mint, 4, true, n0 + 2_000) // an old worker can finish only its old context
        assertNull(q.acknowledge(mint, 5, true, n0 + 2_000))
        assertEquals(next, q.peek(mint, 5, false, n0 + 2_000))
    }

    @Test fun staleOfferAndSelectorCannotPruneTheNewGenerationOrMode() {
        val q = CopySignalHandoff9311()
        val newest = q.offer(mint, "new", 5, false, t0, t0, n0)!!
        q.offer(mint, "old-generation", 4, false, t0, t0, n0)
        q.offer(mint, "old-mode", 5, true, t0, t0, n0)
        q.pendingMints(4, false, 128, n0 + 1_000)
        q.pendingMints(5, true, 128, n0 + 1_000)
        assertEquals(newest, q.peek(mint, 5, false, n0 + 1_000))
        assertEquals(listOf(mint), q.pendingMints(5, false, 128, n0 + 1_000))
        q.acknowledge(mint, 4, false, n0 + 1_000)
        q.acknowledge(mint, 5, true, n0 + 1_000)
        assertEquals(newest, q.acknowledge(mint, 5, false, n0 + 2_000))
    }

    @Test fun boundedCapacityKeepsOldObligationsForSupervisorFallback() {
        val q = CopySignalHandoff9311(2)
        val first = q.offer("first", "wallet", 4, false, t0, t0, n0)
        val second = q.offer("second", "wallet", 4, false, t0, t0, n0)
        assertNull(q.offer("overflow", "wallet", 4, false, t0, t0, n0))
        assertEquals(listOf("first", "second"), q.pendingMints(4, false, 100, n0))
        assertEquals(first, q.acknowledge("first", 4, false, n0))
        val third = q.offer("third", "wallet", 4, false, t0, t0, n0)!!
        assertTrue(third.id > second!!.id)
        assertEquals(emptyList<String>(), q.pendingMints(4, false, 0, n0))
    }

    @Test fun normalSupervisorRetainsFairBudgetAndAcknowledgesOnlyAfterItsLease() {
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val route = bot.substringAfter("private fun requestCopyIntake9311(").substringBefore("private fun wakeCopySignal9311(")
        assertTrue(route.contains("copyIntakeSlots9311.tryAcquire()"))
        assertTrue(route.contains("scope.launch(Dispatchers.IO)"))
        assertTrue(route.contains("admitProtectedMemeIntake("))
        assertTrue(route.contains("signal.observedAtMs, signal.observedAtMs"))
        assertFalse(route.contains("marketCapUsd ="))
        assertFalse(route.contains("liquidityUsd ="))
        val intake = bot.substringAfter("private fun admitProtectedMemeIntake(").substringBefore("private fun processTokenMergeQueue(")
        assertTrue(intake.indexOf("status.tokens.getOrPut(mint)") < intake.indexOf("wakeCopySignal9311(mint)"))
        val traced = bot.substringAfter("private fun processTokenCycleTraced8869(").substringBefore("private fun finishDecisionCycle9302(")
        assertTrue(traced.indexOf("if (entry === DecisionCycleQueue9302.Coalesced)") <
            traced.indexOf("acknowledgeCopySignal9311(key, \"PIPELINE_LEASE\")"))
        assertTrue(bot.contains("128) + copyPending9311"))
        assertTrue(bot.contains("if (picked.size >= minOf(8, budget)) break"))
    }

    @Test fun copyDisplaysSaySignalsAndDoNotInventFillCounts() {
        val copy = File("src/main/kotlin/com/lifecyclebot/engine/InsiderCopyEngine.kt").readText()
        val mode = File("src/main/kotlin/com/lifecyclebot/engine/AutoModeEngine.kt").readText()
        assertTrue(copy.contains("buySignals="))
        assertTrue(copy.contains("exitRequests="))
        assertFalse(copy.contains(" buys="))
        assertTrue(mode.contains("Observed wallet"))
        assertTrue(mode.contains("evaluating token"))
    }
}
