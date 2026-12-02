package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.SellRouteEndpoint8144
import com.lifecyclebot.network.LocalProof9119
import com.lifecyclebot.network.PumpLocalProof9117
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9127 — the regressions found in 9114-9126: a waited ticket is no longer refused for its age (timed from its resume),
 * a sent local build's failure on chain reaches its switch, an exit quote keeps its whole budget, a non-pump coin on a
 * PumpSwap pool sells Jupiter-first again, and a local curve buy no longer waits on a Jupiter probe it ignores.
 */
class Aate9127RegressionFixTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aWaitedTicketIsTimedFromItsClearanceAndNeverRefusedForAge() {
        TicketRetry8327.resetForTests8327()
        assertEquals("a ticket that never resumed has no clearance of its own", 0L, TicketRetry8327.clearedAt9127("never-resumed-9127"))
        val ex = src("engine/Executor.kt")
        assertFalse("no buy is refused for the age of its ticket", ex.contains("\"TICKET_OLDER_THAN_5S_9115\""))
        assertTrue("only a call context older than 15 s is rescored (4151 / 4165)", ex.contains("return nowMs - contextAtMs > 15_000L"))
        assertTrue(ex.contains("PipelineHealthCollector.labelInc(\"BUY_CALLED_PAST_5S_FROM_CLEARANCE_9127\")"))
        val tr = src("engine/TicketRetry8327.kt")
        val i = tr.indexOf("cleared9127[h.attemptId] = System.currentTimeMillis()")
        val j = tr.indexOf("val opened = try { r.run() } catch (_: Throwable) { false }")
        assertTrue("the clearance is stamped after the resume checks and before the re-run", i in 0 until j)
        assertTrue(tr.indexOf("val why = runtimeRefusal8330(h, r)") in 0 until i)
    }

    @Test fun aSentLocalBuildsChainFailureCountsTowardItsSwitch() {
        PumpLocalProof9117.resetForTest9117()
        try {
            repeat(PumpLocalProof9117.PROVEN_AFTER_9117) { PumpLocalProof9117.noteSim9117(null) }
            assertFalse("proven: sent unsimulated", PumpLocalProof9117.mustSimulate9117())
            // superseded by V5.0.9206 — a slippage miss is the market, not the build (Aate9206); was noteChain9127 with the pump slippage code 6002
            PumpLocalProof9117.noteChain9127("custom program error: 0x177b")
            assertTrue("a chain failure drops the proof", PumpLocalProof9117.mustSimulate9117())
            assertTrue(PumpLocalProof9117.enabled9117())
            PumpLocalProof9117.noteChain9127(null)
            repeat(PumpLocalProof9117.OFF_AFTER_9117 - 1) { PumpLocalProof9117.noteChain9127("x") }
            assertTrue("a landed one reset the run", PumpLocalProof9117.enabled9117())
            PumpLocalProof9117.noteChain9127("x")
            assertFalse("three chain failures in a row switch the local build off", PumpLocalProof9117.enabled9117())
            assertTrue(PumpLocalProof9117.statusLine9117().contains("chainFailed=4"))
        } finally { PumpLocalProof9117.resetForTest9117() }
        val p = LocalProof9119("t9127")
        repeat(LocalProof9119.OFF_AFTER_9119) { p.noteChain9127("x") }
        assertFalse(p.enabled())
        val ex = src("engine/Executor.kt")
        assertTrue(ex.contains("if (localSent9127) com.lifecyclebot.network.PumpLocalProof9117.noteChain9127("))
        assertTrue(ex.contains("if (localSellSent9127) com.lifecyclebot.network.PumpLocalProof9117.noteChain9127("))
        assertTrue(ex.contains("if (sent9127) proof.noteChain9127("))
    }

    @Test fun aPumpSwapSellGoesLocalFirstOnlyForAPumpCoin() {
        PumpLocalProof9117.resetForTest9117(); SellRouteEndpoint8144.resetForTest8144()
        try {
            val now = 1_800_000_000_000L
            assertTrue(SellRouteEndpoint8144.pumpPortalFirst8144("Pump9127${"1".repeat(32)}pump", SellRouteEndpoint8144.Venue8144.PUMPSWAP, now))
            assertFalse("any token can have a PumpSwap pool: a non-pump coin sells Jupiter-first",
                SellRouteEndpoint8144.pumpPortalFirst8144("Other9127${"2".repeat(34)}", SellRouteEndpoint8144.Venue8144.PUMPSWAP, now))
        } finally { PumpLocalProof9117.resetForTest9117(); SellRouteEndpoint8144.resetForTest8144() }
    }

    @Test fun aStalePumpMarkTakesTheQuotedRouteInsteadOfEndingTheBuy() {
        val ex = src("engine/Executor.kt")
        assertTrue(ex.contains("if (r != \"BUY_TERMINAL_ENTRY_CHASE_PUMP_MARK_STALE\") return r"))
        assertTrue("a moved price is still terminal", ex.contains("pumpMarkTerminal9127(ts, sealedIntent7835, pumpBuyPlan.solAmount)?.let { buyTerminalFail(it); return false }"))
        assertTrue("the quoted route takes a stale-mark ticket", ex.contains("if (pumpMarkStale9127.remove(ts.mint)) return null"))
    }

    @Test fun aTicketSealedWithoutAMarkIsMeasuredAgainstThePriceItsDecisionSaw() {
        val e = com.lifecyclebot.engine.truth.EntryEconomics8329
        val now = 1_800_000_000_000L
        assertEquals("the seal's own price when there is no mark and no admission price", 0.002 to now - 4_000L,
            e.decisionRef9019(0.0, 0L, null, now, 0.002 to now - 4_000L))
        assertEquals("a mark still wins", 0.003 to now - 1_000L, e.decisionRef9019(0.003, now - 1_000L, null, now, 0.002 to now - 4_000L))
        assertEquals("the admission price still wins over the seal", 0.001 to now - 9_000L,
            e.decisionRef9019(0.0, 0L, 0.001 to now - 9_000L, now, 0.002 to now - 4_000L))
        assertEquals(null, e.decisionRef9019(0.0, 0L, null, now, 0.0 to 0L))
        assertEquals("a ticket with a mark takes no seal price", 0L, e.sealRef9127("any9127", hasMark = true).atMs)
        val g = src("engine/ExecutableOpenGate.kt")
        // superseded by V5.0.9182 — the seal also keeps the coin's own price when it is newer than the mark; was "...sealRef9127(mint, entryMark7096 != null)"
        assertTrue(g.contains("val seal9127 = com.lifecyclebot.engine.truth.EntryEconomics8329.sealRef9127(mint, entryMark7096 != null,"))
        assertTrue(g.contains("sealPriceUsd9127 = seal9127.priceUsd, sealPriceAtMs9127 = seal9127.atMs,"))
    }

    @Test fun theHeliusBucketsStartAtTheirCeilingAndStillHalveOnARealLimit() {
        val g = src("network/HeliusRateGate8191.kt")
        assertTrue(g.contains("val rpc8191 = Bucket8191(\"rpc\", initialRate = 40.0, minRate = 2.0, maxRate = 40.0)"))
        assertTrue(g.contains("val enhanced8191 = Bucket8191(\"enhanced\", initialRate = 10.0, minRate = 1.0, maxRate = 10.0)"))
        val b = com.lifecyclebot.network.HeliusRateGate8191.Bucket8191("t9127", initialRate = 40.0, minRate = 2.0, maxRate = 40.0)
        b.onRateLimited8191(1_000_000L, null)
        assertEquals("a real 429 still halves", 20.0, b.rate8191(), 0.0)
    }

    @Test fun exitsKeepTheirBudgetAndLocalCurveBuysSkipTheProbe() {
        assertTrue(src("network/JupiterApi.kt").contains("deadlineMs = left9116 ?: QuoteHedge9116.DEADLINE_MS_9116,"))
        val ex = src("engine/Executor.kt")
        val local = ex.indexOf("PipelineHealthCollector.labelInc(\"BUY_LOCAL_PUMP_FIRST_9117\")")
        val probe = ex.indexOf("val quotes8369 = if (graduatedPool8369) null else costJupiterQuotes8369(ts)")
        assertTrue("the local curve decision is taken before the Jupiter probe", local in 0 until probe)
    }
}
