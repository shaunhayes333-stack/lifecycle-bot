package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.ExitLotProof9645
import com.lifecyclebot.engine.truth.CurveReserves7951
import com.lifecyclebot.engine.truth.OnChainDepth8038
import com.lifecyclebot.network.AccountQuiet9729
import com.lifecyclebot.network.CurveTicks7968
import com.lifecyclebot.network.GradTicks8018
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9729 — a held coin's price is as old as the chain says: no older, no newer. The cases are the coins that lost on 25 December. */
class Aate9729PriceClockTest {
    @Test fun `a trade that arrives late does not replace what is known later (4PFY)`() {
        val now = 1_798_170_030_500L
        // the curve account was read at :25; a trade of :12 is heard at :30
        assertEquals(0L, CurveReserves7951.tradeTime9729(1_798_170_012_000L, 1_798_170_025_300L, false, now))
        // a trade of :28 is newer than the read and is filed at the chain's own second, not at :30.5
        assertEquals(1_798_170_028_000L, CurveReserves7951.tradeTime9729(1_798_170_028_000L, 1_798_170_025_300L, false, now))
    }

    @Test fun `trades of one second keep their order and an account read of that second stands`() {
        val s = 1_798_170_028_000L
        val first = CurveReserves7951.tradeTime9729(s, s - 5_000L, true, s + 900)
        val second = CurveReserves7951.tradeTime9729(s, first, true, s + 950)
        assertEquals(s, first); assertEquals(s + 1, second)
        assertEquals(0L, CurveReserves7951.tradeTime9729(s, s + 400, false, s + 950))
        assertEquals("a trade without a chain time is as new as its arrival", s + 950, CurveReserves7951.tradeTime9729(0L, s, true, s + 950))
        assertEquals("a chain clock ahead of the phone is not the future", s + 950, CurveReserves7951.tradeTime9729(s + 9_000, s, true, s + 950))
    }

    @Test fun `silence on an open stream means unchanged, and nothing else does`() {
        val q = AccountQuiet9729()
        assertEquals("not subscribed", 0L, q.holdsThrough(1_000, "a"))
        q.subscribed("a", 500); q.message(5_000)
        assertEquals("read after the subscription, stream still speaking", 5_000L, q.holdsThrough(1_000, "a"))
        assertEquals("a read from before the subscription proves nothing", 0L, q.holdsThrough(400, "a"))
        assertEquals("every account of the pair must be streamed", 0L, q.holdsThrough(1_000, "a", "b"))
        q.changed("a", 6_000); q.message(6_000)
        assertEquals("it moved after the read", 0L, q.holdsThrough(1_000, "a"))
        assertEquals(0L, q.holdsThrough(6_000, "a")); q.message(9_000)
        assertEquals("the new read holds again", 9_000L, q.holdsThrough(6_000, "a"))
        q.ended(); q.message(12_000)
        assertEquals("a dropped connection knows nothing", 0L, q.holdsThrough(6_000, "a"))
    }

    @Test fun `the curve's own last state says it graduated (GCAT)`() {
        val curve = ByteArray(151)
        assertFalse(CurveTicks7968.completed9729(curve))
        curve[48] = 1
        assertTrue(CurveTicks7968.completed9729(curve))
        assertFalse("a short frame says nothing", CurveTicks7968.completed9729(ByteArray(48)))
        assertEquals(GradTicks8018.Lookup9729.GRADUATED, GradTicks8018.lookup9729(graduated = true, curveTrading = true))
        assertEquals(GradTicks8018.Lookup9729.STILL_ON_CURVE, GradTicks8018.lookup9729(graduated = false, curveTrading = true))
        assertEquals(GradTicks8018.Lookup9729.UNKNOWN, GradTicks8018.lookup9729(graduated = false, curveTrading = false))
        assertFalse(GradTicks8018.ownPool9729("", "x")); assertFalse(GradTicks8018.ownPool9729("x", ""))
    }

