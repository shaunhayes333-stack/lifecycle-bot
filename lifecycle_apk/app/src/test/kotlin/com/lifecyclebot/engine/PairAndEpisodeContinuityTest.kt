package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EpisodeTrace8395
import com.lifecyclebot.network.ObservationDeferred9743
import com.lifecyclebot.network.ObservationReads
import com.lifecyclebot.network.QuoteTruth8952
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class PairAndEpisodeContinuityTest {
    @Test fun frozenDictionarySurvivesConcurrentRebuild() {
        val book = QuoteTruth8952.PairBook9729()
        val base = "11111111111111111111111111111111"
        book.put(base, "first")
        book.put("nonstandard", "second")
        val worker = Executors.newSingleThreadExecutor()
        try {
            val rows = mutableMapOf<String, String>()
            book.forEachSnapshot9865 { mint, quote ->
                if (rows.isEmpty()) worker.submit {
                    assertEquals("first", book[base])
                    book.clear()
                    book.put(base, "replacement")
                }.get(2, TimeUnit.SECONDS)
                rows[mint] = quote
            }
            assertEquals(mapOf(base to "first", "nonstandard" to "second"), rows)
            assertEquals(mapOf(base to "replacement"), book.rows().toMap())
        } finally { worker.shutdownNow() }
    }

    @Test fun duplicateObservationCannotCancelOwnerOrShareDifferentAmount() {
        val reads = ObservationReads()
        val worker = Executors.newSingleThreadExecutor()
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        try {
            val first = worker.submit<String> {
                reads.read("/quote?amount=1", 500) { started.countDown(); finish.await(); "first" }
            }
            assertTrue(started.await(2, TimeUnit.SECONDS))
            try {
                reads.read("/quote?amount=1", 1) { error("duplicate fetch") }
                fail("expected timeout")
            } catch (_: ObservationDeferred9743) {}
            assertEquals("other", reads.read("/quote?amount=2", 1) { "other" })
            finish.countDown()
            assertEquals("first", first.get(2, TimeUnit.SECONDS))
            assertEquals("new", reads.read("/quote?amount=1", 500) { "new" })
        } finally { finish.countDown(); worker.shutdownNow() }
    }

    @Test fun partialLotAndFirstTicketSurviveDiscoveryChurnInEachMode() {
        val e = EpisodeTrace8395
        e.resetForTest()
        try {
            for (mode in listOf("PAPER", "LIVE")) {
                val ep = requireNotNull(e.onElection(mode, "mint", 1L, "EXPRESS", 1L, null, null, "BUY"))
                repeat(3) { e.onTicket(mode, mode, "mint", 1L, "EXPRESS", 2L + it, 0.1) }
                e.onSubmission(mode, mode, "mint", 1L, "EXPRESS", 5L, 0.1)
                e.fillSafe8395(mode, "mint", 1L, "EXPRESS", "lot-$mode", 0.1, mode)
                e.onDisposition("lot-$mode", mode, "EXPRESS", System.currentTimeMillis(), 0.01, 10.0, "partial", false, false)
                repeat(1250) { e.onElection(mode, "churn$it", 2L, "CORE", 10L + it, null, null, "BLOCK") }
                assertSame(ep, e.episodeForPosition("lot-$mode"))
                assertEquals(2L, ep.snapshot().single { it.stage == EpisodeTrace8395.Stage.TICKET }.atMs)
            }
        } finally { e.resetForTest() }
    }
}
