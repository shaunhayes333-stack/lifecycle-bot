package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.GrowthLadder9578
import com.lifecyclebot.engine.truth.GrowthLadder9578.Close9578
import com.lifecyclebot.engine.truth.GrowthLadder9578.Index9578
import com.lifecyclebot.engine.truth.GrowthLadder9578.State9578
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9578 R162: the $25 to $1,000,000 growth ladder, coin by coin. */
class Aate9578GrowthLadderTest {
    private fun src(rel: String): String = File("src/main/kotlin/com/lifecyclebot/$rel").readText()
    private val L = GrowthLadder9578

    @Test fun `sixteen doubling rungs run from 25 dollars to one million`() {
        assertEquals(25.0, L.floorUsd9578(0), 1e-9)
        assertEquals(50.0, L.floorUsd9578(1), 1e-9)
        assertEquals(819_200.0, L.floorUsd9578(15), 1e-6)
        assertEquals(1_000_000.0, L.floorUsd9578(16), 1e-6)
        assertEquals(-1, L.rungOf9578(16.02))            // the 15 December 16:29 balance: under the start line
        assertEquals(0, L.rungOf9578(25.0)); assertEquals(0, L.rungOf9578(49.99)); assertEquals(1, L.rungOf9578(50.0))
        assertEquals(15, L.rungOf9578(999_999.0)); assertEquals(16, L.rungOf9578(1_000_000.0))
        assertEquals(25.0, L.nextFloorUsd9578(-1), 1e-9); assertEquals(1_000_000.0, L.nextFloorUsd9578(15), 1e-6)
    }

    @Test fun `earned starts at nothing, one doubling by trades earns full size, a halving returns it`() {
        var i = Index9578()
        assertEquals(0.0, L.earned9578(i), 1e-12)
        i = L.step9578(i, -0.009, 0.2912)                // 6Hwpem, 15 December: -0.009 SOL from a 0.2912 SOL balance
        assertEquals(0.0, L.earned9578(i), 1e-12)        // a loss from the low earns nothing and moves the low with it
        val low = i.idx
        repeat(10) { i = L.step9578(i, 0.0718, 1.0) }    // ten closes of +7.18 % of the balance: one doubling
        assertEquals(2.0, i.idx / low, 0.01); assertEquals(1.0, L.earned9578(i), 0.01)
        repeat(10) { i = L.step9578(i, 0.0718, 1.0) }    // a second doubling keeps full size and lifts the anchor
        assertEquals(1.0, L.earned9578(i), 1e-9); assertEquals(i.idx / 2.0, i.anchor, 1e-9)
        val top = i
        i = L.step9578(top, -0.2929, 1.0)                // a 29.3 % fall: half a rung given back
        assertEquals(0.5, L.earned9578(i), 0.001)
        i = L.step9578(top, -0.5, 1.0)                   // a halving: back to the minimum
        assertEquals(0.0, L.earned9578(i), 1e-9)
        assertEquals(top, L.step9578(top, Double.NaN, 1.0)); assertEquals(top, L.step9578(top, 0.1, 0.0))
    }

    @Test fun `the stake runs from the minimum to the risk size and never leaves that range`() {
        assertEquals(0.0515, L.stake9578(0.50, 0.0515, 0.0), 1e-12)
        assertEquals(0.27575, L.stake9578(0.50, 0.0515, 0.5), 1e-12)
        assertEquals(0.50, L.stake9578(0.50, 0.0515, 1.0), 1e-12)
        assertEquals(0.50, L.stake9578(0.50, 0.0515, 7.0), 1e-12)
        assertEquals(0.027, L.stake9578(0.027, 0.0515, 0.0), 1e-12)   // a risk size under the minimum is not the ladder's to lift
        assertEquals(0.50, L.stake9578(0.50, Double.NaN, 0.3), 1e-12)
        assertTrue(L.stake9578(Double.NaN, 0.05, 0.3).isNaN())
    }

    @Test fun `a lifted stake is cut to a quarter of the coin's own curve and never under the minimum`() {
        assertEquals(0.50, L.depthCut9578(0.50, 0.0515, 2.0), 1e-12)        // 2 SOL of curve carries a 0.5 SOL stake
        assertEquals(0.25, L.depthCut9578(0.50, 0.0515, 1.0), 1e-12)        // 1 SOL of curve carries 0.25
        assertEquals(0.0515, L.depthCut9578(0.50, 0.0515, 0.1), 1e-12)      // a thin curve leaves the minimum
        assertEquals(0.0515, L.depthCut9578(0.0515, 0.0515, 0.1), 1e-12)    // the minimum itself is never cut
        assertEquals(0.50, L.depthCut9578(0.50, 0.0515, null), 1e-12)       // not an active curve, or unread: left as it is
    }

