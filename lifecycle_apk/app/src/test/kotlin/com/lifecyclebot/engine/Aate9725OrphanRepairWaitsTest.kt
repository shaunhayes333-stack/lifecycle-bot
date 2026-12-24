package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9725 — 5.0.9724's smoke run: startBot's orphan repair read the journal while the history repair was still writing old sales
 * back, and wrote a second row for each sale not back yet (REBUILT7360:seed_sell_3101 onward). The copies pushed real rows out of
 * the 10,000-row window: buys fell from 4107 to 3539 in 45 s and the paper account no longer matched its journal.
 */
class Aate9725OrphanRepairWaitsTest {
    private fun source(path: String) = listOf("src/main/kotlin/com/lifecyclebot", "app/src/main/kotlin/com/lifecyclebot",
        "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot").map { File(it, path) }.first { it.isFile }.readText()

    @Test fun it_runs_on_a_repaired_journal_and_not_beside_another_paper_transaction() {
        assertTrue("no cross-asset history here, so the repair ends at once", CanonicalPaperTransaction6486.repairCryptoHistory6659())
        val beside = java.util.concurrent.atomic.AtomicReference<Any?>("not asked")
        val ran = CanonicalPaperTransaction6486.onRepairedHistory9725 {
            Thread { beside.set(CanonicalPaperTransaction6486.onRepairedHistory9725 { 1 }) }.apply { start(); join(5_000) }
            7
        }
        assertEquals(7, ran)
        assertNull("another thread holds the paper books: the orphan repair does not wait and does not run", beside.get())
        assertEquals("and the books are free again", 3, CanonicalPaperTransaction6486.onRepairedHistory9725 { 3 })
    }

    @Test fun a_pass_that_stopped_part_way_leaves_the_journal_marked_unrepaired() {
        val s = source("engine/truth/CanonicalPaperTransaction6486.kt")
        val repair = s.substringAfter("fun repairCryptoHistory6659(): Boolean").substringBefore("private fun projectMissingHistory9725")
        assertTrue(repair.indexOf("historyRepaired9725 = false") in 0 until repair.indexOf("projectMissingHistory9725().also { historyRepaired9725 = it }"))
        assertTrue("an unfinished repair is run again", s.contains("divergence6692 > 0.001 || !historyRepaired9725)"))
    }

    @Test fun every_caller_goes_through_the_guard_and_a_sale_on_disk_is_not_written_twice() {
        val r = source("engine/truth/JournalEconomicReplay6619.kt")
        assertEquals("one call, inside the guard", 1, Regex("(?<!fun )settleOrphanedLots9725\\(\\)").findAll(r).count())
        assertTrue(r.contains("CanonicalPaperTransaction6486.onRepairedHistory9725 { settleOrphanedLots9725() }"))
        val rebuild = r.substringAfter("private fun rebuildClosedLotFromReceipts7360(")
        assertTrue(rebuild.indexOf("isDurableEconomicEvent7371(terminal.idempotencyKey)") in 1 until rebuild.indexOf("TradeHistoryStore.recordTrade("))
    }
}
