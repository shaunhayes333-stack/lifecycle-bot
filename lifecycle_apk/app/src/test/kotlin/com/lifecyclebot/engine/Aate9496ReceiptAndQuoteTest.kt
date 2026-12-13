package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as P
import com.lifecyclebot.engine.truth.HeldExitQuote8189 as Q
import com.lifecyclebot.engine.truth.JournalReceiptCoverage9465 as R
import com.lifecyclebot.engine.truth.JournalTerminal9496
import com.lifecyclebot.engine.truth.EconomicEventSchema6464 as Schema
import com.lifecyclebot.engine.truth.PositionExcursion8082 as X
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

class Aate9496ReceiptAndQuoteTest {
    private val raw = BigInteger.valueOf(3000)
    private val lot = P.Position("p", "live", "m", "M", "QUALITY", "r", 1000L, .05, raw, raw,
        0.0, 0.0, 0.0, 0.0, 6, 6, P.Lifecycle.OPEN, 1000L, "")
    private val q = Q.Quote8189(.005, 77000L, raw, .049)
    private val key = "live|p|1000|FULL_CLOSE"
    private val row = R.Slice(R.Scope("p", "m", "LIVE", 1000L), 2000L, "SELL", "sig",
        "CHAIN_SELL_8422|m|sig", "LIVE_FINALIZED", raw*BigInteger.valueOf(2), raw, BigInteger.ZERO, 6, .025, -.005)
    private val sale = Schema.Sell(2000L, "live", "p", "m", "M", key, false, raw, .025, .02,
        .0, .02, -.005, -20.0, BigInteger.ZERO, .0, confirmedSignature8422 = "sig")

    @Test fun aThreeSecondQuoteCanAdvanceASeventyFourSecondExitWithTheOriginalClock() {
        assertTrue(Q.sameLot9496(lot, lot.copy(), "m", 6))
        assertTrue(Q.eligible9496(q, lot, 80000L, 6000L))
        assertTrue(Q.eligible9496(q.copy(source = "VENUE_RESERVE_POOL"), lot, 80000L, 6000L))
        assertEquals(77000L, q.observedAtMs)
        assertEquals("", q.positionId8521)
        assertFalse(Q.eligible9496(q, lot, 80000L, 77000L))
        assertFalse(Q.eligible9496(q, lot, 80000L, 78000L))
    }

    @Test fun noStaleFutureCappedOrUntrustedObservation() {
        for (bad in listOf(q.copy(observedAtMs = 59999), q.copy(observedAtMs = 80001),
            q.copy(rawQty = raw - BigInteger.ONE), q.copy(priceUsd = Double.NaN),
            q.copy(proceedsSol = null), q.copy(proceedsSol = 0.0), q.copy(source = "HELD_INDICATIVE"))) {
            assertFalse(Q.eligible9496(bad, lot, 80000L, 0L))
        }
        assertFalse(Q.eligible9496(q, lot.copy(openedAtMs = 78000L), 80000L, 0L))
    }

    @Test fun queueCannotFollowAReentryOrPartial() {
        for (bad in listOf(null, lot.copy(positionId = "new"), lot.copy(openedAtMs = 1001L),
            lot.copy(mode = "paper"), lot.copy(mint = "M"), lot.copy(quantityScale = 9),
            lot.copy(lifecycle = P.Lifecycle.CLOSED), lot.copy(remainingQtyRaw = raw - BigInteger.ONE),
            lot.copy(soldCostBasisSol = .05))) assertFalse(Q.sameLot9496(lot, bad, "m", 6))
    }

    @Test fun exactTerminalIncludesTheRemainderOfAnEarlierPartial() {
        val index = JournalTerminal9496(listOf(sale), setOf("sig"))
        assertTrue(index.matches(row, .02, key))
        assertFalse(index.matches(row, .020000001, key))
        assertFalse(index.matches(row, .02, "live|p|1001|FULL_CLOSE"))
        for (bad in listOf(row.copy(side = "PARTIAL_SELL"), row.copy(proof = "LIVE_UNVERIFIED"),
            row.copy(consumedRaw = BigInteger.ONE), row.copy(remainingRaw = BigInteger.ONE),
            row.copy(eventId = "CHAIN_SELL_8422|m|old"), row.copy(soldCostSol = .025000001),
            row.copy(scope = row.scope.copy(mode = "PAPER")), row.copy(scope = row.scope.copy(entryAtMs = 999))))
            assertFalse(index.matches(bad, .02, key))
    }

    @Test fun archivedGapsAndConflictsDoNotBecomeMatches() {
        for (bad in listOf(emptyList(), listOf(sale.copy(partial = true)), listOf(sale.copy(mode = "paper")),
            listOf(sale.copy(mint = "M")), listOf(sale.copy(basisDerived8418 = true)),
            listOf(sale, sale.copy(confirmedSignature8422 = "other")),
            listOf(sale, sale.copy(positionId = "other", partial = true))))
            assertFalse(JournalTerminal9496(bad, setOf("sig")).matches(row, .02, key))
    }

    @Test fun aPartialCannotSeeTheFinalLowOrASecondMarkInTheSameMillisecond() {
        val id = "partial9496"
        X.clearForTest()
        try {
            X.observe(id, 13.6, "T", 636000L)
            X.observe(id, 11.0, "T", 757000L)
            X.observe(id, -15.6, "T", 1084000L)
            assertEquals("635:13.6", X.pathBefore9496(id, 1000L, 757000L))
            assertEquals("", X.pathBefore9496(id, 0L, 757000L))
            assertEquals("", X.pathBefore9496(id, 1000L, 636000L))
            assertEquals("635:13.6;756:11.0;1083:-15.6", X.path9428(id, 1000L))
        } finally { X.clearForTest() }
    }
}
