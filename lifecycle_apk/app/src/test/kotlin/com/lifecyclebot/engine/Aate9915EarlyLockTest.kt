package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9915 (R504, amends R229, R289, R100) — owner, 31 Dec: "minimum lock 10-20% gains on early trades", "Build the lock",
 * "you don't treat a 2k market cap fresh launch like you treat a coin at 2 million".
 */
class Aate9915EarlyLockTest {
    private val C = CoinExit9452

    @Test fun theLevelMovesWithTheCoinsOwnR() {
        // a fresh launch's wide moves bank at the band's bottom, a quiet coin's at its top, everything between in between
        assertEquals(13.0, C.lockLevel9915(15.0, 3.0), 1e-9)   // UXK6kw: its stop was -15 %
        assertEquals(13.0, C.lockLevel9915(10.0, 3.0), 1e-9)
        assertEquals(19.0, C.lockLevel9915(7.0, 3.0), 1e-9)
        assertEquals(23.0, C.lockLevel9915(2.0, 3.0), 1e-9)
        assertTrue(C.lockLevel9915(Double.NaN, 3.0).isNaN())
    }

    @Test fun thePartIsWhatItsOwnPullbacksGaveBack() {
        // closes with a 6 % pullback it climbed back over: 6 / 10 net = 0.6
        assertEquals(0.6, C.lockPart9915(listOf(0.0, 5.0, -1.3, 6.0, 7.0), 13.0, 3.0), 0.02)
        assertEquals(0.3, C.lockPart9915(listOf(0.0, 1.0, 2.0, 3.0), 13.0, 3.0), 1e-9)   // only climbs: banks the least
        assertEquals(0.7, C.lockPart9915(listOf(0.0, 10.0, -10.0, 11.0), 13.0, 3.0), 1e-9)
        assertEquals(CoinExit9452.TAKE_FRAC_9452, C.lockPart9915(listOf(1.0), 13.0, 3.0), 1e-9) // too few closes of its own
        assertEquals(4.5, C.lockFloor9915(3.0, 1.5), 1e-9)
        assertEquals(3.5, C.lockFloor9915(3.0, null), 1e-9)
    }

    @Test fun uxk6kwBanksItsPartAndTheRestSellsAtItsFloorNotBreakEven() {
        // R 15, round trip 3 %: level +13 gross (+10 net), floor +4.5 gross with a 1.5 % own move
        val level = C.lockLevel9915(15.0, 3.0); val floor = C.lockFloor9915(3.0, 1.5)
        assertNull(C.decideDoctrine9915(12.0, 12.0, 15.0, false, level, floor, 0.5))
        val part = C.decideDoctrine9915(16.8, 18.8, 15.0, false, level, floor, 0.5)
        assertNotNull(part)
        assertTrue(part!!.first.startsWith("COINEXIT_9452_TAKE_PROFIT_LOCK_9915")); assertEquals(0.5, part.second, 0.0)
        // part banked: its +13.8 net hold rides; the cliff sells the rest at the floor, not at break-even
        assertNull(C.decideDoctrine9915(16.8, 18.8, 15.0, true, level, floor, 0.5))
        val rest = C.decideDoctrine9915(4.0, 18.8, 15.0, true, level, floor, 0.5)!!
        assertTrue(rest.first.startsWith("COINEXIT_9452_STOP_FLOOR_PROFIT_LOCK_9915")); assertEquals(1.0, rest.second, 0.0)
        // the sell door races its routes for both and ranks the floor a hard-risk exit
        assertTrue(com.lifecyclebot.engine.sell.SellRouteRace8083.urgent(part.first, false, false))
        assertTrue(com.lifecyclebot.engine.sell.SellRouteRace8083.urgent(rest.first, false, false))
        assertEquals(ExitTruthArbiter8144.Rank8144.HARD_LOSS, ExitTruthArbiter8144.rankOf8144(rest.first))
        assertEquals(ExitTruthArbiter8144.Rank8144.PROFIT_PARTIAL, ExitTruthArbiter8144.rankOf8144(part.first))
        // its loss side is unchanged
        assertTrue(C.decideDoctrine9915(-15.0, 2.0, 15.0, false, level, floor, 0.5)!!.first.startsWith("COINEXIT_9452_HARD_STOP"))
    }

    @Test fun theProtectedWinnersRestIsNotSoldEarlierThanTheyWere() {
        // the rest's floor sits far under where each was sold by the green floor, so none sells earlier
        val floor = C.lockFloor9915(3.0, 1.5)
        for ((peak, sold) in listOf(26.0 to 21.0, 22.0 to 12.0, 33.0 to 20.0, 108.0 to 56.0)) {   // CBXQ4k, 7zkB5M, 4wDAvK, Gd4z3p
            for (r in listOf(5.0, 10.0, 15.0)) {
                val level = C.lockLevel9915(r, 3.0)
                assertNull("doctrine peak $peak at $sold R $r", C.decideDoctrine9915(sold, peak, r, true, level, floor, 0.5))
            }
        }
        // the floor waits for the lock level: a partial from another layer under it never arms the floor
        assertNull(C.decideDoctrine9915(2.0, 8.0, 15.0, true, 13.0, floor, 0.5))
    }

    @Test fun theOwnLaneTakeIsTheLockAndSellsAtOnce() {
        val r = 10.0
        val t = C.decide9832(13.5, 13.5, r, Double.NaN, false, C.lockLevel9915(r, 3.0), C.lockFloor9915(3.0, 1.0), 0.4)!!
        assertTrue(t.first.startsWith("COINEXIT_9452_TAKE_PROFIT_LOCK_9915")); assertEquals(0.4, t.second, 0.0)
        // after it, the higher of its own trail and the floor binds
        assertTrue(C.decide9832(3.5, 13.5, r, Double.NaN, true, 13.0, 4.0, 0.4)!!.first.startsWith("COINEXIT_9452_STOP_FLOOR_PROFIT_LOCK_9915"))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/CoinExit9452.kt").readText()
        assertTrue(src.contains("if (reason.removePrefix(PREFIX_9452).startsWith(KIND_TRAIL_9452) &&"))
        assertTrue(src.contains("decideDoctrine9915(g, st.peak, st.r, taken, level9915, floor9915, part9915)"))
    }
}
