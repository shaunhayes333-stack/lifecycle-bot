package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

/** Calls the real journal readers; only the retained input rows are installed by the fixture. */
class Aate9324JournalRawFrameTest {
    private fun field(name: String) = TradeHistoryStore::class.java.getDeclaredField(name).apply { isAccessible = true }
    private val journalLock get() = field("lock").get(TradeHistoryStore)
    private fun method(name: String, vararg types: Class<*>) =
        TradeHistoryStore::class.java.getDeclaredMethod(name, *types).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun raw(): List<Trade> = method("validationSnapshot8794").invoke(TradeHistoryStore) as List<Trade>

    @Suppress("UNCHECKED_CAST")
    private fun head(ceiling: Double): List<Trade> =
        method("validRowsHead7348", Int::class.javaPrimitiveType!!, Function0::class.java)
            .invoke(TradeHistoryStore, 2, { ceiling }) as List<Trade>

    private fun rolling(n: Int = 2): Double = method("computeRollingWinRatePct", Int::class.javaPrimitiveType!!)
        .invoke(TradeHistoryStore, n) as Double

    @Suppress("UNCHECKED_CAST")
    private fun withRows(input: List<Trade>, block: (MutableList<Trade>, AtomicLong) -> Unit) {
        synchronized(field("validRowsBuildLock7348").get(TradeHistoryStore)) {
            val rows = field("trades").get(TradeHistoryStore) as MutableList<Trade>
            val revision = field("journalRevision7343").get(TradeHistoryStore) as AtomicLong
            // Optional only so the same behavioral controls also execute against the frozen predecessor.
            val rawMemo = TradeHistoryStore::class.java.declaredFields.firstOrNull { it.name == "rawRowsMemo9324" }
                ?.apply { isAccessible = true }
            val validMemo = field("validRowsMemo7346")
            val previousRevision = revision.get()
            val previousRaw = rawMemo?.get(TradeHistoryStore)
            val previousValid = validMemo.get(TradeHistoryStore)
            val previous = synchronized(journalLock) {
                rows.toList().also {
                    rows.clear(); rows.addAll(input); revision.incrementAndGet()
                    rawMemo?.set(TradeHistoryStore, null); validMemo.set(TradeHistoryStore, null)
                }
            }
            try { block(rows, revision) } finally {
                synchronized(journalLock) {
                    rows.clear(); rows.addAll(previous); revision.set(previousRevision)
                    rawMemo?.set(TradeHistoryStore, previousRaw); validMemo.set(TradeHistoryStore, previousValid)
                }
            }
        }
    }

    private fun sell(id: String, pnl: Double = 10.0) = Trade(
        side = "SELL", mode = "live", sol = 1.1, price = 1.1, ts = id.length.toLong(),
        mint = "raw9324-$id", positionId = id, proofState = "LIVE_FINALIZED",
        pnlPct = pnl, pnlSol = 0.1, netPnlSol = 0.1, entryCostSol = 1.0, entryPriceSnapshot = 1.0,
    )

    private fun buy(id: String, amount: Double) = Trade(
        side = "BUY", mode = "paper", sol = amount, price = 1.0, ts = 1L,
        mint = "raw9324-$id", positionId = id, proofState = "PAPER_SIMULATED",
        entryCostSol = amount, entryPriceSnapshot = 1.0,
    )

    @Test fun unchangedWholeJournalReusesTheSameDetachedReadFrame() {
        val input = (0 until 8192).map { sell("row-$it") }
        withRows(input) { _, _ ->
            val first = raw()
            assertEquals(input, first)
            repeat(30) {
                assertSame("An unchanged journal must not allocate another full reference array", first, raw())
                assertSame(input[it], first[it])
            }
        }
    }

    @Test fun capturedFrameCannotBeMutatedAndDoesNotTrackContainerWrites() = withRows(listOf(sell("old"))) { rows, revision ->
        val first = raw()
        try {
            (first as MutableList<Trade>).clear()
            fail("A shared raw frame must reject container mutation")
        } catch (_: UnsupportedOperationException) { }
        synchronized(journalLock) { rows.clear(); rows.add(sell("replacement")); revision.incrementAndGet() }
        assertEquals(listOf("old"), first.map { it.positionId })
        assertEquals(listOf("replacement"), raw().map { it.positionId })
    }

