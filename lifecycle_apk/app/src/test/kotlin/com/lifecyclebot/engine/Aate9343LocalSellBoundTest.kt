package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9343 — owner: every decision lands in 5 s. 9 Dec report: a sell on the quoted route waited 5.3 s between its balance
 * check and its first quote while the local route, tried first, built nothing (its profit-exit requote asked Jupiter with
 * no budget). The requote is bounded at 1.5 s and a local route that sent nothing names its time in the sell's own path.
 */
class Aate9343LocalSellBoundTest {
    @Test fun theLocalRoutesRequoteIsBoundedAndAMissNamesItsTime() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val f = ex.substringAfter("private fun tryLocalPumpSell9206(").substringBefore("private fun localSellBuild9206(")
        val begin = f.indexOf("com.lifecyclebot.network.ExitQuoteBudget7863.begin(budgetMs = LOCAL_PREFLIGHT_MS_9343)")
        val pre = f.indexOf("preflighted || ProfitExitTruth8163.preflight(ts, reason, tokenUnits, jupiter, releaseLocks = false)")
        assertTrue(begin in 1 until pre)
        assertTrue("the budget closes before any build, simulation or send", f.indexOf("finally { preBudget9343?.close() }") in pre until f.indexOf("PumpLanding8288.prefetchBlockhash8337(wallet)"))
        assertTrue(ex.contains("private val LOCAL_PREFLIGHT_MS_9343 = 1_500L"))
        assertTrue(ex.contains("if (!sent) noteLocalMiss9343(ts, sellTradeKey, (System.nanoTime() - started9343) / 1_000_000L)"))
        assertTrue(ex.contains("LOCAL_ROUTE_NOT_USED_9343 after"))
    }
}
