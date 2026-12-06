package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.cortex.LanePlaybook7907
import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.truth.TokenFacts
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.Assert.*
import org.junit.Test

class Aate9302FeatureRevisionsTest {
    @Test fun sameDecisionClockRebuildsOnNewBuyerAndIdentityRepair() {
        val now = 1_800_000L
        val ts = TokenState(mint = "BuyerRevision9302Mint111111111111111111", symbol = "T")
        val frames = DecisionSnapshot9302<Int>()
        var builds = 0
        fun frame() = frames.read(ts.mint, now, { LanePlaybook7907.inputKey8084(ts) }) { ++builds }
        assertEquals(1, frame())
        BuyerFlow8666.note(ts.mint, "", 1.0, true, now, "first9302", now)
        assertEquals(2, frame())
        BuyerFlow8666.note(ts.mint, "buyer", 1.0, true, now, "first9302", now)
        assertEquals(3, frame())
        BuyerFlow8666.note(ts.mint, "buyer", 1.0, true, now, "first9302", now)
        assertEquals(3, frame())
    }

    @Test fun sameDecisionClockRebuildsOnTheActualNewHolderFact() {
        val now = 1_800_000L
        val ts = TokenState(mint = "HolderRevision9302Mint11111111111111111", symbol = "T")
        val frames = DecisionSnapshot9302<Int>()
        var builds = 0
        fun frame() = frames.read(ts.mint, now, { LanePlaybook7907.inputKey8084(ts) }) { ++builds }
        assertEquals(1, frame())
        assertTrue(TokenFacts.writeHolders8798(ts.mint, 50, "TEST", now - 60_000L, now))
        assertEquals(2, frame())
        assertTrue(TokenFacts.writeHolders8798(ts.mint, 80, "TEST", now, now))
        assertEquals(3, frame())
        assertEquals(now, TokenFacts.holderSnapshot9302(ts.mint)!!.observedAtMs)
        assertEquals(80.0, TokenFacts.holderSnapshot9302(ts.mint)!!.value, 0.0)
        assertFalse(TokenFacts.writeHolders8798(ts.mint, 999, "TEST", now - 1L, now))
        assertEquals(3, frame())
    }

    @Test fun everyTapeMutationChangesTheKeyEvenAtTheSameEventClock() {
        val ts = TokenState(mint = "TapeRevision9302Mint1111111111111111111", symbol = "T")
        val at = 1_800_000L
        TradeTape8100.notePrice8169(ts.mint, 1.0, "TEST", at)
        val firstRevision = TradeTape8100.revision9302(ts.mint)
        val firstKey = LanePlaybook7907.inputKey8084(ts)
        TradeTape8100.notePrice8169(ts.mint, 2.0, "TEST", at)
        assertTrue(TradeTape8100.revision9302(ts.mint) > firstRevision)
        assertNotEquals(firstKey, LanePlaybook7907.inputKey8084(ts))
    }
}
