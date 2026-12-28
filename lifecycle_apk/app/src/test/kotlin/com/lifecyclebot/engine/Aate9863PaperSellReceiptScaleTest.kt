package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PaperFillCore8418
import com.lifecyclebot.engine.truth.PaperQuote9189
import com.lifecyclebot.engine.truth.PaperVenueCost7287
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger

class Aate9863PaperSellReceiptScaleTest {
    @Test fun convertLedgerScaleToExactMintRawWithoutRounding() {
        assertEquals(959_404_073_848L, PaperQuote9189.sellQuoteRaw9863(BigInteger("959404073848000000"), 12, 6))
        assertEquals(959_404_073_848L, PaperQuote9189.sellQuoteRaw9863(BigInteger("959404073848"), 6, 6))
        assertEquals(12_300_000L, PaperQuote9189.sellQuoteRaw9863(BigInteger("123"), 1, 6))
        assertNull(PaperQuote9189.sellQuoteRaw9863(BigInteger("959404073848000001"), 12, 6))
        assertNull(PaperQuote9189.sellQuoteRaw9863(BigInteger.ONE, 6, null))
        assertNull(PaperQuote9189.sellQuoteRaw9863(BigInteger.ZERO, 6, 6))
        assertNull(PaperQuote9189.sellQuoteRaw9863(BigInteger.valueOf(Long.MAX_VALUE), 0, 6))
    }

    @Test fun exactRouteSolIsNotAnEntryUsdPriceRatio() {
        // 100 tokens bought with 1 SOL at $100/SOL, now sold for 1 SOL at $200/SOL.
        // USD doubled but the wallet's SOL principal did not. The quote owns proceeds, not the USD ratio.
        val quote = PaperFillCore8418.closeQuoted9863(1.0, 1.0, 2.0, 1_000_000_000L, 0.25)
        val old = PaperFillCore8418.close8418(1.0, 1.0, 2.0, 0.25, Double.NaN)
        assertEquals(1.0, quote.grossNoFrictionValue, 1e-12)
        assertEquals(1.0 - 0.0025 - PaperVenueCost7287.FIXED_SOL_PER_SIDE, quote.value, 1e-12)
        assertTrue(quote.pnl < 0.0)
        assertTrue(old.pnl > 0.0)
    }

    @Test fun realCatastropheRemainsALossAndRealRunnerRemainsAWin() {
        val loss = PaperFillCore8418.closeQuoted9863(0.107333, 0.000006659919, 0.000001214299, 19_570_029L, 1.25)
        assertEquals(0.019570029, loss.grossNoFrictionValue, 1e-12)
        assertTrue(loss.pnlP < -82.0)
        val runner = PaperFillCore8418.closeQuoted9863(0.1, 0.00001, 0.00004, 400_000_000L, 1.25)
        assertTrue(runner.pnlP > 280.0)
        assertFalse(runner.liquidityCapped)
    }

    @Test fun terminalExecutorUsesQuoteOutAndCanonicalMintDecimals() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val sell = source.substringAfter("val sellQuoteReceipt9545 =").substringBefore("val soldQtyToken6449")
        assertTrue(sell.contains("canonicalTerminalPosition6492.tokenDecimals"))
        assertTrue(sell.contains("sellQuoteReceipt9545.outAmountRaw"))
        assertTrue(sell.contains("PaperFillCore8418.closeQuoted9863("))
        assertTrue(sell.contains("else com.lifecyclebot.engine.truth.PaperFillCore8418.close8418("))
    }
}
