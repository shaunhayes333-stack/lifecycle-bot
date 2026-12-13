package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveSliceJournal9491 as Journal
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger
import java.io.File

class Aate9491LiveJournalTest {
    @Test fun displayedSliceAndCumulativeShareAreDistinct() {
        // 50 of 100 already sold. Half of the remainder takes us to 75 percent.
        val row = Journal.project("p", 1, 25.toBigInteger(), 25.toBigInteger(), 100.toBigInteger())
        assertEquals("PARTIAL_SELL", row.side)
        assertEquals("partial_75pct", row.label)
        assertEquals(50.0, row.legPct, 0.0)
        assertEquals(2.5, row.remainingUi, 0.0)
        assertEquals("LIVE_FINALIZED", row.proof)
    }

    @Test fun oneRawUnitIsNotAFullExitEvenAboveDoublePrecision() {
        val whole = BigInteger.TEN.pow(22)
        val part = Journal.project("p", 6, whole - BigInteger.ONE, BigInteger.ONE, whole)
        assertEquals("partial_99pct", part.label)
        assertEquals(99.99, part.legPct, 0.0)
        assertEquals("PARTIAL_SELL", part.side)
        val last = Journal.project("p", 6, BigInteger.ONE, BigInteger.ZERO, whole)
        assertEquals("SELL", last.side)
        assertEquals("FULL_EXIT_100PCT", last.label)
        assertEquals(100.0, last.legPct, 0.0)
    }

    @Test fun juneDisplayedRemainderCannotBeCalledAFullExit() {
        val row = Journal.from("m", "p", 6, 384031.toBigInteger(), 768062.toBigInteger(), null)
        assertEquals("PARTIAL_SELL", row.label)
        assertEquals("LIVE_SIG_CONFIRMED", row.proof)
        assertEquals(33.33, row.legPct, 0.0)
        assertEquals(0.768062, row.remainingUi, 0.0)
    }

    @Test fun absentOrBrokenProofDoesNotInventACumulativeShare() {
        for (basis in listOf(null, BigInteger.ZERO, BigInteger.TEN)) {
            val row = Journal.project("p", 0, BigInteger.TEN, BigInteger.ONE, basis)
            assertEquals("LIVE_SIG_CONFIRMED", row.proof)
            assertEquals("PARTIAL_SELL", row.label)
        }
        val none = Journal.project("p", 0, BigInteger.ZERO, BigInteger.ZERO, BigInteger.TEN)
        assertEquals("LIVE_SIG_CONFIRMED", none.proof)
        assertNotEquals("SELL", none.side)
    }

    @Test fun performanceFeeHasOneOwner() {
        assertEquals(.09, Journal.journalNet(.1,.01,false),1e-10)
        assertEquals(.09, Journal.journalNet(.09,.01,true),1e-10)
        assertEquals(0.0, Journal.journalNet(0.0,.01,true),0.0)
    }

    @Test fun bothLiveWritersRetainTheFillAndItsTrigger() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        for (anchor in listOf("val liveTrade = Trade(journal9491.side,", "remainingQtyToken = journal9491.remainingUi,",
            "tokenDecimals = proof7835.decimals, originalExitReason =", "proofState = journal9491.proof)",
            "recordTrade(ts, liveTrade, netIncludesFee9491 = true)"))
            assertEquals(anchor, 2, ex.split(anchor).size - 1)
    }
}
