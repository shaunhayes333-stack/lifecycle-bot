package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as C
import com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527
import com.lifecyclebot.engine.truth.ExitReturnBasis9465
import com.lifecyclebot.engine.truth.HeldExitQuote8189 as Q
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078.ProfitReturn9465
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

class BankedRunnerFloorTest {
    private val before = C.Position("lot", "live", "mint", "X", "SHITCOIN", "test", 100L, 0.04,
        BigInteger.valueOf(403), BigInteger.valueOf(403), 0.0, 0.0, 0.0, 0.0003, 0, 0,
        C.Lifecycle.OPEN, 100L, "")
    private val after = before.copy(remainingQtyRaw = BigInteger.valueOf(303), soldCostBasisSol = 0.04 * 100 / 403,
        realizedPnlSol = 0.015 - 0.04 * 100 / 403, realizedProceedsSol = 0.015,
        lifecycle = C.Lifecycle.PARTIALLY_CLOSED, lastMutationMs = 300L)
    private fun receipt(row: C.Position) = CanonicalPartialReceipt8527.fromApplied8527(true, before, row, "confirmed")!!
    private val reason = RunnerBank9499.PREFIX + "200_9"
    private fun mark(now: Double, at: Long, peak: Double = now) =
        ProfitReturn9465(now, peak, at, "mint|lot|90|2|9", ExitReturnBasis9465.NET_SOL_ON_COST,
            unitCost9565 = 0.04 / 403, heldQuote = Q.Quote8189(1.0, at, after.remainingQtyRaw,
                (after.entryCostSol - after.soldCostBasisSol) * (1 + now / 100) + 0.000205,
                lotId9496 = "lot", openedAt9496 = 100, scale9496 = 0))

    @Test fun aNewDoubleAfterBankingRatchetsAndAReversalCanSellOnlyOnce() {
        val lock = BankedRunnerFloor()
        val book = ProfitFloorBook9499()
        fun tick(net: Double, at: Long, peak: Double = net): Long? {
            val p = mark(net, at, peak)
            val base = LiveProfitLock9499.runnerFloor(p)
            val level = maxOf(base, lock.level(p, at, after) ?: base)
            return book.observe("window", at, at, net, peak, level, 3000L)
        }
        assertNull(tick(101.0, 250))
        assertEquals(65.35, book.saved("window")!!, 1e-8)
        lock.confirm(reason, receipt(after), after)
        assertNull(tick(90.0, 350, 101.0))
        assertEquals(65.35, book.saved("window")!!, 1e-8)
        assertNull(tick(115.0, 400))
        assertNull(tick(135.0, 500))
        assertEquals(97.335, book.saved("window")!!, 1e-8)
        assertNull(tick(105.0, 600, 135.0))
        assertEquals(700L, tick(95.0, 700, 135.0))
        assertNull(tick(95.0, 700, 135.0))
        assertNull(tick(165.0, 800))
        assertFalse(book.stillDue("window", 700L, 800L, 800L, 165.0))
        assertTrue(book.saved("window")!! > 97.335)
    }

    @Test fun onlyTheSameCanonicalRemainderAndItsOwnNewQuoteCanRaiseTheLock() {
        val lock = BankedRunnerFloor()
        val p = mark(135.0, 500L)
        val q = p.heldQuote!!
        assertNull(lock.level(p, 500, after))
        lock.confirm(reason, receipt(after), after)
        for (bad in listOf(mark(135.0, 300), mark(99.0, 350), mark(110.0, 500, 135.0),
            p.copy(comparisonKey = "mint|lot|90|2|10"), p.copy(comparisonKey = "mint|other|90|2|9"),
            p.copy(returnBasis = ExitReturnBasis9465.PRICE_RETURN), p.copy(heldQuote = null),
            p.copy(heldQuote = q.copy(observedAtMs = 400)), p.copy(heldQuote = q.copy(lotId9496 = "next")),
            p.copy(heldQuote = q.copy(openedAt9496 = 101)), p.copy(heldQuote = q.copy(rawQty = before.originalQtyRaw)))) {
            assertNull(lock.level(bad, 500, after))
        }
        // R309: only the exact held quote, fresh on its own 20-second clock, may raise the floor.
        assertEquals(97.335, lock.level(p, 5501L, after)!!, 1e-8)
        assertEquals(97.335, lock.level(p, 20500L, after)!!, 1e-8)
        assertNull(lock.level(p, 20501L, after))
        assertNull(lock.level(p, 499L, after))
        assertNull(lock.level(p, 500L, after.copy(lastMutationMs = 301)))
        assertEquals(97.335, lock.level(p, 500L, after)!!, 1e-8)
    }

    @Test fun manualUnconfirmedMisSizedAndUnprofitableSalesCannotQualify() {
        val p = mark(135.0, 500)
        for (row in listOf(after.copy(remainingQtyRaw = BigInteger.valueOf(302)),
            after.copy(realizedPnlSol = -0.01), after.copy(feesSol = 0.02))) {
            val lock = BankedRunnerFloor()
            lock.confirm(reason, receipt(row), row)
            assertNull(lock.level(p, 500, row))
        }
        val lock = BankedRunnerFloor()
        lock.confirm(reason, null, after)
        lock.confirm("MANUAL", receipt(after), after)
        lock.confirm(RunnerBank9499.PREFIX + "301_9", receipt(after), after)
        assertNull(lock.level(p, 500, after))
    }
}
