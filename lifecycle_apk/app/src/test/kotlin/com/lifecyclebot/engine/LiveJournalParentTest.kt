package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class LiveJournalParentTest {
    private val buy = Trade("BUY", "live", .02, .01, 100L, mint = "M", positionId = "LIVE:M:g:1",
        tradingMode = "CORE", entryTsMs = 95L, entryRawQty = BigInteger.valueOf(100), entryCostSol = .02, tokenDecimals = 1)
    private val sale = Trade("SELL", "live", .025, .02, 200L, mint = "M", positionId = buy.positionId,
        entryTsMs = 95L, tradingMode = "", tokenDecimals = 1)

    @Test fun refusesForeignReentryMissingParentAndReceivedClockOrBasisConflict() {
        assertSame(buy, LiveJournalParent.matching(sale, buy))
        assertSame(buy, LiveJournalParent.matching(sale.copy(side = "PARTIAL_SELL"), buy))
        for (wrong in listOf(buy.copy(positionId = "LIVE:M:g:2"), buy.copy(mint = "N"), buy.copy(mode = "paper"),
            buy.copy(ts = 201L), buy.copy(entryTsMs = 94L), buy.copy(tokenDecimals = 2), buy.copy(side = "SELL"))) {
            assertNull(LiveJournalParent.matching(sale, wrong))
        }
        assertNull(LiveJournalParent.matching(sale.copy(positionId = ""), buy.copy(positionId = "")))
        assertNull(LiveJournalParent.matching(sale.copy(entryCostSol = .022567), buy))
        assertNull(LiveJournalParent.matching(sale.copy(entryRawQty = BigInteger.ONE), buy))
    }

    @Test fun finalQuantityAfterPartialIsExactRawConsumptionOrUnknown() {
        assertEquals(0.0, LiveJournalParent.consumed(sale), 0.0)
        assertEquals(6.0, LiveJournalParent.consumed(sale.copy(canonicalConsumedRaw = BigInteger.valueOf(60))), 0.0)
        assertEquals(0.0, LiveJournalParent.consumed(sale.copy(canonicalConsumedRaw = BigInteger.valueOf(60), tokenDecimals = -1)), 0.0)
    }

    @Test fun paperJournalUsesItsExistingPath() {
        val paper = buy.copy(mode = "paper")
        assertSame(paper, LiveJournalParent.matching(sale.copy(mode = "paper", positionId = ""), paper))
    }
}