    @Test fun `a held pool's streamed vaults are kept in order and a broken frame is not a price`() {
        val mint = "HeldVault9729TestMint1111111111111111111111"
        val t = System.currentTimeMillis()
        assertTrue(OnChainDepth8038.noteHeldVaults9729(mint, "Pool9729", 40.0, 5_000_000.0, 40.0, t - 2_000))
        assertFalse("older than the one held", OnChainDepth8038.noteHeldVaults9729(mint, "Pool9729", 90.0, 1_000_000.0, 90.0, t - 9_000))
        assertFalse(OnChainDepth8038.noteHeldVaults9729(mint, "Pool9729", Double.NaN, 5_000_000.0, 40.0, t))
        assertFalse(OnChainDepth8038.noteHeldVaults9729(mint, "Pool9729", 40.0, 0.0, 40.0, t))
        assertTrue(OnChainDepth8038.noteHeldVaults9729(mint, "Pool9729", 20.0, 9_000_000.0, 20.0, t))
    }

    @Test fun `only two providers reading zero close a row whose lot is still booked (Stake)`() {
        assertTrue("signature only, lot open: the row stays", HostWalletTokenTracker.signatureOnlyClose9729(false, true))
        assertFalse(HostWalletTokenTracker.signatureOnlyClose9729(true, true))
        assertFalse(HostWalletTokenTracker.signatureOnlyClose9729(false, false))
        assertFalse(ExitLotProof9645.held9729(null))
    }

    @Test fun `a coin called for a decision with money in its curve is judged, an empty one waits`() {
        assertTrue(FreshLaunchIntake8303.calledForDecision9729("HEARD_NUDGE_9079", 1_063.0))
        assertTrue(FreshLaunchIntake8303.calledForDecision9729(" chain_curve_read_8951 ", 1.0))
        assertFalse(FreshLaunchIntake8303.calledForDecision9729("HEARD_NUDGE_9079", 0.4))
        assertFalse(FreshLaunchIntake8303.calledForDecision9729("HEARD_NUDGE_9079", Double.NaN))
        assertFalse(FreshLaunchIntake8303.calledForDecision9729("DEX_TRENDING", 90_000.0))
    }

    @Test fun aRunProvenByTheCoinsOwnTradesArmsItsPeak() {
        val d = com.lifecyclebot.engine.truth.PositionDisplayTruth8078
        fun p(at: Long, px: Double, src: String, sol: Double = 0.5, seen: Boolean = false) =
            com.lifecyclebot.engine.truth.TradeTape8100.Print8128(at, px, sol, true, src, "", seen)
        val chain = com.lifecyclebot.network.HeliusCurveTape8354.SRC_HELIUS_CURVE_8354
        val ws = com.lifecyclebot.engine.truth.TradeTape8100.SRC_PUMPPORTAL_8285
        val mark = 4.0e-5; val sol = 200.0; val at = mark / sol
        assertTrue(d.tapeAgrees9729(listOf(p(1, at, chain), p(2, at * 1.1, ws)), mark, sol))
        assertFalse("one trade", d.tapeAgrees9729(listOf(p(1, at, chain)), mark, sol))
        assertFalse("the same moment twice", d.tapeAgrees9729(listOf(p(1, at, chain), p(1, at, ws)), mark, sol))
        assertFalse("one feed speaking for itself", d.tapeAgrees9729(listOf(p(1, at, ws), p(2, at, ws)), mark, sol))
        assertFalse("the trades are 23x lower", d.tapeAgrees9729(listOf(p(1, at / 23, chain), p(2, at / 23, ws)), mark, sol))
        assertFalse("a price read is not a trade", d.tapeAgrees9729(listOf(p(1, at, chain, seen = true), p(2, at, chain, seen = true)), mark, sol))
        assertFalse("dust", d.tapeAgrees9729(listOf(p(1, at, chain, 0.001), p(2, at, chain, 0.001)), mark, sol))
        assertFalse("no SOL price", d.tapeAgrees9729(listOf(p(1, at, chain), p(2, at, chain)), mark, 0.0))
    }
}
