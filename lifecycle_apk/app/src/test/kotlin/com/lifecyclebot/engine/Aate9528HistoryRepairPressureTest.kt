package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9528 — 9527's exact max-history runtime reached 256/256 MB and ANR'd
 * after 8,192 startup projections flooded the journal and current-trade fanout.
 */
class Aate9528HistoryRepairPressureTest {
    private fun src(path: String) = File("src/main/kotlin/com/lifecyclebot/$path").readText()

    @Test fun bothHistoricalLegsUseTheDeferredBoundedFanout() {
        assertTrue(HistoryRepairHive8339.isRepairRow8339("CROSS_ASSET_HISTORY_REPAIR_6660"))
        assertTrue(HistoryRepairHive8339.isRepairRow8339("CROSS_ASSET_CANONICAL_OPEN_6659"))
        assertFalse(HistoryRepairHive8339.isRepairRow8339("LIVE_PROTECTIVE_EXIT"))
        assertTrue(HistoryRepairHive8339.DRAIN_BATCH_9528 in 1..32)
        assertTrue(HistoryRepairHive8339.DRAIN_PACE_MS_9528 >= 250L)
        assertTrue(HistoryRepairHive8339.MAX_QUEUE_8339 >= 8_192)

        val hive = src("engine/HistoryRepairHive8339.kt")
        val scheduled = hive.substringAfter("private fun scheduleDrain8339()")
        assertTrue(scheduled.contains("while (queued.get() > 0)"))
        assertTrue(scheduled.contains("while (handed < DRAIN_BATCH_9528)"))
        assertTrue(scheduled.contains("delay(DRAIN_PACE_MS_9528)"))
        assertFalse(scheduled.contains("try { drain8339(upload)"))
    }

    @Test fun maxHistoryRepairCannotBuildAnUnboundedJournalTail() {
        assertTrue(CanonicalPaperTransaction6486.HISTORY_REPAIR_JOURNAL_BATCH_9528 in 1..64)
        assertTrue(CanonicalPaperTransaction6486.HISTORY_REPAIR_PACE_MS_9528 > 0L)
        assertTrue(CanonicalPaperTransaction6486.HISTORY_REPAIR_JOURNAL_BOUNDARY_MS_9531 >= 51_000L)
        val repair = src("engine/truth/CanonicalPaperTransaction6486.kt")
            .substringAfter("fun repairCryptoHistory6659(): Boolean")
            .substringBefore("internal fun historicalEntryFees8077")
        assertTrue(repair.contains("paceHistoryRepairJournal9528(projectedRows9528, durableBatch9536)"))
        assertTrue(repair.contains("timeoutMs = HISTORY_REPAIR_JOURNAL_BOUNDARY_MS_9531"))
        assertTrue(repair.contains("if (!paceHistoryRepairJournal9528(projectedRows9528, durableBatch9536)) return"))
        assertTrue(repair.contains("HISTORY_REPAIR_JOURNAL_BATCH_TIMEOUT_9528"))
        assertTrue(repair.contains("HISTORY_REPAIR_AUTHORITY_PUBLISHED_ONCE_9528"))
        assertTrue(repair.substringAfter("if (projectedRows9528 > 0)")
            .substringBefore("CRYPTO_HISTORY_REPROJECTED_6659")
            .contains("JournalEconomicAuthority6616.refreshAfterDurableJournal()"))
        assertFalse(repair.substringAfter("private fun paceHistoryRepairJournal9528")
            .substringBefore("internal fun historicalEntryFees8077")
            .contains("JournalEconomicAuthority6616.refreshAfterDurableJournal()"))
        assertTrue(repair.indexOf("durableBatch9536.add(Trade(") <
            repair.lastIndexOf("paceHistoryRepairJournal9528(projectedRows9528, durableBatch9536)"))
    }

    @Test fun historicalProjectionIsAccountingNotACurrentSessionExecution() {
        val repair = src("engine/truth/CanonicalPaperTransaction6486.kt")
            .substringAfter("fun repairCryptoHistory6659(): Boolean")
            .substringBefore("internal fun historicalEntryFees8077")
        val store = src("engine/TradeHistoryStore.kt")
        val record = store.substringAfter("fun recordTrade(inputTrade8422: Trade)")
            .substringBefore("private fun uploadCollectiveJournalRow")
        assertTrue(record.contains("val historicalProjection9528 = HistoryRepairHive8339.isRepairRow8339(trade.reason)"))
        assertTrue(record.contains("if (!historicalProjection9528) try {\n            ErrorLogger.info("))
        assertTrue(record.contains("if (!historicalProjection9528 && tradeToStore.side.equals(\"SELL\", true)"))
        assertTrue(record.contains("if (!historicalProjection9528) CanonicalOutcomeBus.publishFromLegacyTrade(tradeToStore)"))

        val insert = store.substringAfter("private fun insertTradeAsync")
            .substringBefore("fun awaitDurableJournalBoundary6669")
        assertTrue(insert.contains("!HistoryRepairHive8339.isRepairRow8339(trade.reason)"))
        assertTrue(insert.indexOf("stampDurableJournalCommit6641(trade)") <
            insert.indexOf("!HistoryRepairHive8339.isRepairRow8339(trade.reason)"))

        val atomic = src("engine/truth/PaperEconomicAtomicCommit6632.kt")
        assertTrue(atomic.contains("historicalRepairKeys9528"))
        assertTrue(atomic.contains("if (!historicalRepair9528) SettlementWake9472.paper.settled()"))
        assertTrue(atomic.contains("if (!historicalRepair9528) try {\n                JournalEconomicAuthority6616.notifyEconomicMutationAsync8077"))
        assertTrue(atomic.contains("if (key !in historicalRepairKeys9528)"))
        assertTrue(atomic.contains("if (historicalRepair9528) historicalRepairKeys9528.remove(e.key)"))
        assertTrue(repair.contains("PaperEconomicAtomicCommit6632.markHistoricalRepairKey9528"))
        assertTrue(repair.contains("PaperEconomicAtomicCommit6632.finishHistoricalRepairKeys9528"))
    }
}
