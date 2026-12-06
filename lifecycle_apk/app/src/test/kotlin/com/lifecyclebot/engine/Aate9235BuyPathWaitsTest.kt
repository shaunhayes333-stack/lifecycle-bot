package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9235 — owner, 4 Dec 01:44: "yup remove it unless outright needed" (the buy's pre-send simulation), and the traced
 * waits between the buy call and the send (live BUY call -> send p50 12.4 s): the second Jupiter quote and its 250 ms sleep,
 * up to three quote tries with 1 s / 2 s sleeps, a balance read per leg, the Raydium leg's 5 s token read in front of its
 * build, and a simulator exception read as a pass.
 */
class Aate9235BuyPathWaitsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun buysAreNotSimulatedUnlessTheBuilderIsUnproven() {
        assertFalse("no failing record in a test process: sent without a simulation", BuySim9235.jupiterBuySim9235())
        val ex = src("engine/Executor.kt")
        assertTrue(ex.contains("var simErr: String? = if (sim9235) jupiter.simulateSwap(txResultLocal.txBase64, wallet.rpcUrl) else null"))
        assertTrue(ex.contains("if (!BuySim9235.pumpPortalBuySim9235()) { BuySim9235.notePumpPortalSkipped9235(); return false }"))
        assertTrue("the unproven local builder still simulates", ex.contains("if (com.lifecyclebot.network.PumpLocalProof9117.mustSimulate9117()) {"))
        val jup = src("network/JupiterApi.kt")
        assertTrue("a simulator exception is not a pass", jup.contains("\"RPC error: simulate exception ${'$'}{e.javaClass.simpleName} (timeout / connection: unavailable)\""))
        assertTrue(BuySim9235.statusLine9235().startsWith("buySim9235["))
    }

    @Test fun aBuyTakesOneQuoteAndRetriesAtOnce() {
        val g = src("engine/SlippageGuard.kt")
        assertTrue(g.contains("if (!buyTaker.isNullOrBlank()) return buildResult(q1, q1, inputSol)"))
        assertTrue(g.indexOf("if (!buyTaker.isNullOrBlank()) return buildResult(q1, q1, inputSol)") < g.indexOf("Thread.sleep(QUOTE_DELAY_MS)"))
        assertTrue(g.contains("val maxRetries = if (buy9235) 2 else 3") && g.contains("val baseDelayMs = if (buy9235) 0L else 1000L"))
    }

    @Test fun theBalanceAndTheTokenReadDoNotHoldTheBuy() {
        assertTrue(src("engine/ProcessorAmountPlanner.kt").contains("wallet.planningSolBalance9235()"))
        val w = src("network/SolanaWallet.kt")
        assertTrue(w.contains("fun planningSolBalance9235(): Double") && w.contains("PLAN_BALANCE_TTL_MS_9235 = 30_000L"))
        val ex = src("engine/Executor.kt")
        assertTrue(ex.contains("val preRead9235 = PreBuyRead9163.start {"))
        assertTrue(ex.indexOf("val preRead9235 = PreBuyRead9163.start {") < ex.indexOf("val built = com.lifecyclebot.network.RaydiumSellRoute7311.buildBuy(wallet, ts.mint, lamports, slipBps)"))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("BuySim9235.statusLine9235()"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 340. The buy waits on nothing it does not need (9235)"))
    }
}
