package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntryEconomics8329
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9201 — 37 live buy exec paths (1-2 Dec): 12 PumpPortal-first legs were built and then refused on their curve-sized
 * net before the Jupiter route even started; the real-price-lock sanity quote ran between the route's quote and its build.
 */
class Aate9201BuyPathTimeTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun thePumpRouteIsPricedBeforeItIsBuilt() {
        val ex = src("engine/Executor.kt")
        val pre = ex.indexOf("EntryEconomics8329.pumpPreBuildRefusal9201(")
        val build = ex.indexOf("val pumpBuildStarted8522 = System.currentTimeMillis()")
        val fin = ex.indexOf("EntryEconomics8329.pumpFinalRefusal8521(")
        assertTrue("before the build; the final check stays", pre in 0 until build && build < fin)
        assertTrue(ex.contains("priorityFeeSol.coerceAtLeast(0.0) + 5_000L / 1_000_000_000.0)"))
        val e = src("engine/truth/EntryEconomics8329.kt")
        assertTrue("only the net verdict refuses before the build",
            e.contains("return if (why == \"ENTRY_EXECUTABLE_NET_NONPOSITIVE_8521\") why.also { pumpPreBuildRefused9201.incrementAndGet() } else null"))
        assertTrue(EntryEconomics8329.line9201().contains("refusedBeforeBuild="))
        assertTrue(src("engine/truth/ExecTrace9087.kt").contains("EntryEconomics8329.line9201()"))
        val floor = src("engine/ExecutableEntryFloor8521.kt")
        assertTrue("net falls as the planned fixed cost rises", floor.contains("sellFixedSol, buyExternalPct, maxOf(modeledBuyFixed, plannedBuyFixedSol))"))
    }

    @Test fun theSanityQuoteRunsBesideTheBuild() {
        val ex = src("engine/Executor.kt")
        val start = ex.indexOf("val sanity9201 = sanityQuote9201(jq7325, effectiveSol, ts.mint)")
        val build = ex.indexOf("var txResultLocal = buildBuyTxOrRaydium8089(ts, wallet, sol, tradeKey, executionQuote7688, c, submission8397, intent8198)")
        val read = ex.indexOf("sanity9201.get()")
        // superseded by V5.0.9235 — the simulation is gated (BuySim9235); its place in the order is the same
        val sim = ex.indexOf("var simErr: String? = if (sim9235) jupiter.simulateSwap(txResultLocal.txBase64, wallet.rpcUrl) else null")
        assertTrue(start in 0 until build && build < read && read < sim)
    }

    @Test fun aNewTicketIsANewLeg() {
        val x = com.lifecyclebot.engine.truth.ExecTrace9087
        assertTrue("same ticket: a retry", x.sameDecision9201(1_000L, 1_000L))
        assertTrue("no ticket clock: continues", x.sameDecision9201(1_000L, 0L) && x.sameDecision9201(0L, 2_000L))
        assertTrue("a new final-gate allow is a new decision", !x.sameDecision9201(1_000L, 2_000L))
        assertTrue(src("engine/truth/ExecTrace9087.kt").contains("unfilledBuyLegs9201="))
    }
}
