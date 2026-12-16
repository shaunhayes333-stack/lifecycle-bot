package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.EmergencySellRoute8308
import com.lifecyclebot.network.PumpLocalProof9117
import com.lifecyclebot.network.PumpLocalTx9117
import com.lifecyclebot.network.PumpRoute9118
import com.lifecyclebot.network.PumpRoute9118.Hop9118
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9206 — owner, 3 Dec: "do the work here", "actually do things properly". Every live report 22 Nov - 3 Dec: the local
 * pump build sent 3 trades in total (1 Dec 02:30: 29 pump-route buy requests, built=1; 115 sell route choices, all Jupiter
 * first). The local build sat inside the PumpPortal functions, behind every rule written for PumpPortal's own remote
 * build. It is now its own route (PUMP_LOCAL), tried first for a pump coin's buy and sell.
 */
class Aate9206LocalRouteFirstTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val pump = "9xQeWvG816bUx9EPjHmaT23yvVM2ZWbrrpZb9PusVFpump"
    private val other = "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr"

    @Test fun aSlippageMissIsTheMarketNotTheBuild() {
        val p = PumpLocalProof9117
        assertTrue("pump 6002 TooMuchSolRequired", p.marketMiss9206("custom program error: 0x1772", amm = false))
        assertTrue("pump 6003 TooLittleSolReceived", p.marketMiss9206("custom program error: 0x1773", amm = false))
        assertTrue("pump 6042 BuySlippageBelowMinTokensOut", p.marketMiss9206("Custom program error: 0x179A", amm = false))
        assertTrue("the pool program's 6004 is ExceededSlippage", p.marketMiss9206("custom program error: 0x1774", amm = true))
        assertFalse("the curve program's 6004 is MintDoesNotMatchBondingCurve: a wrong build", p.marketMiss9206("custom program error: 0x1774", amm = false))
        assertFalse(p.marketMiss9206("custom program error: 0x177b", amm = true))
        assertFalse(p.marketMiss9206(null, amm = true))
        p.resetForTest9117()
        try {
            repeat(p.PROVEN_AFTER_9117) { p.noteSim9117(null) }
            // superseded Aate9127's "0x1772 drops the proof": three launches running past the floor switched the local build off
            repeat(5) { p.noteChain9127("custom program error: 0x1772") }
            assertFalse("a slippage miss on chain does not drop the buy's proof", p.mustSimulate9117())
            assertTrue("nor count toward the off switch", p.enabled9117())
            assertTrue(p.statusLine9206(), p.statusLine9206().contains("slipMiss=5"))
        } finally { p.resetForTest9117() }
    }

    @Test fun aSellIsProvenByItsOwnSimulations() {
        val p = PumpLocalProof9117
        p.resetForTest9117()
        try {
            repeat(p.PROVEN_AFTER_9117) { p.noteSim9117(null) }
            assertFalse(p.mustSimulate9117())
            assertTrue("three clean BUY simulations prove nothing about the sell instruction", p.mustSimulateSell9206())
            repeat(p.PROVEN_AFTER_9117) { p.noteSellSim9206(null, amm = true) }
            assertFalse(p.mustSimulateSell9206())
            p.noteSellSim9206("Simulate failed: custom program error: 0x1774", amm = true)
            assertFalse("a slippage miss in simulation says nothing about the build", p.mustSimulateSell9206())
            p.noteSellChain9206("custom program error: 0x1773", amm = false)
            assertFalse(p.mustSimulateSell9206())
            p.noteSellChain9206("custom program error: 0x177b", amm = false)
            assertTrue("a real chain failure re-arms the sell's simulation", p.mustSimulateSell9206())
            assertFalse("and leaves the buy's proof alone", p.mustSimulate9117())
            repeat(p.OFF_AFTER_9117 - 1) { p.noteSellSim9206("Simulate failed: custom 6000", amm = true) }
            assertFalse("three build failures in a row switch the local build off", p.enabled9117())
            assertFalse(p.sellEligible9206(pump, 1_000L))
        } finally { p.resetForTest9117() }
    }

    @Test fun aMissHoldsTheCoinOffTheLocalRouteAndTheQuotedRoutesSell() {
        val p = PumpLocalProof9117
        p.resetForTest9117()
        try {
            assertTrue(p.sellEligible9206(pump, 1_000L))
            assertFalse("a coin that is not a pump coin has no local route", p.sellEligible9206(other, 1_000L))
            p.noteSellMiss9206(pump, noRoute = false, nowMs = 1_000L)
            assertFalse(p.sellEligible9206(pump, 1_000L + p.SELL_RETRY_MS_9206 - 1L))
            assertTrue(p.sellEligible9206(pump, 1_000L + p.SELL_RETRY_MS_9206))
            p.noteSellMiss9206(pump, noRoute = true, nowMs = 2_000L)
            p.noteSellMiss9206(pump, noRoute = false, nowMs = 3_000L)
            assertFalse("the longer hold stands", p.sellEligible9206(pump, 2_000L + p.NO_ROUTE_MS_9206 - 1L))
            assertTrue(p.sellEligible9206(pump, 2_000L + p.NO_ROUTE_MS_9206))
            assertTrue(p.statusLine9206().contains("sellNoRoute=1") && p.statusLine9206().contains("sellMiss=2"))
        } finally { p.resetForTest9117() }
    }

    @Test fun theSellsOwnDepthIsItsImpact() {
        val curve = PumpLocalTx9117.Curve9117(1_000_000L, 30_000_000_000L, 800_000L, false, false, false, PumpLocalTx9117.WSOL_9117, 0L)
        val hop = Hop9118.Curve(pump, PumpLocalTx9117.WSOL_9117, curve, PumpLocalTx9117.TOKEN_PROGRAM_9117, 800_000L, PumpRoute9118.Global9118(15_000_000L, 0L))
        assertEquals(100.0 * 10_000.0 / 1_010_000.0, PumpRoute9118.sellImpactPct9206(listOf(hop), 10_000L), 1e-9)
        assertEquals(50.0, PumpRoute9118.sellImpactPct9206(listOf(hop), 1_000_000L), 1e-9)
        assertEquals(100.0, PumpRoute9118.sellImpactPct9206(listOf(hop), 0L), 0.0)
    }

    @Test fun theLocalRouteIsPricedAndJudgedAsItself() {
        val route = PumpLocalProof9117.ROUTE_9206
        assertEquals("PUMP_LOCAL", route)
        assertEquals("no route fee", 0.0, CostTrim8151.routeFeePctPerSide8151(route), 0.0)
        assertEquals(route, Costs8369.plannedBuyRoute8369(pumpMint = true, venue = "PUMP_CURVE", chosen = route, jupiterShare = null))
        assertEquals(route, Costs8369.plannedBuyRoute8369(pumpMint = true, venue = "PUMPSWAP", chosen = route, jupiterShare = null, jupiterQuotes = false))
        assertEquals("JUPITER", Costs8369.plannedBuyRoute8369(pumpMint = false, venue = "UNKNOWN", chosen = route, jupiterShare = null))
        assertEquals("its landing record is not PumpPortal's", route, EmergencySellRoute8308.family8308(route))
        assertEquals("PUMPPORTAL", EmergencySellRoute8308.family8308("PUMPPORTAL"))
        val now = 10_000_000L
        val rows = List(3) { PumpLanding8288.Row8288("BUY", route, "EXPIRED_PROVEN", now - 1_000L) }
        assertTrue("a capped local buy that is not landing lifts the pump group's cap", Costs8369.capLandFailing8369(rows, pumpRoute = true, sinceMs = 0L, nowMs = now))
        assertFalse("and is not counted against Jupiter", Costs8369.capLandFailing8369(rows, pumpRoute = false, sinceMs = 0L, nowMs = now))
        assertFalse("nor against PumpPortal's own landing rule", PumpLanding8288.routeAway8288(PumpLanding8288.pumpBuyRate8288(rows, now)))
    }

    @Test fun wired() {
        val ex = src("engine/Executor.kt")
        // BUY: the local build is asked before PumpPortal's landing record and endpoint health are read
        val local = ex.indexOf("val localRoute9118 = try { localPumpBuild9117(ts, wallet, buySol, slipPct, priorityFeeSol) } catch (_: Throwable) { null }")
        val away = ex.indexOf("if (PumpLanding8288.skipPumpPortalBuy8288(ts.mint)) return null")
        assertTrue(local in 0 until away)
        assertTrue(ex.substring(local, away).contains("if (local9117 == null) {"))
        assertTrue(ex.contains("intentId = submission8397?.attemptId ?: owner8418?.intentId.orEmpty(), route = com.lifecyclebot.network.PumpLocalProof9117.ROUTE_9206)"))
        assertTrue(ex.contains("Costs8369.noteBuyRoute8369(ts.mint, com.lifecyclebot.network.PumpLocalProof9117.ROUTE_9206)"))
        assertTrue(ex.contains("proof.inc9117(\"buyNoRead\")") && ex.contains("PumpLocalProof9117.inc9117(\"buyThrew\")"))
        // SELL: the full exit is offered to the local route in the last helper before the quote ladder
        val race = ex.substringAfter("private fun startSellRace8083(").substringBefore("private val localSellSig9206")
        assertTrue(race.contains("if (localSellFirst9206(ts, wallet, reason, confirmedSellUiQty, sellTradeKey, drain, fast)) null"))
        val ladder = ex.substringAfter("private fun skipQuoteLadder8009(").substringBefore("EmergencySellRoute8308.keepAggregator8308")
        assertTrue(ladder.contains("if (localSellSig9206.containsKey(ts.mint)) return true"))
        assertTrue(ex.contains("sig = if (!exitPumpFirst6099) localSigOrSkipNote9206(ts)"))
        assertTrue(ex.contains("localSellSig9206.remove(ts.mint)?.let { return it }"))
        assertTrue(ex.contains("Intent(ts.mint, \"SELL\", tokenUnits, route = proof.ROUTE_9206)"))
        // the slices and the sweep reach it through the one direct-route decision
        val fn = ex.substring(ex.indexOf("private fun shouldTryPumpDirectFirst6099"), ex.indexOf("Executor v3 — SecurityGuard integrated"))
        assertTrue(fn.contains("if (label != \"EXIT\" && com.lifecyclebot.network.PumpLocalProof9117.sellEligible9206(ts.mint)) {"))
        assertTrue(ex.contains("tryLocalPumpSell9206(ts, wallet, tokenUnits ?: 0L, exitReason8168, slipPct, labelTag.contains(\"DRAIN\"), sellTradeKey, traderTag, labelTag, preflighted = true)?.let { return it }"))
        // the dead 4161 freeze is gone from the sell
        assertFalse(ex.contains("if (com.lifecyclebot.engine.ExecutionHealthGuard.shouldDeferDirectRouteSell("))
        assertFalse(ex.contains("SELL_DIRECT_ROUTE_FREEZE_4163"))
        // one read answers a curve coin
        val route = src("network/PumpRoute9118.kt")
        assertTrue(route.contains("PumpLocalTx9117.ata9117(curveKey, mint, PumpLocalTx9117.TOKEN_2022_9117), solPool) + vaultKeys9574)"))   // 9574: the same read also carries the pool vaults
        assertTrue(src("engine/truth/ExecTrace9087.kt").contains("PumpLocalProof9117.statusLine9206()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 312. The local pump route is its own route and it goes first (9206)"))
    }
}
