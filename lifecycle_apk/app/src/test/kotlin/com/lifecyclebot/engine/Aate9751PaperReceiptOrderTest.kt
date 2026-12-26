package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.truth.PaperReceiptOrder9751
import java.io.File
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9751PaperReceiptOrderTest {
    // ZECT smoke shape. Only the simulation's debit and raw quantity are needed.
    private val qty = BigInteger("87768433220")
    private val pid = "PAPER:mintZ:run:1"
    private val buy = Trade("BUY", "paper", 0.107333334, 0.00007375, 300L,
        mint = "mintZ", positionId = pid, economicEventId = "attempt1", entryRawQty = qty,
        remainingRawQty = qty, tokenDecimals = 6, feeSol = 0.0005, entryTsMs = 98L)
    private val sale = Trade("SELL", "paper", 0.102, 0.00007332, 200L,
        mint = buy.mint, positionId = pid, economicEventId = "paper_full_${pid}_100", entryTsMs = 100L,
        canonicalConsumedRaw = qty, tokenDecimals = 6, soldCostBasisSol = buy.sol,
        entryPriceSnapshot = buy.price, grossProceedsSol = 0.102, feeSol = 0.0001)

    private fun ordered(vararg rows: Trade): List<Trade> =
        rows.toMutableList().also { PaperReceiptOrder9751.restore(it) }

    @Test fun shutdownSaleBeforeDelayedBuyRestoresOneLotAndKeepsTheOriginalFees() {
        val other = buy.copy(positionId = "PAPER:mintZ:run:2", economicEventId = "attempt2", ts = 250)
        val rows = ordered(sale, other, buy)
        assertSame(buy, rows[0])
        assertSame(other, rows[1])
        assertSame(sale, rows[2])
        assertEquals(300L, rows.first().ts)
        assertEquals(0.0005, rows.first().feeSol, 0.0)
        assertEquals(rows, ordered(*rows.toTypedArray()))
    }

    @Test fun sameMillisecondAndChronologicalReceipts() {
        val tied = buy.copy(ts = sale.ts)
        assertEquals(listOf(tied, sale), ordered(sale, tied))
        val early = buy.copy(ts = 120)
        assertEquals(listOf(early, sale), ordered(early, sale))
    }

    @Test fun recoveryAndPartialHistoryAreUntouched() {
        assertEquals(listOf(sale), ordered(sale))
        val partial = sale.copy(side = "PARTIAL_SELL", economicEventId = "partial")
        assertEquals(listOf(partial, buy), ordered(partial, buy))
        val add = buy.copy(economicEventId = "attempt3")
        for (third in listOf(partial, add, sale, buy, buy.copy(side = "QTY_RECONCILE"))) {
            assertEquals(listOf(sale, buy, third), ordered(sale, buy, third))
        }
    }

    @Test fun rejectInexactIdentitySizeBasisAndGeneration() {
        for (bad in listOf(sale.copy(mint = "mintz"), sale.copy(mode = "live"),
            sale.copy(positionId = pid + "0"), sale.copy(economicEventId = "paper_full_other_100"),
            sale.copy(economicEventId = "paper_full_${pid}_201"), sale.copy(tokenDecimals = 9),
            sale.copy(canonicalConsumedRaw = qty - BigInteger.ONE), sale.copy(remainingRawQty = BigInteger.ONE),
            sale.copy(soldCostBasisSol = buy.sol + 0.000000001))) {
            assertEquals(listOf(bad, buy), ordered(bad, buy))
        }
        for (bad in listOf(buy.copy(mode = "live"), buy.copy(economicEventId = ""),
            buy.copy(reason = "CROSS_ASSET_CANONICAL_OPEN_6659"), buy.copy(feeSol = Double.NaN))) {
            assertEquals(listOf(sale, bad), ordered(sale, bad))
        }
    }

    @Test fun nativeIndexStillExcludesProjections() {
        val legacy = buy.copy(reason = "CROSS_ASSET_CANONICAL_OPEN_6659")
        assertTrue(PaperReceiptOrder9751.restore(mutableListOf(legacy)).isEmpty())
        assertEquals(setOf(pid), PaperReceiptOrder9751.restore(mutableListOf(legacy, buy)))
    }

    @Test fun stampAfterDebitBeforePublicationAndOrderBeforeRecovery() {
        val root = File("src/main/kotlin/com/lifecyclebot/engine")
        val src = root.resolve("Executor.kt").readText()
        val debit = src.indexOf("ledgerDebited6485 = true")
        val time = src.indexOf("paperFillAt9751 = System.currentTimeMillis()", debit)
        val publish = src.indexOf("mirrorBuyFill(", debit)
        assertTrue(debit >= 0 && time > debit && time < publish)
        assertTrue(src.indexOf("timestampMs = paperFillAt9751", publish) > publish)
        assertTrue(src.indexOf("ts = paperFillAt9751", publish) > publish)
        val replay = root.resolve("truth/JournalEconomicReplay6619.kt").readText()
        val order = replay.indexOf("PaperReceiptOrder9751.restore(rows)")
        assertTrue(order > 0 && order < replay.indexOf("val recoverableSide7078"))
    }
}
