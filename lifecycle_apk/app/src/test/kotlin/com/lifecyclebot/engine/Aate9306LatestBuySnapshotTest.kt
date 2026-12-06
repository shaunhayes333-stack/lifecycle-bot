package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class Aate9306LatestBuySnapshotTest {
    private fun row(mint: String, ts: Long = 1L, sol: Double = 1.0, side: String = "BUY") = Trade(
        side = side, mode = "paper", mint = mint, ts = ts, sol = sol, price = 1.0,
        entryCostSol = sol, entryPriceSnapshot = 1.0, proofState = "PAPER_SIMULATED",
    )
    private fun select(rows: List<Trade>, cap: Int, ceiling: Double?) = LatestBuySnapshot9306.newestValidByMint(
        rows, cap, mint = { it.mint }, isBuy = { it.side.equals("BUY", true) },
        valid = { PaperLearningSanity.inspect8397(it, ceiling ?: 2.0).ok && it.entryCostSol > 0.0 },
    )
    private class Fixture {
        val revision = AtomicLong(1L)
        @Volatile var rows = emptyList<Trade>()
        @Volatile var ceiling = 2.0
        var now = 10_000L
        var failCeiling = false
        var failCompute = false
        var duringCompute: (() -> Unit)? = null
        var duringCeiling: (() -> Unit)? = null
        var onReuse: (() -> Unit)? = null
        val reads = AtomicInteger()
        val builds = AtomicInteger()
        val seenCeilings = java.util.Collections.synchronizedList(ArrayList<Double?>())
        val cache = LatestBuySnapshot9306<Trade>(
            revision = { revision.get() },
            ceiling = {
                reads.incrementAndGet()
                if (failCeiling) error("configuration unavailable")
                val captured = ceiling; duringCeiling?.invoke(); captured
            },
            compute = { cap, captured ->
                builds.incrementAndGet()
                if (failCompute) error("journal unavailable")
                val rev = revision.get(); val copy = rows.takeLast(cap)
                duringCompute?.invoke()
                val out = LatestBuySnapshot9306.newestValidByMint(copy, cap,
                    mint = { it.mint }, isBuy = { it.side.equals("BUY", true) }, valid = {
                        seenCeilings.add(captured)
                        PaperLearningSanity.inspect8397(it, captured ?: 2.0).ok
                    })
                LatestBuySnapshot9306.Computed(rev, out)
            },
            clock = { now }, onReuse = { onReuse?.invoke() },
        )
        fun replace(next: List<Trade>) { rows = next; revision.incrementAndGet() }
    }

    @Test fun fullTailKeepsLongHeldRunnerAndNewestValidBuyOrder() {
        val old = row("runner", 1)
        val tail = listOf(old) + List(9_999) { row("sale-$it", it + 2L, side = "SELL") }
        assertSame(old, select(tail, 10_000, 2.0)["runner"])
        assertTrue(select(tail.takeLast(2_000), 2_000, 2.0).isEmpty())
        val good = row("same", 2)
        val invalidNewer = row("same", 3, sol = 3.0)
        val other = row("other", 4, side = "buy")
        val result = select(listOf(old, good, invalidNewer, other, row("", 5)), 5, 2.0)
        assertEquals(listOf("other", "same", "runner"), result.keys.toList())
        assertSame(good, result["same"])
    }

    @Test fun rawRowsStillConsumeTheCapAndInvalidBuysRemainRejected() {
        val valid = row("valid", 1)
        val rows = listOf(valid, row("over", 2, 3.0), row("sell", 3, side = "SELL"), row("", 4))
        assertTrue(select(rows, 3, 2.0).isEmpty())
        assertEquals(setOf("valid"), select(rows, 4, 2.0).keys)
    }

    @Test fun oneCapturedCeilingNamesAndValidatesTheWholePass() {
        val f = Fixture()
        f.rows = List(1_024) { row("mint-$it") }
        assertEquals(1_024, f.cache.read(10_000).size)
        assertEquals(1, f.reads.get())
        assertEquals(1_024, f.seenCeilings.size)
        assertTrue(f.seenCeilings.all { it == 2.0 })
        val first = f.cache.read(10_000)
        assertSame(first, f.cache.read(10_000))
        assertEquals(1, f.builds.get())
    }

    @Test fun ceilingDriftCannotStoreFourSolValidationUnderTwoSolKey() {
        val f = Fixture(); f.rows = listOf(row("three", sol = 3.0))
        f.duringCeiling = { f.ceiling = 4.0; f.duringCeiling = null }
        assertTrue(f.cache.read(10_000).isEmpty())
        assertEquals(2.0.toRawBits(), f.cache.cached().key!!.ceilingBits)
        assertEquals(setOf("three"), f.cache.read(10_000).keys)
        f.ceiling = 2.0
        assertTrue(f.cache.read(10_000).isEmpty())
    }

    @Test fun revisionLimitAndCeilingEachInvalidateReuse() {
        val f = Fixture(); f.rows = listOf(row("old"), row("new", 2))
        assertEquals(2, f.cache.read(2).size)
        assertEquals(setOf("new"), f.cache.read(1).keys)
        f.replace(listOf(row("replacement")))
        assertEquals(setOf("replacement"), f.cache.read(1).keys)
        f.ceiling = 3.0; f.cache.read(1)
        assertEquals(4, f.builds.get())
    }

    @Test fun reusedReaderReturnsTheFrameWhoseKeyItChecked() {
        val f = Fixture(); f.rows = listOf(row("old"), row("new", 2)); f.cache.read(2)
        val checked = CountDownLatch(1); val release = CountDownLatch(1)
        val pool = Executors.newSingleThreadExecutor()
        f.onReuse = { checked.countDown(); check(release.await(3, TimeUnit.SECONDS)) }
        try {
            val full = pool.submit<Map<String, Trade>> { f.cache.read(2) }
            assertTrue(checked.await(3, TimeUnit.SECONDS))
            assertEquals(setOf("new"), f.cache.read(1).keys)
            release.countDown()
            assertEquals(setOf("old", "new"), full.get(3, TimeUnit.SECONDS).keys)
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun concurrentColdReadersShareOneBuild() {
        val f = Fixture(); f.rows = listOf(row("same"))
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        f.duringCompute = { entered.countDown(); check(release.await(3, TimeUnit.SECONDS)) }
        val pool = Executors.newFixedThreadPool(16)
        try {
            val all = List(16) { pool.submit<Map<String, Trade>> { f.cache.read(10_000) } }
            assertTrue(entered.await(3, TimeUnit.SECONDS)); release.countDown()
            val first = all.first().get(3, TimeUnit.SECONDS)
            all.forEach { assertSame(first, it.get(3, TimeUnit.SECONDS)) }
            assertEquals(1, f.builds.get())
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun obsoleteBuilderCannotPublishItsRowsUnderTheNewRevision() {
        val f = Fixture(); f.rows = listOf(row("old"))
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        f.duringCompute = { entered.countDown(); check(release.await(3, TimeUnit.SECONDS)) }
        val pool = Executors.newFixedThreadPool(2)
        try {
            val old = pool.submit<Map<String, Trade>> { f.cache.read(10_000) }
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            f.replace(listOf(row("old"), row("new", 2)))
            val fresh = pool.submit<Map<String, Trade>> { f.cache.read(10_000) }
            release.countDown()
            assertEquals(setOf("old"), old.get(3, TimeUnit.SECONDS).keys)
            assertEquals(setOf("old", "new"), fresh.get(3, TimeUnit.SECONDS).keys)
            repeat(2) { assertEquals(setOf("old", "new"), f.cache.read(10_000).keys) }
            assertEquals(f.revision.get(), f.cache.cached().key!!.revision)
            assertEquals(2, f.builds.get())
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun keyUsesTheSourceRevisionReturnedWithTheSnapshot() {
        val revision = AtomicLong(1)
        val expected = mapOf("new" to row("new"))
        val cache = LatestBuySnapshot9306(revision::get, { 2.0 }, { _, _ ->
            val captured = revision.incrementAndGet()
            LatestBuySnapshot9306.Computed(captured, expected)
        })
        assertSame(expected, cache.read(10_000))
        assertEquals(2L, cache.cached().key!!.revision)
        assertSame(expected, cache.read(10_000))
        assertEquals(2L, revision.get())
    }

    @Test fun failedBuildPreservesLastFrameAndNextReadCanRecover() {
        val f = Fixture(); f.rows = listOf(row("old")); f.cache.read(10_000)
        val old = f.cache.cached()
        f.replace(listOf(row("new"))); f.failCompute = true
        assertThrows(IllegalStateException::class.java) { f.cache.read(10_000) }
        assertSame(old, f.cache.cached())
        f.failCompute = false
        assertEquals(setOf("new"), f.cache.read(10_000).keys)
    }

    @Test fun failedCeilingCaptureNeverCreatesAReusableIdentity() {
        val f = Fixture(); f.rows = listOf(row("valid")); f.failCeiling = true
        assertEquals(setOf("valid"), f.cache.read(10_000).keys)
        assertNull(f.cache.cached().key)
        f.cache.read(10_000); assertEquals(2, f.builds.get())
        f.failCeiling = false; f.cache.read(10_000)
        assertNotNull(f.cache.cached().key)
    }

    @Test fun resetDuringRefreshAndDelayedPromotionCannotRestoreClearedRows() {
        val f = Fixture(); f.rows = listOf(row("old"))
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        f.duringCompute = { entered.countDown(); check(release.await(3, TimeUnit.SECONDS)) }
        val oldGeneration = f.cache.generation()
        val pool = Executors.newSingleThreadExecutor()
        try {
            val reading = pool.submit<Map<String, Trade>> { f.cache.read(10_000) }
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            // The generation fence stands on its own, even before the producer changes its revision.
            f.cache.clear(); f.rows = emptyList(); release.countDown()
            assertEquals(setOf("old"), reading.get(3, TimeUnit.SECONDS).keys)
            assertTrue(f.cache.cached().byMint.isEmpty())
            f.cache.promote("old", row("old"), f.revision.get(), oldGeneration)
            assertTrue(f.cache.cached().byMint.isEmpty())
            assertTrue(f.cache.read(10_000).isEmpty())
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun incrementalBuyIsImmediateButCannotClaimAValidatedKeyOrOverwriteNewerPromotion() {
        val f = Fixture(); val generation = f.cache.generation()
        val newest = row("same", 2)
        f.cache.promote("same", newest, 2, generation)
        assertSame(newest, f.cache.cached().byMint["same"])
        assertNull(f.cache.cached().key)
        assertEquals(f.now, f.cache.cached().atMs)
        f.cache.promote("same", row("same", 1), 1, generation)
        assertSame(newest, f.cache.cached().byMint["same"])
        assertEquals(0L, f.cache.cached().atMs)
        f.cache.invalidate(); assertNull(f.cache.cached().key)
    }

    @Test fun asyncRefreshCoalescesAndRecoversFromRejectionAndProviderFailure() {
        val f = Fixture(); val queued = ArrayList<Runnable>()
        assertTrue(f.cache.scheduleRefresh(10_000) { queued.add(it) })
        assertFalse(f.cache.scheduleRefresh(10_000) { error("must not enqueue twice") })
        f.failCompute = true; queued.removeAt(0).run()
        assertFalse(f.cache.scheduleRefresh(10_000) { error("queue rejected") })
        f.failCompute = false; f.rows = listOf(row("fresh"))
        assertTrue(f.cache.scheduleRefresh(10_000) { queued.add(it) })
        queued.removeAt(0).run()
        assertEquals(setOf("fresh"), f.cache.cached().byMint.keys)
        assertTrue(f.cache.scheduleRefresh(10_000) { queued.add(it) })
        f.cache.clear(); f.replace(emptyList()); queued.removeAt(0).run()
        assertTrue(f.cache.cached().byMint.isEmpty())
    }

    @Test fun mainThreadAndMutationWiringRetainTheirContracts() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        val read = source.substringAfter("fun getLatestBuyByMintSnapshot(").substringBefore("private fun computeLatestBuyByMintSnapshot")
        assertTrue(read.indexOf("val onMain") < read.indexOf("latestBuyByMintCache9306.read(cap)"))
        assertTrue(read.contains("return cached.byMint") && read.contains("scheduleLatestBuyRefresh(cap)"))
        assertFalse(read.contains("ensureInitialized()") || read.contains("synchronized(lock)") || read.contains("configuredMaxTradeSol"))
        val compute = source.substringAfter("private fun computeLatestBuyByMintSnapshot(").substringBefore("private fun scheduleLatestBuyRefresh")
        assertTrue(compute.contains("journalRevision7343.get() to ArrayList(trades.subList"))
        assertTrue(compute.contains("isValidAccountingTrade8397(it, paperCeiling9306)"))
        assertEquals(3, Regex("latestBuyByMintCache9306\\.clear\\(\\)").findAll(source).count())
        assertTrue(source.contains("journalRevision7343.get() to latestBuyByMintCache9306.generation()"))
        assertTrue(source.contains("latestBuySource9306.first, latestBuySource9306.second"))
        assertTrue(source.contains("if (handler == null || !handler.post(r))"))
    }
}
