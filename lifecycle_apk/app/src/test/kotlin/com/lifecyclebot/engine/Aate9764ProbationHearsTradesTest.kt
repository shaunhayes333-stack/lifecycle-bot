package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionBirth8144
import com.lifecyclebot.engine.truth.ChartTurn9727 as turns
import com.lifecyclebot.engine.truth.EarlyProbation9751
import com.lifecyclebot.engine.truth.PromoteFate9346
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** V5.0.9764 — owner, 27 Dec 2026: "a probation coin gets checked when the metrics trigger a move". */
class Aate9764ProbationHearsTradesTest {
    private val t = System.currentTimeMillis()
    private val launch = "ProbHearsLaunch" + "x".repeat(24) + "pump"
    private val older = "ProbHearsOlderCoin" + "y".repeat(24)
    private val woken = ArrayList<String>()

    @Before fun start() { reset(); turns.dispatchGreen = { mint, wake -> woken += mint; wake.taken() } }
    @After fun reset() {
        turns.resetForTest(); EarlyProbation9751.resetForTest(); TradeTape8100.resetForTest8100()
        turns.moneyCame = com.lifecyclebot.engine.truth.ChartDirection9607::moneyCame9751
    }
    private fun buy(mint: String, at: Long, sol: Double, px: Double) { TradeTape8100.note8100(mint, px, sol, true, at); turns.onTrade(mint, at) }

    @Test fun aLaunchParkedByIntakeIsCheckedOnTheTradeThatBringsItsMoney() {
        AdmissionBirth8144.noteCreateFrame8144(launch, t - 50_000L)
        // JCiMtZ's own shape, 27 Dec: 8.7 SOL in its first seconds, then outside buyers; it had no decision
        buy(launch, t - 50_000L, 8.7, 4.6e-8)
        turns.watchProbation9764(launch, t - 40_000L, live = true)
        buy(launch, t - 30_000L, 0.9, 6.1e-8)
        buy(launch, t - 20_000L, 0.8, 6.4e-8)
        assertTrue("1.7 SOL of outside money is not its trigger yet (R233)", woken.isEmpty())
        buy(launch, t - 10_000L, 0.6, 6.7e-8)
        assertEquals("the trade that completes 2 SOL gets the coin its check", listOf(launch), woken)
        buy(launch, t - 9_000L, 0.6, 6.8e-8)
        assertEquals("one check, not one a trade", 1, woken.size)
    }

    @Test fun anOlderCoinIsCheckedWhenThreeBuyersTurnItsTapeGreenAndNotBefore() {
        turns.watchProbation9764(older, t - 300_000L, live = true)
        for (k in 0 until 24) { TradeTape8100.note8100(older, 1e-6, 0.2, k % 2 == 0, t - 280_000L + k * 10_000L); turns.onTrade(older, t - 280_000L + k * 10_000L) }
        assertTrue("flat, two-sided trading is no move", woken.isEmpty())
        for (k in 1..6) buy(older, t - 20_000L + k * 2_000L, 0.8, 1e-6 * (1 + 0.02 * k))
        assertEquals(listOf(older), woken)
    }

    @Test fun paperRegistersNothingAndAnExistingWaitKeepsItsReason() {
        turns.watchProbation9764(older, t, live = false)
        assertTrue(turns.line().contains("waiting=0"))
        AdmissionBirth8144.noteCreateFrame8144(launch, t - 50_000L)
        turns.refused(launch, com.lifecyclebot.engine.truth.ChartDirection9607.EARLY_REASON_9751, t)
        turns.watchProbation9764(launch, t + 5L, live = true)
        assertTrue(turns.line().contains("watchedFromProbation9764=0"))
    }

    @Test fun everyWayIntoProbationRegistersTheCoinAndTheReportNamesIt() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/GlobalTradeRegistry.kt").readText()
        assertEquals("one place makes a probation row", 1, Regex("probation\\[mint] = ProbationEntry\\(").findAll(src).count())
        val body = src.substringAfter("probation[mint] = ProbationEntry(").substringBefore("val reason = when")
        assertTrue(body.contains("ChartTurn9727.watchProbation9764(mint, now)"))
        assertEquals("PROBATION_WATCHED_9764", PromoteFate9346.fateOf9346(null, 1e-7, 5_000.0, 9_000.0, inProbation9764 = true))
        assertEquals("INTAKE_REFUSED_PRICED", PromoteFate9346.fateOf9346(null, 1e-7, 5_000.0, 9_000.0))
    }
}
