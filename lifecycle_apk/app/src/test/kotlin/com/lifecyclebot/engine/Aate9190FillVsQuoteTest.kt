package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExecTrace9087
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9190 — every live fill is read against the last quote before its send. */
class Aate9190FillVsQuoteTest {
    @Test fun aFillIsReadAgainstItsQuote() {
        assertEquals("1.00", ExecTrace9087.fillVsQuote9190("BUY", 1.0e-5, 1.01e-5, Double.NaN))
        assertEquals("-2.00", ExecTrace9087.fillVsQuote9190("SELL", 0.05, Double.NaN, 0.049))
        assertEquals("no quote", "", ExecTrace9087.fillVsQuote9190("BUY", 0.0, 1.0, Double.NaN))
        assertEquals("a sale with no proceeds read", "", ExecTrace9087.fillVsQuote9190("SELL", 0.05, 1.0, Double.NaN))
        assertEquals("Fill vs Quote (%)", ExecTrace9087.COLUMNS_9087[14]) // V5.0.9311 appends reference provenance after this stable column.
        assertEquals(ExecTrace9087.COLUMNS_9087.size, ExecTrace9087.columns9087(null, 1.0).size)
    }

    @Test fun wired() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
        assertTrue(src("engine/truth/EntryEconomics8329.kt").contains("ExecTrace9087.noteSealedBuyQuote9190(intent, px, approvedPrice, nowMs)"))
        assertTrue(src("engine/LiveTradeLogStore.kt").contains("ExecTrace9087.noteQuote9190(mint, \"SELL\", it / 1_000_000_000.0)"))
        assertTrue(src("engine/TradeJournal.kt").contains("if (isSellLike(e.side)) proceedsSol else Double.NaN)"))
    }
}
