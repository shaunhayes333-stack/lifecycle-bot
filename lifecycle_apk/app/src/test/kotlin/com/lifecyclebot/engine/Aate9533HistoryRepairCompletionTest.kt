package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9533 — 9532 device run 49388405120 reached its acceptance witness with
 * only a durable prefix of the 8,192-event fixture. The bounded repair returned
 * from its Unit function after a journal-boundary timeout, then reconciliation
 * immediately ran orphan SELL reconstruction against that prefix. The result
 * was 2,157 SELL_WITHOUT_MATCHING_BUY_LOT refusals and false cash/realised
 * divergence. Incomplete history is a retry state, never a publishable account.
 */
class Aate9533HistoryRepairCompletionTest {
    private fun source() = File(
        "src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPaperTransaction6486.kt"
    ).readText()

    @Test fun incompleteBoundedRepairStopsBeforeOrphanSellReconstruction() {
        val reconcile = source()
            .substringAfter("fun reconcileJournalAuthority6663(): Boolean")
            .substringBefore("private fun awaitJournalBoundary6669")

        val checkedRepair = reconcile.indexOf("if (!repairCryptoHistory6659())")
        val orphanRepair = reconcile.indexOf("JournalEconomicReplay6619.repairOrphanedOpenLots6662()")
        assertTrue(checkedRepair >= 0)
        assertTrue(orphanRepair > checkedRepair)

        val incomplete = reconcile.substring(checkedRepair, orphanRepair)
        assertTrue(incomplete.contains("lastCanonicalHistoryRepair6692Ms.compareAndSet(nowRepair6692, 0L)"))
        assertTrue(incomplete.contains("HISTORY_REPAIR_INCOMPLETE_RETRY_9533"))
        assertTrue(incomplete.contains("return@withLock false"))
    }

    @Test fun everyDurableBoundaryFailurePropagatesOutOfTheRepairPass() {
        val repair = source()
            .substringAfter("fun repairCryptoHistory6659(): Boolean")
            .substringBefore("private fun paceHistoryRepairJournal9528")

        assertTrue(repair.contains("if (positions.isEmpty()) return true"))
        assertEquals(2, Regex("if \\(!paceHistoryRepairJournal9528\\(projectedRows9528, durableBatch9536\\)\\) return false")
            .findAll(repair).count())
        assertTrue(repair.contains("!paceHistoryRepairJournal9528(projectedRows9528, durableBatch9536, force = true)"))
        assertTrue(repair.contains(") return false"))
        assertTrue(Regex("return true\\s*\\n\\s*}\\s*\\n\\s*/\\*\\*").containsMatchIn(repair))
        assertFalse(repair.contains("if (!paceHistoryRepairJournal9528(projectedRows9528, durableBatch9536)) return\n"))
    }

    @Test fun deferredCryptoStartupDoesNotAddMoreRowsAfterAnIncompletePass() {
        val startup = source()
            .substringAfter("fun repairCryptoAtStartup8812(")
            .substringBefore("fun repairCryptoHistory6659(): Boolean")
        val failed = startup.indexOf("if (!repairCryptoHistory6659()) return")
        val opens = startup.indexOf("ensureOpenProjection6659(it)")
        assertTrue(failed >= 0)
        assertTrue(opens > failed)
    }
}
