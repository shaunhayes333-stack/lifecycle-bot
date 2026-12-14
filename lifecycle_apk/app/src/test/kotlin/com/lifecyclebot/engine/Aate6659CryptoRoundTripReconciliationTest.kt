package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.6659/6660/6678/6697 — source-level acceptance locks for cross-asset paper
 * round trips, reconciliation, and canonical single-writer ownership.
 *
 * Current PAPER transactions must project at the canonical mutation boundary.
 * Legacy repair may restore genuinely missing historical projections, but a
 * trader caller must never publish a second journal row for the same receipt.
 */
class Aate6659CryptoRoundTripReconciliationTest {

    private val transaction = File(
        "src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPaperTransaction6486.kt"
    ).readText()
    private val crypto = File(
        "src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt"
    ).readText()
    private val journal = File(
        "src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt"
    ).readText()
    private val replay = File(
        "src/main/kotlin/com/lifecyclebot/engine/truth/JournalEconomicReplay6619.kt"
    ).readText()

    @Test
    fun `cross asset paper buy projects one stable event to fill lot and journal`() {
        assertTrue(transaction.contains("fun ensureOpenProjection6659("))
        assertTrue(transaction.contains("position: CanonicalPositionAuthority6441.Position,"))
        assertTrue(transaction.contains("historicalBatch9536: MutableList<Trade>? = null,"))
        assertTrue(transaction.contains("val eventId = \"PAPER6486:OPEN:\${position.positionId}\""))
        assertTrue(transaction.contains("FillLotLedger6504.recordBuyFill("))
        assertTrue(transaction.contains("lotId = eventId"))
        assertTrue(transaction.contains("economicEventId = eventId"))
        assertTrue(transaction.contains("if (historicalBatch9536 != null) historicalBatch9536.add(journalRow9536)"))
        assertTrue(transaction.contains("else TradeHistoryStore.recordTrade(journalRow9536)"))
        assertTrue(transaction.contains("positionId = position.positionId"))
        assertTrue(transaction.contains("entryRawQty = position.originalQtyRaw"))
        assertTrue(transaction.contains("PaperAccountLedger6430.onBuyAtomic6632(costSol, feeSol, mint, idem)"))
        assertTrue(transaction.contains("PaperEconomicAtomicCommit6632.stampLedger("))
        assertTrue(transaction.contains("CanonicalPaperTransaction6486.openProjection6659"))
        assertTrue(journal.contains("CanonicalEconomicEvent6635.Store.JOURNAL"))
        assertTrue(
            "generic open must project only after the canonical position commits",
            transaction.indexOf("CanonicalPositionAuthority6441.getPosition(positionId)?.let { ensureOpenProjection6659(it) }") >
                transaction.indexOf("if (opened != CanonicalPositionAuthority6441.MutateResult.APPLIED)"),
        )
    }

    @Test
    fun `legacy cross asset positions are repaired idempotently without touching native solana`() {
        val rehydrate = crypto.substringAfter("private fun rehydrateCanonicalPositions6647")
            .substringBefore("private fun persistAltPositions")
        // V5.0.8812 — the repair and each open paper position's projection run through repairCryptoAtStartup8812
        assertTrue(rehydrate.contains("CanonicalPaperTransaction6486.repairCryptoAtStartup8812(canonicalOpen, 2_000L)"))
        val startup8812 = transaction.substringAfter("fun repairCryptoAtStartup8812(").substringBefore("fun repairCryptoHistory6659(): Boolean")
        assertTrue(startup8812.contains("repairCryptoHistory6659()"))
        assertTrue(startup8812.contains("open.filter { it.mode.equals(\"paper\", true) }.forEach { ensureOpenProjection6659(it) }"))
        assertTrue(transaction.contains("EconomicEventSchema6464.snapshot()"))
        assertTrue(transaction.contains("it.assetClass != AssetClass.SOLANA_TOKEN"))
        assertTrue(transaction.contains("PAPER_CANONICAL_HISTORY_REPROJECTED_6692"))
        val reconcile = transaction.substringAfter("fun reconcileJournalAuthority6663")
            .substringBefore("private fun awaitJournalBoundary6669")
        assertTrue(reconcile.contains("repairCryptoHistory6659()"))
        assertTrue(transaction.contains("CROSS_ASSET_HISTORY_REPAIR_6660"))
        assertTrue(transaction.contains("CROSS_ASSET_HISTORY_REPROJECTED_6660"))
        assertTrue(replay.contains("CRYPTO_LEGACY_DISPLAY_ROW_SUPERSEDED_6659"))
    }