    @Test fun `each seal is remembered by coin and joined to its close, once`() {
        var s = L.observe9578(State9578(), 0.2912, 55.01, 1_000L)
        assertEquals(-1, s.rung); assertEquals(16.02, s.balanceUsd, 0.01)
        val (s1, seal) = L.seal9578(s, "6HwpemMint", "QUALITY", 0.0519, 0.0515, 30.0, 2_000L)
        assertEquals(0.0515, seal.stakeSol, 1e-12); assertEquals(0.0, seal.earned, 1e-12); assertFalse(seal.cut)
        s = L.closed9578(s1, "pump:93061:2", "6HwpemMint", -0.009, 3_000L, 0.000756)
        assertEquals(1, s.closes); assertEquals(0.2822, s.equitySol, 1e-9); assertTrue(s.pending.isEmpty())
        assertEquals(1, s.ledger.size); assertEquals(-0.009, s.ledger[0].pnlSol, 1e-12)
        assertEquals(1, s.stats[-1]!!.closes); assertEquals(0, s.stats[-1]!!.wins)
        assertEquals(s, L.closed9578(s, "pump:93061:2", "6HwpemMint", -0.009, 3_000L, 0.000756))   // the same close again
        val u = L.closed9578(State9578(), "p1", "m", 0.01, 5L, 0.000756)                            // no balance read yet
        assertEquals(1, u.unindexed); assertEquals(1.0, u.index.idx, 1e-12)
        // a climb across the start line moves the rung and the high-water mark
        val up = L.closed9578(L.observe9578(State9578(), 0.44, 55.01, 1L), "p2", "m2", 0.03, 9L, 0.000756)
        assertEquals(0, up.rung); assertEquals(0, up.highRung); assertEquals(9L, up.rungSinceMs)
    }

    @Test fun `the state survives a restart as text and a damaged line costs only itself`() {
        var s = L.observe9578(State9578(), 0.2912, 55.01, 1_000L)
        s = L.seal9578(s, "MintA", "QUALITY", 0.0519, 0.0515, null, 2_000L).first
        s = L.closed9578(s, "posA", "MintA", -0.009, 3_000L, 0.000756)
        s = L.seal9578(s, "MintB", "MOONSHOT", 0.08, 0.0515, 0.25, 4_000L).first
        val text = L.encode9578(s)
        assertEquals(s, L.decode9578(text))
        assertEquals(State9578(), L.decode9578(null)); assertEquals(State9578(), L.decode9578("something else"))
        val damaged = L.decode9578(text.replace("p|4000|MintB", "p|oops|MintB"))
        assertTrue(damaged.pending.isEmpty()); assertEquals(1, damaged.ledger.size); assertEquals(s.index, damaged.index)
    }

    /** The bot's own live trades of 14 and 15 December, in time order: symbol, mint, lane, banked % of the stake. */
    private val trades = listOf(
        Triple(1797141102266L, "AU54v1Ku7KCvRyMX5Zw3CCCAFKJgc5AZqYHH9Eugpump" to "DIP_HUNTER", -1.22),    // peaked +333 %
        Triple(1797183247147L, "5yRkPBvmENw8xZ8ckW2PhTsc4i9PDq1Qn9cwMJksETCH" to "CYCLIC", -13.62),       // ORDILINK, peaked +423 %
        Triple(1797184605495L, "67f88ZPKkuKxbHU5JUPKiGJdGkPGwwWQT47MC6GRHV5Y" to "CORE", 1.57),           // WOMAN, peaked +320 %
        Triple(1797237655145L, "8M8o86wSg5Gsx3VjhmMcBBeWF8cfTKj6b3gD2kDspump" to "TREASURY", -10.53),     // peaked +1,697 %
        Triple(1797244485499L, "8JRGRKFYERVGJk5LGdSqpCcvk6jeAzfQeYKhFR9Apump" to "EXPRESS", 13.62),
        Triple(1797245008999L, "BfYb7sdw9kLajKh4iRdtD4LT2bGgjN5k2MV7mPJ1ETCH" to "CORE", -7.32),          // BCAT, peaked +326 %
        Triple(1797245079222L, "EoyU9NA2VHXwnD3f6DWipSaGWQipsjrDvZnQXJS6pump" to "EXPRESS", -21.94),      // peaked +373 %
        Triple(1797248573440L, "BTbP7QckBbsEqnkynYF4BcmAz8CQAnxYsuPHbtXYpump" to "MOONSHOT", 9.38),       // SCRAP, sold by hand
        Triple(1797248669599L, "BgbZcbdbcdfigFtdqQjYzBSoJMUY8akNhdRMStzPpump" to "QUALITY", -1.93),       // SI-01
        Triple(1797248679637L, "3yEaiiDXzAsvSkEpoksMH6UPMhoMym1bwDTfqyd4pump" to "QUALITY", -5.5),        // BEAT
        Triple(1797249464899L, "7jHGjfwer6d7eMjvPuHJdxpRxsQk7TDZ7BxVyHEFpump" to "CASHGEN", 5.13),        // TWO
        Triple(1797315877403L, "6Hwpem" to "QUALITY", -17.34),                                            // 15 December 16:24
    )
    private fun closes(stake: Double) = trades.map { Close9578(it.first, it.second.first, it.second.second, stake, stake * it.third / 100.0) }

