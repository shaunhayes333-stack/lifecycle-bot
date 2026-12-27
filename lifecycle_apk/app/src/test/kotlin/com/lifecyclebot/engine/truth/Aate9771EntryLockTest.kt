package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.Position
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Lots
import com.lifecyclebot.engine.truth.QuantityInvariantAuthority6500 as Invariant
import java.math.BigInteger
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Regression for 9769, paper MOONSHOT lot 93214:11. A render can span a terminal sale. */
class Aate9771EntryLockTest {
    private val mint = "3V9gresGbdUgRC3WG5tcRBxa4kettjFSqApPmcwipump"
    private val id = "PAPER:$mint:93214:11"
    private val raw = BigInteger("459866390268")
    private val qty = raw.toBigDecimal().movePointLeft(6).toDouble()
    private val cost = 0.107333334
    private val price = 1.4151110361919477E-5
    private val runtime = Position(
        qtyToken = qty, entryPrice = price, entryTime = System.currentTimeMillis(),
        costSol = cost, highestPrice = price, isPaperPosition = true,
        entryPriceSource = "DEXSCREENER_WS", positionId = id,
    )

    @After fun reset() {
        Lots.resetForTest()
        LockedEntryMetrics6634.resetForTest()
        Invariant.resetForTest()
    }

    @Before fun open() {
        reset()
        Lots.setPaperCash(1.0, "9771-test")
        assertEquals(Lots.MutateResult.APPLIED, Lots.openPosition(
            idempotencyKey = "buy-$id", positionId = id, mint = mint, symbol = "3V9gre",
            lane = "MOONSHOT", runId = "9771", entryCostSol = cost, openedQtyRaw = raw,
            tokenDecimals = 6, feesSol = 0.0, paperMode = true,
            entryPriceUsd = price, entryPriceSource = runtime.entryPriceSource,
        ))
        assertTrue(Invariant.isRuntimeOpenEligible6636(mint, runtime))
    }

    private fun close() = Lots.partialSell(
        "sell-$id", id, raw, 0.11173506459227212, cost, 0.0022016883074034016, true,
    )

    @Test fun terminalUnlockBetweenProjectionAndLockCheckDoesNotQuarantineSettlement() {
        val validated = requireNotNull(Lots.getPosition(id))
        assertTrue(Invariant.check(mint, runtime).ok)
        assertEquals(Lots.MutateResult.APPLIED, close())
        assertNull(LockedEntryMetrics6634.read6634(id))
        assertFalse(Invariant.currentEntryLocked9771(validated))
        assertFalse(Invariant.isRuntimeOpenEligible6636(mint, runtime))
        assertFalse(Invariant.isQuarantined(mint))
        assertEquals(Lots.MutateResult.DUPLICATE, close())
        val closed = requireNotNull(Lots.getPosition(id))
        assertEquals(Lots.Lifecycle.CLOSED, closed.lifecycle)
        assertEquals(BigInteger.ZERO, closed.remainingQtyRaw)
        assertEquals(cost, closed.soldCostBasisSol, 0.0)
    }

    @Test fun openLotMissingItsBuyLockStillQuarantines() {
        LockedEntryMetrics6634.unlock6634(id, "test")
        assertFalse(Invariant.isRuntimeOpenEligible6636(mint, runtime))
        assertTrue(Invariant.isQuarantined(mint))
    }

    @Test fun partialSellRequiresFreshProjectionAndKeepsOriginalBuyLock() {
        val before = requireNotNull(Lots.getPosition(id))
        val lock = requireNotNull(LockedEntryMetrics6634.read6634(id))
        assertEquals(Lots.MutateResult.APPLIED, Lots.partialSell(
            "slice-$id", id, raw / BigInteger.valueOf(2), 0.055, cost / 2, 0.001, true,
        ))
        assertFalse(Invariant.currentEntryLocked9771(before))
        assertFalse(Invariant.isQuarantined(mint))
        assertSame(lock, LockedEntryMetrics6634.read6634(id))
        assertTrue(Invariant.isRuntimeOpenEligible6636(mint, runtime.copy(qtyToken = qty / 2, costSol = cost / 2)))
    }

    @Test fun paperWitnessCannotAuthorizeLiveOrAlteredCost() {
        assertFalse(Invariant.isRuntimeOpenEligible6636(mint, runtime.copy(isPaperPosition = false)))
        assertFalse(Invariant.isRuntimeOpenEligible6636(mint, runtime.copy(costSol = cost * 2)))
        assertTrue(Invariant.isQuarantined(mint))
    }
}
