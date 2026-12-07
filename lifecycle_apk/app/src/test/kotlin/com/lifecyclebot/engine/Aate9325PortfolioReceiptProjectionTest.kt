package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PortfolioReceiptProjection9325 as P
import com.lifecyclebot.engine.truth.PortfolioStore6405 as S
import com.lifecyclebot.engine.truth.PositionGenerationBridge6405
import java.math.BigInteger
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class Aate9325PortfolioReceiptProjectionTest {
    private fun n(v: Long) = BigInteger.valueOf(v)
    private fun row() = S.PositionRow("wallet", "mint", 100L, n(100), n(0), n(20), false, null, null)
    private fun buy() = P.Receipt("wallet", "mint", 100L, 101L, "BUY_VERIFIED", n(100), n(20),
        "LIVE_BUY_LANDED", "sig=BBBBBBBBBBBBBBBB")
    private fun sell(raw: Long = 100L, at: Long = 102L, sig: String = "SSSSSSSSSSSSSSSS") =
        P.Receipt("wallet", "mint", 100L, at, "SELL_VERIFIED", n(raw), n(25), "FULL_SELL_TX_PARSE_OK", "sig=$sig")
    @After fun clear() { PositionGenerationBridge6405.clearForTest() }

    @Test fun exactFullReceiptConsumesOnlyItsMatchedAuxiliaryCheckpoint() {
        val result = P.reconcile(row(), listOf(buy(), sell()))
        assertTrue(result.proved)
        assertEquals(n(100), result.row.soldRaw)
        assertEquals(n(0), result.row.remainingRaw)
        assertEquals("CLOSED_VERIFIED_RECEIPTS_9325", result.row.terminal)
        assertEquals(102L, result.row.terminalAtMs)
        assertEquals(n(20), result.row.entryLamports)
    }

    @Test fun partialReceiptsRestoreTheirSumWithoutClaimingTerminalOrProfit() {
        val result = P.reconcile(row(), listOf(buy(), sell(20), sell(30, 103, "TTTTTTTTTTTTTTTT")))
        assertTrue(result.proved)
        assertEquals(n(50), result.row.soldRaw)
        assertEquals(n(50), result.row.remainingRaw)
        assertNull(result.row.terminal)
        assertNull(result.row.terminalAtMs)
    }

    @Test fun aReplayedReceiptAndItsLongerSignatureAreOneFill() {
        val result = P.reconcile(row(), listOf(buy(), buy(), sell(40), sell(40),
            sell(40, 105, "SSSSSSSSSSSSSSSSaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")))
        assertEquals(n(40), result.row.soldRaw)
        assertNull(result.row.terminal)
    }

    @Test fun conflictingEconomicsUnderOneSignatureDoNotAlterThePriorRow() {
        val result = P.reconcile(row(), listOf(buy(), sell(40), sell(60)))
        assertFalse(result.proved)
        assertEquals("RECEIPT_ID_CONFLICT", result.reason)
        assertEquals(row(), result.row)
    }

    @Test fun sameMintOtherWalletOrGenerationCannotConsumeThisLot() {
        for (other in listOf(sell().copy(wallet = "other-wallet"), sell().copy(generation = 101L), sell().copy(mint = "other-mint"))) {
            val result = P.reconcile(row(), listOf(buy(), other))
            assertFalse(result.proved)
            assertEquals(row(), result.row)
        }
    }

    @Test fun missingBuyOrMismatchedOriginalBasisStaysUnknown() {
        for (events in listOf(listOf(sell()), listOf(buy().copy(raw = n(90)), sell()),
            listOf(buy().copy(lamports = n(21)), sell()))) {
            val result = P.reconcile(row(), events)
            assertFalse(result.proved)
            assertEquals(row(), result.row)
        }
    }

    @Test fun twoDifferentBuyReceiptsDoNotInventACombinedBasis() {
        val result = P.reconcile(row(), listOf(buy(), buy().copy(note = "sig=CCCCCCCCCCCCCCCC"), sell()))
        assertEquals("BUY_RECEIPT_AMBIGUOUS", result.reason)
        assertEquals(row(), result.row)
    }

    @Test fun oversizedSalesAreNotClampedIntoFalseClosure() {
        val result = P.reconcile(row(), listOf(buy(), sell(101)))
        assertEquals("RECEIPTS_EXCEED_ENTRY", result.reason)
        assertEquals(row(), result.row)
    }

    @Test fun unprovedSignatureSourceMalformedRawAndNegativeCashStayUnknown() {
        val bad = listOf(sell().copy(note = "missing"), sell().copy(source = "MARK_ONLY"),
            sell().copy(raw = null), sell().copy(raw = n(0)), sell().copy(lamports = n(-1)))
        bad.forEach {
            val result = P.reconcile(row(), listOf(buy(), it))
            assertFalse(result.proved)
            assertEquals(row(), result.row)
        }
    }

    @Test fun receiptInsertionOrderDoesNotInventChainOrderOrResurrectAConsumedLot() {
        val result = P.reconcile(row(), listOf(sell(at = 99), buy()))
        assertTrue(result.proved)
        assertEquals(n(100), result.row.soldRaw)
        assertEquals("CLOSED_VERIFIED_RECEIPTS_9325", result.row.terminal)
        assertEquals(99L, result.row.terminalAtMs)
    }

    @Test fun noReceiptCanDecreaseAlreadyConsumedRawOrEraseTerminalTruth() {
        val prior = row().copy(soldRaw = n(70), terminal = "OLD_TERMINAL", terminalAtMs = 90L)
        val result = P.reconcile(prior, listOf(buy(), sell(40)))
        assertEquals(prior, result.row)
    }

    @Test fun lateBuyUpsertPreservesClosedAndPartlyConsumedCheckpoint() {
        val closed = row().copy(soldRaw = n(100), terminal = "CLOSED", terminalAtMs = 102L)
        assertEquals(closed, P.merge(closed, row()))
        val partial = row().copy(soldRaw = n(40))
        assertEquals(partial, P.merge(partial, row()))
        assertNull(P.merge(partial, row().copy(entryRaw = n(90))))
        assertNull(P.merge(partial, row().copy(entryLamports = n(21))))
        assertNull(P.merge(partial, row().copy(isPaper = true)))
    }

    @Test fun paperAndUnmatchedHistoricalRowsRemainUnchanged() {
        val paper = row().copy(isPaper = true)
        assertEquals(paper, P.reconcile(paper, listOf(buy(), sell())).row)
        assertEquals(row(), P.reconcile(row(), emptyList()).row)
    }

    @Test fun oldStartupGenerationCannotReplaceANewerLiveGeneration() {
        PositionGenerationBridge6405.set("mint", 200L)
        PositionGenerationBridge6405.set("mint", 100L)
        assertEquals(200L, PositionGenerationBridge6405.get("mint"))
        PositionGenerationBridge6405.set("mint", 300L)
        assertEquals(300L, PositionGenerationBridge6405.get("mint"))
        PositionGenerationBridge6405.clear("mint")
        assertEquals(0L, PositionGenerationBridge6405.get("mint"))
    }
}
