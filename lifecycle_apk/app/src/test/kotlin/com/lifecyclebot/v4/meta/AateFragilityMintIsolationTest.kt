package com.lifecyclebot.v4.meta

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AateFragilityMintIsolationTest {
    private val ai = LiquidityFragilityAI
    private val a = "2DJHA6raumg7j1t5GFxzyYLij3sGoEBBsvs1wSs3pump"
    private val b = "EZcRhw2qmXwdCTTNak4ZLgw4933vsWEqoYtaX6g2qZB8"

    @Before @After fun clearReports() {
        ai.clear()
        CrossTalkFusionEngine.clear()
    }

    // The two TAPP identities are from the same capture. The inputs are synthetic.
    private fun fragile(symbol: String = "TAPP") = ai.analyze(
        market = "MEME", symbol = symbol, id = a, depthUsd = 850.0,
        volume24hUsd = 1000.0, topHolderPct = 55.0, poolAgeDays = 0,
        recentSlippagePct = 2.0, recentWickPcts = listOf(5.0)
    )

    @Test fun missingMintCannotBorrowCriticalReport() {
        val first = fragile()
        assertTrue(first.fragilityScore > 0.8)
        assertEquals(0.1, ai.getFragilityScoreFor(b, "TAPP"), 0.0)
        assertNull(ai.getReportFor(b, "TAPP"))
        assertEquals(1.0, ai.getMaxSafeSizeFor(b, "TAPP"), 0.0)
        assertEquals(0.95, ai.getSafetyMultiplierFor(b, "TAPP"), 1e-9)
        assertTrue(ai.isTradeAllowedFor(b, "TAPP"))
    }

    @Test fun tickerCannotOverwriteAnotherMintIndex() {
        val second = ai.analyze("MEME", "TAPP", id = b, depthUsd = 400000.0)
        val first = fragile(symbol = b)
        assertSame(second, ai.getReportFor(b, ""))
        assertSame(first, ai.getReportFor("", b))
        assertSame(first, ai.getReportFor(a, "TAPP"))
    }

    @Test fun mintHistoryDoesNotUseUnattributedTickerEvents() {
        ai.recordWick("TAPP", 9.0)
        ai.recordBreakout("TAPP", true)
        val second = ai.analyze("MEME", "TAPP", id = b)
        assertEquals(0.0, second.wickFrequency, 0.0)
        assertEquals(0.0, second.failedBreakoutRate, 0.0)
        val legacy = ai.analyze("MEME", "TAPP")
        assertEquals(1.0, legacy.wickFrequency, 0.0)
        assertEquals(1.0, legacy.failedBreakoutRate, 0.0)
    }

    @Test fun knownMintsAndLegacyReadersStillWork() {
        val first = fragile()
        val second = ai.analyze("MEME", "TAPP", id = b, depthUsd = 400000.0)
        assertSame(first, ai.getReportFor(a, "TAPP"))
        assertFalse(ai.isTradeAllowedFor(a, "TAPP"))
        assertSame(second, ai.getReportFor(b, "TAPP"))
        assertTrue(ai.isTradeAllowedFor(b, "TAPP"))
        assertSame(second, ai.getReportFor("", "TAPP"))
        assertSame(second, ai.getReport("TAPP"))
        assertSame(first, ai.getReport(a))
        ai.clear()
        assertNull(ai.getReportFor(a, "TAPP"))
        assertNull(ai.getReportFor("", "TAPP"))
    }
}
