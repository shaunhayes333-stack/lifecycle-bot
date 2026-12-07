package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.*
import org.junit.Test

/** The real validated-history owner must return the revision captured with its rows. */
class Aate9322JournalRevisionFrameTest {
    private fun field(name: String) = TradeHistoryStore::class.java.getDeclaredField(name).apply { isAccessible = true }
    private val journalLock get() = field("lock").get(TradeHistoryStore)

    @Suppress("UNCHECKED_CAST")
    private fun withRows(block: (MutableList<Trade>, AtomicLong) -> Unit) {
        synchronized(field("validRowsBuildLock7348").get(TradeHistoryStore)) {
            val rows = field("trades").get(TradeHistoryStore) as MutableList<Trade>
            val rev = field("journalRevision7343").get(TradeHistoryStore) as AtomicLong
            val memo = field("validRowsMemo7346")
            val rawMemo = field("rawRowsMemo9324")
            val previousMemo = memo.get(TradeHistoryStore)
            val previousRawMemo = rawMemo.get(TradeHistoryStore)
            val previousRev = rev.get()
            val previous = synchronized(journalLock) {
                rows.toList().also {
                    rows.clear(); rows.add(buy("old")); rev.set(100L)
                    memo.set(TradeHistoryStore, null); rawMemo.set(TradeHistoryStore, null)
                }
            }
            try { block(rows, rev) } finally {
                synchronized(journalLock) {
                    rows.clear(); rows.addAll(previous); rev.set(previousRev); memo.set(TradeHistoryStore, previousMemo)
                    rawMemo.set(TradeHistoryStore, previousRawMemo)
                }
            }
        }
    }

    private fun buy(id: String) = Trade(side = "BUY", mode = "paper", sol = 0.5, price = 1.0, ts = 1L,
        mint = "revision9322-$id", positionId = id, proofState = "PAPER_SIMULATED", entryCostSol = 0.5,
        entryPriceSnapshot = 1.0, reason = "verified entry")

    @Test fun aRevisionAdvancingBeforeTheRowCopyCannotLabelNewRowsWithTheRequestClock() = withRows { rows, rev ->
        val before = rev.get()
        val frame = TradeHistoryStore.replayRows9322(20_000) {
            synchronized(journalLock) { rows.add(buy("new")); rev.incrementAndGet() }
            2.0
        }
        assertEquals(100L, before)
        assertEquals(101L, frame.revision)
        assertEquals(listOf("new", "old"), frame.rows.map { it.positionId })
    }

    @Test fun aCapturedFrameKeepsItsOldRevisionAfterTheLiveRowsAdvance() = withRows { rows, rev ->
        val first = TradeHistoryStore.replayRows9322(20_000) { 2.0 }
        synchronized(journalLock) { rows.add(buy("later")); rev.incrementAndGet() }
        assertEquals(100L, first.revision)
        assertEquals(listOf("old"), first.rows.map { it.positionId })
        val next = TradeHistoryStore.replayRows9322(20_000) { 2.0 }
        assertEquals(101L, next.revision)
        assertEquals(listOf("later", "old"), next.rows.map { it.positionId })
    }

    @Test fun memoReuseAndBoundedReadsKeepTheSameCapturedRevision() = withRows { rows, rev ->
        synchronized(journalLock) { rows.add(buy("second")); rev.incrementAndGet() }
        val first = TradeHistoryStore.replayRows9322(20_000) { 2.0 }
        val bounded = TradeHistoryStore.replayRows9322(1) { 2.0 }
        assertEquals(first.revision, bounded.revision)
        assertEquals(listOf("second"), bounded.rows.map { it.positionId })
        assertEquals(2, first.rows.size)
        assertEquals(101L, first.revision)
    }

    @Test fun replayConsumesTheRowsAndRevisionOfThatSameFrameAndStillFencesPublication() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/truth/JournalEconomicReplay6619.kt").readText()
        val body = source.substringAfter("fun replay(): ReplayResult {").substringBefore("private fun publishLedgerDivergence7343")
        assertTrue(body.contains("TradeHistoryStore.getReplayTradesSnapshot9322(limit = 20_000)"))
        assertTrue(body.contains("memoRevision8372 = replayRows9322?.revision ?: -1L"))
        assertTrue(body.contains("val allRows7251 = replayRows9322?.rows.orEmpty()"))
        assertTrue(body.contains("journalRevision8358 = memoRevision8372"))
        assertTrue(body.contains("if (TradeHistoryStore.journalRevision7343() == memoRevision8372)"))
        assertTrue(body.contains("replayMemo8372.publish(memoKey7343, memoRevision8372, result)"))
    }
}
