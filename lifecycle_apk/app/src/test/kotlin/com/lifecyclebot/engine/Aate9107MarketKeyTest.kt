package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneGrade9077
import com.lifecyclebot.engine.truth.MarketCohort8701
import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.MarketKey9107
import com.lifecyclebot.network.PumpMints9105
import com.lifecyclebot.network.QuoteTruth8952
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9107 — every record says which market its coin trades in, and the records that grade decisions keep the markets
 * apart: nothing measured on suffixed SOL-curve coins speaks for a paired coin or a suffix-less one.
 */
class Aate9107MarketKeyTest {
    private val SOL_COIN = "SolMarket9107aaaaaaaaaaaaaaaaaaaaaaaaaaapump"
    private val PAIRED = "PairedMkt9107aaaaaaaaaaaaaaaaaaaaaaaaaaapump"
    private val NO_SUFFIX = "4uA8HhXaoi9AAPa6QWWsSX9AaAsdmssLJQBfNYEXZKXZ"
    private val TSLAX = "XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB"
    private val t0 = 1_800_000_000_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Before fun fresh() { QuoteTruth8952.resetForTest8952(); PumpMints9105.resetForTest9105(); MarketKey9107.resetForTest9107(); LaneGrade9077.resetForTest9077() }
    @After fun back() { QuoteTruth8952.resetForTest8952(); PumpMints9105.resetForTest9105(); MarketKey9107.resetForTest9107(); LaneGrade9077.resetForTest9077() }

    @Test fun aCoinsMarketIsItsQuoteAndItsAddress() {
        assertEquals("PUMP_PAIRED_USDC", MarketKey9107.pairedKey9107(ChainLaunchFeed8179.USDC_8179))
        assertEquals("PUMP_PAIRED_USDT", MarketKey9107.pairedKey9107(ChainLaunchFeed8179.USDT_8179))
        assertEquals("PUMP_PAIRED_COIN", MarketKey9107.pairedKey9107(SOL_COIN))
        assertEquals("PUMP_PAIRED_ASSET", MarketKey9107.pairedKey9107(TSLAX))
        assertEquals("PUMP_PAIRED_UNKNOWN", MarketKey9107.pairedKey9107(null))
        assertEquals("OTHER", MarketKey9107.of9107(NO_SUFFIX))
        assertEquals("PUMP_SOL", MarketKey9107.of9107(SOL_COIN))
        PumpMints9105.confirm9105(NO_SUFFIX, "PROGRAM_TRADE")
        assertEquals("the program vouched for it", "PUMP_SOL_NS", MarketKey9107.of9107(NO_SUFFIX))
        QuoteTruth8952.noteNonSol8952(NO_SUFFIX, QuoteTruth8952.OTHER, Double.NaN, t0)
        assertEquals("PUMP_PAIRED_UNKNOWN", MarketKey9107.of9107(NO_SUFFIX))
        QuoteTruth8952.notePair9106(NO_SUFFIX, TSLAX)
        assertEquals("PUMP_PAIRED_ASSET", MarketKey9107.of9107(NO_SUFFIX))
        assertTrue(MarketKey9107.paired9107("PUMP_PAIRED_ASSET") && !MarketKey9107.paired9107("PUMP_SOL_NS"))
    }

    @Test fun everyResearchRowCarriesItsMarket() {
        val row = "{\"t\":$t0,\"horizonMs\":3600000,\"mint\":\"$SOL_COIN\",\"lane\":\"SHITCOIN\",\"admitted\":true}"
        val stamped = MarketKey9107.stamp9107(row)
        assertEquals("PUMP_SOL", JSONObject(stamped).getString("mkt9107"))
        assertTrue("the ordered head is kept", stamped.startsWith("{\"t\":$t0,\"horizonMs\":3600000,"))
        assertEquals("stamped once", stamped, MarketKey9107.stamp9107(stamped))
        assertTrue(MarketKey9107.statusLine9107().contains("rows{PUMP_SOL=1}"))
        val rows = src("engine/truth/ResearchRows8877.kt")
        assertTrue(rows.contains("if (o.has(\"witness9075\") && o.has(\"verdict9075\")) return market9107(line)"))
        assertTrue(rows.contains("com.lifecyclebot.network.MarketKey9107.stamp9107(line)"))
    }

    @Test fun aPairedCoinIsFiledUnderItsOwnCohort() {
        assertEquals("ORIGIN8701_PUMP_POOL_5K_20K", MarketCohort8701.cohort8701(PAIRED, 12_000.0))
        QuoteTruth8952.noteNonSol8952(PAIRED, QuoteTruth8952.OTHER, Double.NaN, t0)
        assertEquals("where it was minted is unchanged", "PUMP", MarketCohort8701.origin8701(PAIRED))
        assertEquals("PUMP_PAIRED", MarketCohort8701.cohortOrigin9107(PAIRED))
        assertEquals("ORIGIN8701_PUMP_PAIRED_POOL_5K_20K", MarketCohort8701.cohort8701(PAIRED, 12_000.0))
        assertEquals("ORIGIN8701_PUMP_PAIRED_FRESH_POOL_5K_20K", MarketCohort8701.cohortAt8717(PAIRED, 12_000.0, 1.0))
        assertEquals("ORIGIN8701_PUMP_POOL_5K_20K", MarketCohort8701.cohort8701(SOL_COIN, 12_000.0))
        assertTrue(MarketCohort8701.statusLine8701().contains("PUMP_PAIRED{"))
    }

    @Test fun thePairsOutliveARestart() {
        QuoteTruth8952.loadLine9107("$PAIRED $TSLAX")
        QuoteTruth8952.loadLine9107("$SOL_COIN So11111111111111111111111111111111111111112")   // a SOL quote is no pair
        QuoteTruth8952.loadLine9107("garbage")
        assertTrue(QuoteTruth8952.nonSol8952(PAIRED))
        assertEquals(TSLAX, QuoteTruth8952.quoteMintOf9105(PAIRED))
        assertNull(QuoteTruth8952.quoteMintOf9105(SOL_COIN))
        assertTrue(!QuoteTruth8952.nonSol8952(SOL_COIN))
    }

    @Test fun eachLaneIsGradedPerMarket() {
        val g = LaneGrade9077
        fun row(i: Int, mkt: String) = "{\"t\":${t0 + i},\"horizonMs\":3600000,\"mint\":\"Mkt$i${"x".repeat(30)}pump\",\"lane\":\"SHITCOIN\"," +
            "\"admitted\":true,\"cost\":3,\"net\":1,\"reason\":\"NATIVE_READY\",\"mkt9107\":\"$mkt\"}"
        val stop = listOf(t0 to 1.0, t0 + 30_000L to 0.85)
        val target = listOf(t0 to 1.0, t0 + 30_000L to 1.3)
        for (i in 0 until 20) g.stamp9077(row(i, "PUMP_SOL")) { stop.map { (t, p) -> t + i to p } }
        for (i in 20 until 32) g.stamp9077(row(i, "PUMP_PAIRED_ASSET")) { target.map { (t, p) -> t + i to p } }
        val line = g.statusLine9077()
        assertTrue(line, line.contains("| mkt:PUMP_SOL n20 -18.0") && line.contains("| mkt:PUMP_PAIRED_ASSET n12 +22.0"))
        val fixes = ArrayList<DiagnosisBrief8438.Fix8438>()
        g.fixes9080(fixes)
        assertTrue(fixes.any { it.text.startsWith("SHITCOIN loses in market PUMP_SOL on its own exit") })
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("MarketKey9107.statusLine9107()"))
    }
}
