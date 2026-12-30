package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CoinRecord9909
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9918 (R607) — the curve's depth is the chain's own last statement of its reserves (a decoded trade event at its chain
 * second, or an account read), kept in the coin's record in the chain's order; a phone-stamped stream frame never writes it.
 */
class Aate9918ChainReservesTest {
    private val t0 = 1_798_572_206_000L
    @Before fun clean() { CoinRecord9909.resetForTest9909() }
    @After fun after() { CoinRecord9909.resetForTest9909() }
    private fun src(p: String) = sequenceOf("src/main/kotlin/com/lifecyclebot/$p", "app/src/main/kotlin/com/lifecyclebot/$p").map(::File).first { it.exists() }.readText()

    @Test fun theNewestChainStatementWinsInTheChainsOwnOrder() {
        val m = "Ck1sZx9918"
        val at = LongArray(1)
        assertTrue(CoinRecord9909.reservesReal9918(m, at).isNaN())
        CoinRecord9909.reserves9918(m, 10.9, 40.9, 787e6, t0 + 1_000L)       // the dev buy's event
        CoinRecord9909.reserves9918(m, 0.0, 30.0, 1.073e9, t0)              // the create's state, heard late: older on the chain
        assertEquals(10.9, CoinRecord9909.reservesReal9918(m, at), 0.0)
        assertEquals(t0 + 1_000L, at[0])
        CoinRecord9909.reserves9918(m, 12.4, 42.4, 759e6, t0 + 1_000L)       // a second trade in the same chain second follows it
        assertEquals(12.4, CoinRecord9909.reservesReal9918(m, at), 0.0)
        CoinRecord9909.reserves9918(m, 11.0, 41.0, 785e6, t0 + 3_000L)       // a sell later
        assertEquals(11.0, CoinRecord9909.reservesReal9918(m), 0.0)
        CoinRecord9909.reserves9918(m, Double.NaN, 41.0, 785e6, t0 + 4_000L)
        CoinRecord9909.reserves9918(m, -1.0, 41.0, 785e6, t0 + 4_000L)
        assertEquals("a reading that is not a number changes nothing", 11.0, CoinRecord9909.reservesReal9918(m), 0.0)
    }

    @Test fun theLanesReadTakesTheChainStatementFirstAndTheBuyFloorOnlyWithoutIt() {
        val lt = src("engine/truth/LiquidityTruth8037.kt").substringAfter("private fun buyFloor9912(").substringBefore("const val CHAIN_FRESH_MS_9918")
        assertTrue(lt.indexOf("CoinRecord9909.reservesReal9918(mint, at)") in 0 until lt.indexOf("CoinRecord9909.curveBuyFloorSol9912(mint, readAt, at)"))
        assertTrue(lt.contains("at[0] >= readAt || (CurveReserves7951.phoneStampedFrame9918(mint) && now - at[0] in 0L..CHAIN_FRESH_MS_9918)"))
        for (f in listOf("network/HeliusCurveTape8354.kt", "network/ChainLaunchFeed8179.kt")) {
            val s = src(f)
            val note = s.indexOf("CurveReserves7951.noteChainReserves9918(mint, ev.virtualSol, ev.virtualTokens,")
            assertTrue("$f files the event's reserves before the store's newest-row rule", note in 0 until s.indexOf("CurveReserves7951.tradeAt9729(mint,", note))
        }
        val cr = src("engine/truth/CurveReserves7951.kt")
        assertTrue(cr.contains("if (!byTrade9729) noteChainReserves9918(mint, virtualSol, virtualTokens, realSol, atMs, converted9106)"))
        assertTrue(cr.substringAfter("fun noteFrame7951(").substringBefore("fun noteAccount7951(").contains("noteChainReserves9918").not())
    }
}
