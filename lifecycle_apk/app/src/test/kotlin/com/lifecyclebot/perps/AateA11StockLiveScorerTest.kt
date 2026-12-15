package com.lifecyclebot.perps

import com.lifecyclebot.engine.truth.AssetClass
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import java.io.File
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class AateA11StockLiveScorerTest {
    private val qty = BigInteger.valueOf(100)
    private val open = CanonicalPositionAuthority6441.Position(
        "lot", "live", "XsbEhLAtcf6HdfpFZ5xEMdqW8nfAvcsP5bdudRLJzJp", "AAPL", "TOKENIZEDSTOCKS", "entry-signature", 1L, 1.0,
        qty, qty, 0.0, 0.0, 0.0, 0.02, 6, lifecycle = CanonicalPositionAuthority6441.Lifecycle.OPEN,
        lastMutationMs = 1L, quarantineReason = "", assetClass = AssetClass.STOCK,
    )
    private val closed = open.copy(lifecycle = CanonicalPositionAuthority6441.Lifecycle.CLOSED,
        remainingQtyRaw = BigInteger.ZERO, realizedProceedsSol = 0.90)
    private fun score(
        actual: BigInteger? = qty.negate(),
        before: CanonicalPositionAuthority6441.Position = open,
        after: CanonicalPositionAuthority6441.Position = closed,
        applied: Boolean = true, sig: String? = "sell-signature", proceeds: Double = 0.90,
    ) = StockLiveOutcomeA11.confirmedPercent("lot", "AAPL", applied, sig, before, after, actual, proceeds)

    @Test fun exactAfterCostLossAndWinAreNotAnExitMark() {
        assertEquals(-12.0, score()!!, 1e-9)
        assertEquals(28.0, score(proceeds = 1.30, after = closed.copy(realizedProceedsSol = 1.30))!!, 1e-9)
        val partial = open.copy(remainingQtyRaw = BigInteger.valueOf(40), realizedProceedsSol = 0.65)
        val final = closed.copy(realizedProceedsSol = 1.35)
        assertEquals(33.0, score(before = partial, after = final, actual = BigInteger.valueOf(-40), proceeds = 0.70)!!, 1e-9)
    }

    @Test fun missingForeignPartialOrReplayedProofCannotLabel() {
        assertNull(score(actual = null))
        assertNull(score(actual = BigInteger.valueOf(-99)))
        assertNull(score(actual = qty))
        assertNull(score(sig = null))
        assertNull(score(applied = false))
        assertNull(score(after = open))
        assertNull(score(after = closed.copy(mode = "paper")))
        assertNull(score(after = closed.copy(positionId = "another")))
        assertNull(score(after = closed.copy(runId = "replacement")))
        assertNull(score(after = closed.copy(mint = "mint-GBPUSD")))
        assertNull(score(after = closed.copy(realizedProceedsSol = 0.89)))
        assertNotEquals(StockLiveOutcomeA11.entryKey("lot", true), StockLiveOutcomeA11.entryKey("lot", false))
        assertNotEquals(StockLiveOutcomeA11.entryKey("lot", false), StockLiveOutcomeA11.entryKey("another", false))
    }

    @Test fun deskWhitelistCannotBeReplacedByAnotherValidLiveBook() {
        for (desk in DeskLiveOutcomeProofA11.Desk.values()) {
            if (desk.lane == open.lane) continue
            assertNull(score(before = open.copy(lane = desk.lane, assetClass = desk.assetClass),
                after = closed.copy(lane = desk.lane, assetClass = desk.assetClass)))
            assertNull(score(before = open.copy(assetClass = desk.assetClass),
                after = closed.copy(assetClass = desk.assetClass)))
            assertNull(score(before = open.copy(lane = desk.lane), after = closed.copy(lane = desk.lane)))
        }
        assertNull(score(before = open.copy(mode = "paper"), after = closed.copy(mode = "paper")))
    }

    @Test fun realCallerReadsSettledReturnOnlyAndUsesMatchingEntryOwner() {
        val source = File("src/main/kotlin/com/lifecyclebot/perps")
        val metals = source.resolve("TokenizedStockTrader.kt").readText()
        val close = metals.substringAfter("private fun closePosition(").substringBefore("private fun persistTradeToTurso(")
        assertTrue(close.indexOf("exactStockReturnPctA11") in 0 until close.indexOf("PerpsUnifiedScorerBridge.recordClose("))
        assertTrue(close.contains("if (position.isPaper) position.getUnrealizedPnlPct() else null"))
        assertTrue(close.contains("pnlPct = exactReturn"))
        assertTrue(metals.contains("entryOwnerKeyA11 = StockLiveOutcomeA11.entryKey(position.id, position.isPaper)"))
        assertTrue(close.contains("entryOwnerKeyA11 = scorerKeyA11"))
        assertTrue(close.contains("discardScopedEntryA11(scorerKeyA11)"))
        val executor = source.resolve("MarketsLiveExecutor.kt").readText()
        val start = executor.indexOf("exactStockReturnPctA11 = if (traderType")
        assertTrue(start > 0)
        assertTrue(executor.substring(start).contains("closeParse8418?.tokenDeltas?.get(pos.mint)?.rawDelta"))
    }
}
