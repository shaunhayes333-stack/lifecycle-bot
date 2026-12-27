package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.truth.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class EntryQuantityRepairTest {
    private val buy = Trade("BUY", "live", 0.1, 0.02, 120L, sig = "entry", mint = "coin",
        positionId = "lot1", entryTsMs = 100L, entryQtyToken = 8546.320456)
    private val sale = buy.copy(side = "SELL", ts = 240L, sig = "exit", soldQtyToken = 335.154872)
    private val fill = FillLot6386("AATE_PRIMARY_WALLET", buy.mint, buy.sig,
        RawTokenAmount(8546320456L.toBigInteger()), MintDecimals.Known(6, "proof", buy.sig),
        Lamports.of(100000000L), SolPerToken(0.00001), UsdPerToken(0.02), Lamports.ZERO, "QUALITY", 100L)

    @Test fun slicesAndRemainderCannotShrinkEntry() {
        for (mode in listOf("paper", "live", "shadow")) {
            for (q in listOf(7520.762001, 335.154872, 690.403583)) {
                for (side in listOf("PARTIAL_SELL", "SELL")) {
                    val candidate = sale.copy(side = side, mode = mode, soldQtyToken = q)
                    assertNull(EntryQuantityRepair.verifiedQuantity(candidate, buy.copy(mode = mode), fill))
                }
            }
        }
    }

    @Test fun onlyMatchingVerifiedOpeningAmountCanRepairScale() {
        val bad = buy.copy(entryQtyToken = 8.546320456)
        assertEquals(buy.entryQtyToken, EntryQuantityRepair.verifiedQuantity(sale, bad, fill)!!, 0.0)
        for (x in listOf(sale.copy(positionId = "new"), sale.copy(entryTsMs = 99L),
            sale.copy(mode = "paper"), sale.copy(sig = ""), sale.copy(side = "PARTIAL_SELL"),
            sale.copy(mint = "other"), sale.copy(mode = "shadow"), sale.copy(ts = 99L))) {
            assertNull(EntryQuantityRepair.verifiedQuantity(x, bad, fill))
        }
        for (x in listOf(fill.copy(timestamp = 99L), fill.copy(walletAddress = "other"),
            fill.copy(mintAddress = "other"), fill.copy(confirmedBuySignature = "other"),
            fill.copy(decimals = fill.decimals.copy(proofSignature = "other")))) {
            assertNull(EntryQuantityRepair.verifiedQuantity(sale, bad, x))
        }
        assertNull(EntryQuantityRepair.verifiedQuantity(sale, bad.copy(mode = "paper"), fill))
        assertNull(EntryQuantityRepair.verifiedQuantity(sale, bad.copy(entryQtyToken = Double.NaN), fill))
    }

    @Test fun writerIsBoundToTheOpeningSignatureAndPosition() {
        val path = "src/main/kotlin/com/lifecyclebot/engine/Executor.kt"
        val src = listOf(path, "app/$path", "lifecycle_apk/app/$path").map(::File).first { it.exists() }.readText()
        val body = src.substringAfter("if (EntryQuantityRepair.terminal(trade)").substringBefore("PAPER_QTY_HEAL_REVERTED")
        assertTrue(body.contains("EntryQuantityRepair.verifiedQuantity(trade, buy, lot)"))
        assertTrue(body.contains("expectedSignature9508 = buy.sig, expectedPositionId9508 = buy.positionId"))
        assertFalse(src.contains("walletVerifiedQty = sellQty"))
    }
}
