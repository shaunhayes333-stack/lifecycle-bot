package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import com.lifecyclebot.engine.cortex.LaneBrainVotes8366
import com.lifecyclebot.engine.cortex.CortexLedger7885

class AateBuildEvidenceTest {
    @Test fun oracleIdentityCannotCrossCandidateLaneOrTradingMode() {
        val receipt = OracleCredit.of("MiNT", "core", "live", 7)!!
        assertTrue(receipt.owns("MiNT", "CORE", "LIVE", 100, 110))
        assertFalse(receipt.owns("MINT", "CORE", "LIVE", 100, 110))
        assertFalse(receipt.owns("MiNT", "CYCLIC", "LIVE", 100, 110))
        assertFalse(receipt.owns("MiNT", "CORE", "PAPER", 100, 110))
        assertFalse(receipt.owns("MiNT", "CORE", "LIVE", 110, 100))
        assertNotEquals(receipt.key(), OracleCredit.of("MiNT", "CORE", "LIVE", 8)!!.key())
        assertNull(OracleCredit.of("MiNT", "CORE", "LIVE", 0))
        assertNull(OracleCredit.of("MiNT", "CORE", "UNKNOWN", 7))
    }

    @Test fun queuedVotersCannotReadAFutureOrAnotherRuntime() {
        val votes = listOf(CortexLedger7885.Vote("LB_CORE_S", doubleArrayOf(1.0), 60.0, setOf("CORE")))
        val store = LaneBrainVotes8366
        val key = store.scopedKey("MiNT", "LIVE", 70)
        store.stamp8366(key, votes, 100)
        assertEquals(votes, store.resolve8366(key, emptyList(), 120, 100))
        assertTrue(store.resolve8366(key, emptyList(), 120, 99).isEmpty())
        assertTrue(store.resolve8366(store.scopedKey("MiNT", "PAPER", 70), emptyList(), 120, 100).isEmpty())
        assertTrue(store.resolve8366(store.scopedKey("MiNT", "LIVE", 71), emptyList(), 120, 100).isEmpty())
        store.resolve8366(key, votes, 120, 100)
        assertTrue(store.resolve8366(key, emptyList(), 101 + store.ttlNow8366()).isEmpty())
    }

    private val s = EntrySignalCredit.Stamp("Mint", "CORE", "LIVE", 7, "SMART_MONEY_PUMP", "tape", "build", 100)
    private val book = EntrySignalCredit()
    private fun bind(pid: String, stamp: EntrySignalCredit.Stamp = s) =
        book.bind(pid, "Mint", "CORE", "LIVE", 7, "attempt-$pid", 105, stamp)
    private fun take(pid: String, mint: String = "Mint", lane: String = "CORE", mode: String = "LIVE",
                     terminal: Boolean = true, at: Long = 106L) = book.take(pid, mint, lane, mode, terminal, at)

    @Test fun aWrongLanePaperOrEarlyCloseCannotConsumeLiveCredit() {
        assertTrue(bind("first"))
        assertNull(take("first", lane = "QUALITY"))
        assertNull(take("first", mint = "mint"))
        assertNull(take("first", mode = "PAPER"))
        assertNull(take("first", terminal = false))
        assertNull(take("first", at = 104))
        assertEquals(s, take("first"))
        assertNull(take("first"))
    }

    @Test fun twoReentriesCannotTradeSignals() {
        val next = s.copy(signal = "NARRATIVE_MOMENTUM")
        assertTrue(bind("A")); assertTrue(bind("B", next))
        assertEquals(next, take("B")); assertEquals(s, take("A"))
        assertFalse(bind("C", s.copy(version = 8)))
        assertFalse(bind("C", s.copy(at = 106)))
        assertFalse(bind("C", s.copy(mode = "PAPER")))
        assertFalse(bind("C", s.copy(lane = "CYCLIC")))
        assertNull(take("C"))
    }

    @Test fun conflictingLandedReceiptsStayUnknown() {
        assertTrue(bind("A")); assertTrue(bind("A"))
        assertFalse(bind("A", s.copy(signal = "OTHER")))
        assertFalse(bind("A"))
        assertNull(take("A"))
    }

    @Test fun weightsAreImmutableAndOneLaneCannotChangeAnother() {
        val one = SignalProfile()
        val changed = one.observe(s.signal, 20.0)
        assertEquals(15.0, one.pump, 0.0)
        assertEquals(16.0, changed.pump, 0.0)
        assertEquals(one, changed.observe(s.signal, -12.0))
        assertEquals(one, one.observe(s.signal, Double.NaN))
        assertFalse(one.copy(narrative = Double.NaN).valid())
    }

    private fun assess(n: Int, pnl: Double, pf: Double, wr: Double, agreement: Double? = null,
                       composite: Double? = null, priced: Boolean = false) =
        FdgBrainChain.evaluate("CORE", 50.0, 60.0, UnifiedPolicyHead.AuthorityTier.LEARNED, 1.03,
            agreement, composite, n, wr, pnl, pf, false, null, false, priced)

    @Test fun bookAloneCannotFlipTheVerdictOrSupplyTheThirdVote() {
        val cold = assess(0, 0.0, 0.0, 0.0)
        assertEquals(cold, assess(10, 0.1, 1.2, 60.0))
        assertEquals(cold, assess(10, -0.1, 0.6, 20.0))
        assertEquals(cold, assess(10, 0.1, 1.2, 60.0, 0.8, null, true))
        assertEquals(2, cold.agreeVotes)
        assertFalse(cold.softenSoftBlocks)
    }

    @Test fun capitalContextNeedsIndependentAlignmentAndAPricedSetup() {
        val noSetup = assess(10, 0.1, 1.2, 60.0, 0.8, 15.0)
        val setup = assess(10, 0.1, 1.2, 60.0, 0.8, 15.0, true)
        assertEquals(3, noSetup.agreeVotes)
        assertEquals(noSetup.verdict, setup.verdict)
        assertEquals(1.0, noSetup.compoundingMultiplier, 0.0)
        assertEquals("COMPOUND", setup.targetMode)
        assertEquals(noSetup, assess(10, Double.NaN, 1.2, 60.0, 0.8, 15.0, true))
    }
}