    @Test fun eachJournalMutationReplacesTheFrameWithoutChangingOlderViews() = withRows(listOf(sell("first"))) { rows, revision ->
        val retained = mutableListOf<Pair<List<Trade>, List<String>>>()
        fun capture(expected: List<String>) {
            val snapshot = raw()
            assertEquals(expected, snapshot.map { it.positionId })
            retained.lastOrNull()?.let { assertNotSame(it.first, snapshot) }
            retained += snapshot to expected
            retained.forEach { (old, names) -> assertEquals(names, old.map { it.positionId }) }
        }
        capture(listOf("first"))
        synchronized(journalLock) { rows.add(sell("second")); revision.incrementAndGet() }
        capture(listOf("first", "second"))
        synchronized(journalLock) { rows[0] = sell("corrected"); revision.incrementAndGet() }
        capture(listOf("corrected", "second"))
        synchronized(journalLock) { rows.subList(0, 1).clear(); revision.incrementAndGet() }
        capture(listOf("second"))
        synchronized(journalLock) { rows.clear(); revision.incrementAndGet() }
        capture(emptyList())
        synchronized(journalLock) { rows.addAll(listOf(sell("restored-a"), sell("restored-b"))); revision.incrementAndGet() }
        capture(listOf("restored-a", "restored-b"))
    }

    @Test fun journalReaderWaitsUntilAMultiStepMutationAndRevisionComplete() = withRows(listOf(sell("old"))) { rows, revision ->
        raw() // Populate the prior frame so returning it during the mutation would be observable.
        val started = CountDownLatch(1)
        val result = AtomicReference<List<Trade>?>()
        val failure = AtomicReference<Throwable?>()
        val reader = Thread {
            started.countDown()
            try { result.set(raw()) } catch (t: Throwable) { failure.set(t) }
        }
        synchronized(journalLock) {
            rows.clear()
            reader.start()
            assertTrue(started.await(2, TimeUnit.SECONDS))
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (reader.state != Thread.State.BLOCKED && reader.isAlive && System.nanoTime() < deadline) Thread.yield()
            assertEquals("Reader must share the row mutation monitor", Thread.State.BLOCKED, reader.state)
            assertNull(result.get())
            rows.add(sell("new")); revision.incrementAndGet()
        }
        reader.join(2_000L)
        assertFalse(reader.isAlive); failure.get()?.let { throw AssertionError(it) }
        assertEquals(listOf("new"), result.get()!!.map { it.positionId })
    }

    @Test fun mutableRowDataAndAccountingValidationRemainFreshWithoutARevision() {
        val row = sell("mutable")
        withRows(listOf(row)) { _, revision ->
            val before = revision.get()
            assertEquals(100.0, rolling(), 0.0)
            row.pnlPct = Double.NaN
            assertEquals("A previously accepted row must be validated again", -1.0, rolling(), 0.0)
            row.pnlPct = -10.0
            assertEquals(0.0, rolling(), 0.0)
            assertEquals(before, revision.get())
            assertSame(row, raw().single())
        }
    }

    @Test fun policyChangeRevalidatesTheSameRawRowsAndDoesNotRebuildTheirContainer() =
        withRows(listOf(buy("small", 0.5), buy("large", 1.5))) { _, revision ->
            val first = raw()
            val before = revision.get()
            assertEquals(listOf("small"), head(1.0).map { it.positionId })
            assertEquals(listOf("large", "small"), head(2.0).map { it.positionId })
            assertEquals(listOf("small"), head(1.0).map { it.positionId })
            assertEquals(before, revision.get())
            assertSame("Policy changes invalidate validation, not the retained raw rows", first, raw())
        }

    @Test fun readerPredicateDoesNotHoldJournalMonitorOrPullInConcurrentAppend() = withRows(listOf(sell("old"))) { rows, revision ->
        val writeFinished = CountDownLatch(1)
        val writer = Thread {
            synchronized(journalLock) { rows.add(sell("later", -10.0)); revision.incrementAndGet() }
            writeFinished.countDown()
        }
        val result = TradeHistoryStore.memeWrSnapshot(50) {
            assertFalse("Caller predicates must execute outside the journal monitor", Thread.holdsLock(journalLock))
            writer.start()
            assertTrue("A blocked predicate must not block journal publication", writeFinished.await(2, TimeUnit.SECONDS))
            true
        }
        writer.join(2_000L)
        assertEquals(1, result.first)
        assertEquals(100.0, result.second, 0.0)
        assertEquals(listOf("old", "later"), raw().map { it.positionId })
    }
}
