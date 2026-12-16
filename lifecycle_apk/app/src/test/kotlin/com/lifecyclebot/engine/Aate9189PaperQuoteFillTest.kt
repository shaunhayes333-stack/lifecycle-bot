package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PaperQuote9189
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9189 — paper buys and sells fill at a real Jupiter quote for their exact size (owner: land at the quoted price). */
class Aate9189PaperQuoteFillTest {
    @Test fun aSellQuoteIsAPricePerToken() {
        // 690,148.49456 tokens (6 decimals) quoted at 0.00134 SOL with SOL at $72: $1.40e-7 a token (巴菲特's exit)
        assertEquals(1.3980e-7, PaperQuote9189.sellPx9189(690_148_494_560L, 6, 1_340_000L, 72.0), 1e-10)
        assertTrue(PaperQuote9189.sellPx9189(0L, 6, 1L, 72.0).isNaN())
        assertTrue(PaperQuote9189.sellPx9189(1L, null, 1L, 72.0).isNaN())
        assertTrue(PaperQuote9189.sellPx9189(1L, 6, 1L, 0.0).isNaN())
    }

    @Test fun wired() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        // superseded by V5.0.9197 — a buy without a quote is not bought; was "val effectivePrice = com.lifecyclebot.engine.truth.PaperQuote9189.buy9189(ts.mint, actualSol, ..."
        assertTrue(ex.contains("val quoteReceipt9545 = com.lifecyclebot.engine.truth.PaperQuote9189.buy9189("))
        assertTrue(ex.contains("PaperQuote9189.buyRefusal9545("))
        assertTrue(ex.contains("ts.mint, terminalRemainingRaw6492, terminalDecimals6492, solUsdForImpact7287"))
        assertTrue(ex.contains("val effectivePrice = quoteReceipt9545.priceUsd"))
        assertTrue(ex.contains("price = effectivePrice"))
        assertTrue(ex.contains("exitPriceUsd7032 = effectivePrice"))
        assertTrue(ex.contains("solUsdAtExit7032 = solUsdForImpact7287"))
        assertTrue(ex.contains("PAPER_SELL_PRICE_RECEIPT_9545"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/ExecTrace9087.kt").readText().contains("PaperQuote9189.line9189()"))
    }
}
