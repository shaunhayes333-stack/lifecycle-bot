package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666 as Buyers
import com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419 as Held
import com.lifecyclebot.engine.truth.RunnerHold9807 as Hold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Normalised price paths and controlled receipts. A supplied high never stands in for a sale. */
class Aate9880MemeExitTest {
    @Test fun anObservedReserveMustMatchTheKnownVenue() {
        assertTrue(Held.sameVenue9880(null, "poolA"))
        assertTrue(Held.sameVenue9880("", "pump.curve"))
        assertTrue(Held.sameVenue9880("poolA", "poolA"))
        assertTrue(Held.sameVenue9880("PUMP.CURVE", "pump.curve"))
        assertFalse(Held.sameVenue9880("poolA", "poola"))
        assertFalse(Held.sameVenue9880("poolA", "pump.curve"))
        assertFalse(Held.sameVenue9880("pump.curve", "poolA"))
    }

    @Test fun aFreshListedMarkDoesNotHideTheNextObservedLoss() {
        val now = 100_000L
        val listed = 1.01
        fun read(venue: Pair<Double,Long>?) =
            CoinExit9452.exitMark9880(listed, listed, now - 900, venue, now - 20_000, now)
        val next = read(0.93 to now)!!
        assertEquals(now, next.second)
        val r = 0.0016935382699256873
        assertNull(CoinExit9452.decideLoss9456((listed - 1.0) * 100, r))
        assertEquals(1.0, CoinExit9452.decideLoss9456((next.first - 1.0) * 100, r)!!.second, 0.0)
        for (bad in listOf(null, 0.8 to now + 1, 0.8 to now - 901, 0.8 to now - 900, Double.NaN to now, 0.0 to now))
            assertEquals(listed to now - 900, read(bad))
        assertEquals(1.04 to now, read(1.04 to now))
        assertNull(CoinExit9452.exitMark9880(1.0, 1.1, now, null, now - 10, now))
        assertNull(CoinExit9452.exitMark9880(null, 1.0, 0, 0.8 to now - 11, now - 10, now))
        assertNull(CoinExit9452.exitMark9880(null, 1.0, 0, 0.8 to now - 5001, now - 10_000, now))
        assertEquals(0.8 to now, CoinExit9452.exitMark9880(null, 1.0, 0, 0.8 to now, now - 10, now))
    }

    // V5.0.9892 (R921) — superseded the 9880 signed-live-timed-only read: the hold reads the coin's own minute as 5.0.9807 did.
    @Test fun theCoinsOwnMinuteHoldsAsIn9807EvenFromUnsignedProviderPrints() {
        Buyers.clearForTest()
        val mint = "Runner9892"
        val t = 100_000L
        fun print(w: String, sol: Double, buy: Boolean, at: Long) =
            Buyers.note(mint, w.repeat(43), sol, buy, at, "", at, at, false, false)
        try {
            // a paper position's flow: provider prints with no signature, no source clock, not the live socket
            print("A", 1.0, true, t - 3_000)
            print("B", 1.0, true, t - 2_000)
            print("C", 1.0, true, t - 1_000)
            assertTrue("three buyers, a buy in 15 s, more bought than sold", Hold.holds(mint, "noPath9892", 10.0, t))
            assertFalse("at or under entry is never held", Hold.holds(mint, "noPath9892", 0.0, t))
            assertFalse("another coin's buyers hold nothing", Hold.holds("Other9892", "noPath9892", 10.0, t))
            // sellers take the lead: the next mark sells
            for (i in 0..3) print("S$i", 2.0, false, t + 100 + i)
            assertFalse(Hold.holds(mint, "noPath9892", 10.0, t + 500))
        } finally { Buyers.clearForTest() }
    }

    @Test fun aKnownEntryChargeOrABrokenHigherLowReleasesTheFloor() {
        val path = listOf(1L to 10f, 2L to 6f, 3L to 11f)
        assertEquals(0.0, Hold.higherLow9807(path,2L), 0.0)
        assertEquals(6.0, Hold.higherLow9807(path,3L), 0.0)
        assertFalse(Hold.holds9807(5.9, Hold.higherLow9807(path), true))
        assertFalse(LiveProfitLock9499.aboveEntry9880(1.30,1.33))
        assertFalse(LiveProfitLock9499.aboveEntry9880(1.33,1.33))
        assertTrue(LiveProfitLock9499.aboveEntry9880(3.2,1.33))
        assertFalse(LiveProfitLock9499.aboveEntry9880(-3.1,0.0))
    }

    @Test fun theWinningQuarterAndTheRemainderStaySeparate() {
        val b = ProfitFloorBook9499()
        val key = "winner|lot"
        assertEquals(0.25, RunnerBank9499.FRACTION, 0.0)
        assertTrue(48.78 >= RunnerBank9499.ARM)
        val floor = GreenFloor8363.floor8370(64.6,0.0)
        assertEquals(41.99, floor, 1e-8)
        fun mark(t: Long, pnl: Double) = b.observe(key,t,t,pnl,64.6,floor,3000)
        assertNull(mark(61_000,64.6))
        assertNull(mark(85_000,45.3))
        assertEquals(94_000L, mark(94_000,24.4))
        b.held9879(key,94_000,94_000)
        assertEquals(94_000L,mark(96_000,21.3))
        assertNull(mark(111_000,57.5))
        assertEquals(floor,b.saved(key)!!,0.0)
        assertNull(b.saved("winner|next"))
    }
}
