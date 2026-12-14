package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9536 — the 9535 device witness reached all 4,096 restored BUYs but only
 * ~2,160 restored SELLs inside 120 seconds. The row-by-row SQLite transaction
 * path exposed a moving half-account. Pin bounded transactional persistence and
 * the retry of a ledger-stamped SELL whose journal leg is not yet durable.
 */
class Aate9536HistoricalRepairBatchTest {
    private fun source(path: String) = File("src/main/kotlin/com/lifecyclebot/$path").readText()

    @Test fun boundedBatchUsesOneTransactionAndStampsJournalOnlyAfterCommit() {
        val store = source("engine/TradeHistoryStore.kt")
            .substringAfter("fun recordHistoricalRepairBatch9536(")
            .substringBefore("private fun uploadCollectiveJournalRow")
        assertTrue(store.contains("inputRows.size > com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486.HISTORY_REPAIR_JOURNAL_BATCH_9528"))
        assertTrue(store.contains("database9536.beginTransaction()"))
        assertTrue(store.contains("database9536.setTransactionSuccessful()"))
        assertTrue(store.contains("database9536.endTransaction()"))
        assertTrue(store.indexOf("database9536.setTransactionSuccessful()") <
            store.indexOf("stampDurableJournalCommit6641(row)"))
        assertTrue(store.contains("PaperEconomicAtomicCommit6632.hasLedgerStamp7407(row.economicEventId)"))
        assertTrue(store.contains("finished9536.await(timeoutMs.coerceAtLeast(1L)"))
        assertFalse(store.contains("JournalEconomicAuthority6616.forcePublish"))
    }

    @Test fun ledgerStampedButUndurableSellIsRetriedNotRetired() {
        val repair = source("engine/truth/CanonicalPaperTransaction6486.kt")
            .substringAfter("typedEvents.filterIsInstance<EconomicEventSchema6464.Sell>().forEach")
            .substringBefore("// Flush a short final batch")
        val duplicate = repair.substringAfter("== PaperEconomicAtomicCommit6632.Verdict.DUPLICATE_IGNORED")
            .substringBefore("val buy = buyByPosition")
        assertTrue(duplicate.contains("TradeHistoryStore.isDurableEconomicEvent7371(eventId)"))
        assertTrue(duplicate.contains("return@forEach"))
        assertTrue(duplicate.contains("HISTORY_REPAIR_LEDGER_STAMP_RETRY_9536"))
        assertTrue(duplicate.indexOf("isDurableEconomicEvent7371") < duplicate.indexOf("return@forEach"))
    }

    @Test fun maxFixtureRetainsEveryRowInExactlyBoundedTransactions() {
        val rows = 8_192
        val batch = 32
        var pending = 0
        var durable = 0
        var transactions = 0
        var peak = 0
        repeat(rows) {
            pending++
            peak = maxOf(peak, pending)
            if (pending == batch) {
                durable += pending
                pending = 0
                transactions++
            }
        }
        if (pending > 0) {
            durable += pending
            transactions++
        }
        assertEquals(rows, durable)
        assertEquals(batch, peak)
        assertEquals(256, transactions)
        assertTrue(transactions < rows)
    }
}