    @Test fun `replayed over the bot's own named trades the ladder never stakes above the bot and holds the minimum until growth is earned`() {
        val fixed = 0.000756
        for (base in listOf(0.0515, 0.0151)) {
            val rows = L.replay9578(closes(0.0515), 25.0 / 55.01, base, fixed, 55.01)
            assertEquals(12, rows.size)
            for (line in L.replayRows9578(rows, 12)) println("base=$base $line")
            assertTrue(rows.all { !it.skipped && it.ladderStakeSol <= it.c.stakeSol + 1e-12 && it.ladderStakeSol >= base - 1e-12 })
            // AU54v1Ku then ORDILINK lost, so the low moved down and nothing was earned before WOMAN
            assertEquals(0.0, rows[2].earned, 1e-12)
            // at the 0.0151 SOL minimum the same twelve closes cost less of the balance than at 0.0515
            if (base < 0.05) assertTrue(rows.last().balanceSol > L.replay9578(closes(0.0515), 25.0 / 55.01, 0.0515, fixed, 55.01).last().balanceSol)
        }
        assertTrue(L.replay9578(closes(0.0515), 25.0 / 55.01, Double.NaN, fixed, 55.01).isEmpty())
        assertTrue(L.replay9578(closes(0.0515), Double.NaN, 0.0515, fixed, 55.01).isEmpty())
    }

    @Test fun `the report rows name the balance, the rung and each coin`() {
        var s = L.observe9578(State9578(), 0.2912, 55.01, 1_000L)
        val line = L.line9578(s)
        assertTrue(line, line.contains("balance=\$16.02 under the \$25 start next=\$25.00 needs=+\$8.98 (+56.07%)"))
        assertTrue(L.line9578(State9578()).contains("no live balance read yet"))
        s = L.closed9578(L.seal9578(s, "MintA", "QUALITY", 0.0519, 0.0515, null, 2_000L).first, "posA", "MintA", -0.009, 3_000L, 0.000756)
        val rows = L.ledgerRows9578(s)
        assertTrue(rows[1], rows[1].contains("MintA QUALITY under the \$25 start earned=0.00 risk size=0.0519 minimum=0.0515 staked=0.0515 banked=-0.0090"))
        assertEquals("rung 1 of 16 (\$25.00 to \$50.00)", L.rungName9578(0))
    }

    @Test fun `the ladder seals the live size in one place and reads no lane record`() {
        val fdg = src("engine/FinalDecisionGate.kt")
        assertTrue(fdg.contains("if (!config.paperMode) com.lifecyclebot.engine.truth.GrowthLadderLive9578.seal9578(ts.mint, lane, riskSized, sealedMinimum8269, cash, solUsd)"))
        assertFalse("the ladder is record only: it never assigns the order size (R162 superseded live, 9713)", fdg.contains("riskSized = com.lifecyclebot.engine.truth.GrowthLadderLive9578.seal9578("))
        assertTrue(fdg.indexOf("GrowthLadderLive9578.seal9578(") < fdg.indexOf("val ceiling8552 = TicketExec8304.sealCeiling8552("))
        val pure = src("engine/truth/GrowthLadder9578.kt")
        val live = src("engine/truth/GrowthLadderLive9578.kt")
        for (banned in listOf("reportTerminalCensus", "groupBy", ".average()", "laneLosses", "ExactStrategyPerformance", "FluidSize"))
            assertFalse(banned, (pure + live).substringAfter("object GrowthLadder").contains(banned))
        assertTrue(live.contains("CanonicalTradeFinalizedBus6450.subscribe"))
        assertTrue(live.contains("CurveReserves7951.realSolIfActive8046(mint)"))
        assertTrue(src("engine/truth/GrowthObjective9512.kt").contains("GrowthLadder9578.START_USD_9578"))
        assertFalse(src("engine/truth/GrowthObjective9512.kt").contains("= 1_000_000.0"))
        assertTrue(src("engine/TradePath9074.kt").contains("GrowthLadderLive9578.line9578()"))
    }
}