    @Test
    fun `paper close journal belongs only to canonical reducer before stop return`() {
        listOf(
            "economicEventId = r.economicEventId",
            "grossProceedsSol = r.grossProceedsSol",
            "soldCostBasisSol = r.soldCostBasisSol",
            "canonicalConsumedRaw = r.canonicalConsumedRaw",
            "postRemainingRaw = r.postRemainingRaw",
        ).forEach { field ->
            assertTrue("canonical close result must preserve $field", transaction.contains(field))
        }

        val reducerClose = transaction.substringAfter("fun close(positionId: String")
            .substringBefore("fun refund(positionId: String")
        val terminalMutation = reducerClose.indexOf("CanonicalPaperTerminalBridge6469.finalizeSell(")
        val canonicalJournal = reducerClose.indexOf("recordCloseProjection6659(pos, r, exitReason, terminal, observedMark)")
        val reducerReturn = reducerClose.indexOf("applied = true", canonicalJournal)
        assertTrue("canonical reducer must journal after terminal mutation", terminalMutation in 1 until canonicalJournal)
        assertTrue("canonical reducer must journal before returning to any trader", canonicalJournal in 1 until reducerReturn)
        assertTrue(reducerClose.contains("economicEventId = receipt.economicEventId"))
        assertTrue(reducerClose.contains("grossProceedsSol = gross"))

        val close = crypto.substringAfter("private fun closePosition(positionId: String, reason: String)")
        val localCleanup = close.indexOf("CryptoCloseOutcome9320.consume(positions, positionId")
        val canonicalClose = close.indexOf("CanonicalPaperTransaction6486.close(")
        val fastStop = close.indexOf("if (reason == \"USER_STOP\"")
        assertTrue("canonical close must finish before local cleanup", canonicalClose in 1 until localCleanup)
        assertTrue("canonical close must finish before USER_STOP can return", canonicalClose in 1 until fastStop)
        val paperPrefix = close.substring(0, localCleanup)
        assertFalse(
            "CryptoAlt caller must not write a second paper journal row",
            paperPrefix.contains("TradeHistoryStore.recordTrade("),
        )
        assertFalse(crypto.contains("CRYPTO_ROUND_TRIP_JOURNAL_COMMITTED_6659"))
        assertFalse(crypto.contains("canonicalCloseReceipt6659"))
    }

    @Test
    fun `paper close has one canonical terminal publisher and live journal stays live only`() {
        assertTrue(crypto.contains("if (!paper) com.lifecyclebot.engine.CanonicalPublishHelper.publishExit("))
        assertTrue(crypto.contains("if (!pos.isPaper && liveCloseLeg9320 != null) {"))
        assertTrue(crypto.contains("JournalEconomicReplay6619.projectConfirmedSell8422(receipt9320)"))
        assertTrue(crypto.contains("TradeHistoryStore.isDurableEconomicEvent7371(journalKey9320)"))
        assertTrue(crypto.indexOf("CryptoCloseOutcome9320.journalReady(") < crypto.indexOf("CryptoCloseOutcome9320.consume(positions, positionId"))
        val markets = File("src/main/kotlin/com/lifecyclebot/perps/MarketsLiveExecutor.kt").readText()
        assertTrue(markets.contains("confirmedSignature8422 = bridgeExit.evmTransactionHash"))
        assertTrue(markets.contains("confirmedSignature8422 = sig, exitReason8422 = exitReason"))
        assertTrue(replay.contains("fun projectConfirmedSell8422(e:"))
        val close = crypto.substringAfter("private fun closePosition(positionId: String, reason: String)")
        val paperPrefix = close.substringBefore("CryptoCloseOutcome9320.consume(positions, positionId")
        assertTrue(paperPrefix.contains("CanonicalPaperTransaction6486.close("))
        assertFalse(paperPrefix.contains("TradeHistoryStore.recordTrade("))
    }

    @Test
    fun `typed crypto close bypasses only the Solana mint quarantine domain`() {
        val bridge = File(
            "src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPaperTerminalBridge6469.kt"
        ).readText()
        val ledger = File(
            "src/main/kotlin/com/lifecyclebot/engine/truth/PaperAccountLedger6430.kt"
        ).readText()
        assertTrue(ledger.contains("enforceSolanaMintQuarantine: Boolean = true"))
        // superseded by V5.0.8585 — the ledger's quarantine is one shared rule (quarantineRefusal8585) the bridge pre-checks too:
        // `assertTrue(ledger.contains("mint.isNotBlank() && enforceSolanaMintQuarantine"))`.
        assertTrue(ledger.contains("quarantineRefusal8585(mint, positionId8585, enforceSolanaMintQuarantine)"))
        assertTrue(ledger.contains("if (mint.isBlank() || !enforce) return null"))
        assertTrue(bridge.contains("enforceSolanaMintQuarantine = canonicalBefore6522?.assetClass == AssetClass.SOLANA_TOKEN"))
    }
}
