package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5.0.10006 (R518) — TaPQ4u (-7.4 %), 9BjfPi (flat) and AE2i9N (-13.4 %) were sold by the green floor at or under entry
 * (5.0.9998 live). The floor sits one of the coin's own moves above break even and arms only with one more move of room.
 */
class Aate10006FloorRoomTest {
    @Test fun aCoinWithoutRoomHasNoProfitLock() {
        // break-even candidate 0.5, own move 3: needs a peak of 6.5 before the floor arms at 3.5
        assertTrue(LiveProfitLock9499.roomFloor10006(0.5, 6.0, 0.0, 3.0).isNaN())
        assertEquals(3.5, LiveProfitLock9499.roomFloor10006(0.5, 6.5, 0.0, 3.0), 1e-9)
        // a known entry fee lifts the floor with it
        assertEquals(4.5, LiveProfitLock9499.roomFloor10006(0.5, 9.0, 1.0, 3.0), 1e-9)
    }

    @Test fun aHigherFloorAndACoinWithNoMovesOfItsOwnAreUnchanged() {
        // a runner floor above break even + move (40 % of a +30 % peak = 12) stands as it was
        assertEquals(12.0, LiveProfitLock9499.roomFloor10006(12.0, 30.0, 0.0, 3.0), 1e-9)
        assertEquals(0.5, LiveProfitLock9499.roomFloor10006(0.5, 6.0, 0.0, Double.NaN), 1e-9)
        assertTrue(LiveProfitLock9499.roomFloor10006(Double.NaN, 6.0, 0.0, 3.0).isNaN())
    }

    @Test fun gsdyrkStillSellsWhereItDid() {
        // GSdYrk (protected, 31 Dec 23:38): its own 10 s closes about -3.5, -3.3, -0.7, +4.1, +0.9 (moves 0.2, 2.6, 4.8, 3.2: median 2.9);
        // peak +10.1 arms the floor at +3.4, and its path's next mark +0.9 at 50 s crosses it, as the old floor's did
        val move = CoinExit9452.medianSwing9452(listOf(-3.5, -3.3, -0.7, 4.1, 0.9))!!
        val f = LiveProfitLock9499.roomFloor10006(0.5, 10.1, 0.0, move)
        assertTrue(f.isFinite() && f < 4.1 && f > 0.9)
    }
}
