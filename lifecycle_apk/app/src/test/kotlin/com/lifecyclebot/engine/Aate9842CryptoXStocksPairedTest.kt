package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CurveTruth9352
import com.lifecyclebot.hyperliquid.HlBrain
import com.lifecyclebot.network.PairedBuy9124
import com.lifecyclebot.perps.CryptoTrend8886
import com.lifecyclebot.xstocks.XsDesk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * V5.0.9842 — owner, 29 Dec 2026 03:06 (Brisbane): "start another one solely on the crypto trader. its meant to trade well
 * crypto. all of it. theres already an inbuilt bridge from sol to usd to allow it to trade everything. it also used to trade
 * sol xstocks and other stocks and stopped. same as the "paired coins" on pumpfun. still never touches them".
 * R300 (each crypto coin decides on its own read), R301 (each xStock arms on its own history), R302 (paired curves).
 */
class Aate9842CryptoXStocksPairedTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    // ── R300: the crypto trader ──

    @Test fun aCryptoCoinIsBackedByItsOwnChartBuyersAndPace() {
        // The 29 Dec 01:16 report's reads, coin by coin (cryptoTrend8886 cells: TUFU 11, T1FU 10, T2FU 8, T2F1 4, T0FU 3,
        // TRF0 3, T1F0 2, T0F1 1, TRF1 1): only a rising or reclaiming chart with its own buyers leading backs, at its own pace.
        assertNull(CryptoTrend8886.ownReadRefusal9842("T3F1V1"))
        assertNull("more horizons rising than falling", CryptoTrend8886.ownReadRefusal9842("T2F1V1"))
        assertNull("a down day reclaimed in the last hour and 5 min", CryptoTrend8886.ownReadRefusal9842("TRF1V1"))
        assertEquals("OWN_CHART_NOT_RISING_9842_T1", CryptoTrend8886.ownReadRefusal9842("T1F1V1"))
        assertEquals("OWN_CHART_NOT_RISING_9842_T0", CryptoTrend8886.ownReadRefusal9842("T0F1V1"))
        assertEquals("fewer than two horizons read is not a chart", "OWN_CHART_NOT_RISING_9842_TU", CryptoTrend8886.ownReadRefusal9842("TUFUVU"))
        assertEquals("OWN_SELLERS_LEAD_9842_F0", CryptoTrend8886.ownReadRefusal9842("TRF0V1"))
        assertEquals("no trades in its last 5 min: nobody is buying", "OWN_SELLERS_LEAD_9842_FU", CryptoTrend8886.ownReadRefusal9842("T2FUV1"))
        assertEquals("OWN_VOLUME_UNDER_ITS_DAY_9842_V0", CryptoTrend8886.ownReadRefusal9842("T2F1V0"))
        assertEquals("unknown pace is not filled in", "OWN_VOLUME_UNDER_ITS_DAY_9842_VU", CryptoTrend8886.ownReadRefusal9842("T2F1VU"))
        assertEquals("the 4-letter graded cell alone is not a read", "OWN_READ_MISSING_9842", CryptoTrend8886.ownReadRefusal9842("T2F1"))
        assertEquals("OWN_READ_MISSING_9842", CryptoTrend8886.ownReadRefusal9842(null))
    }

    @Test fun noLaneCellOrStrategyRecordDecidesALiveCryptoEntry() {
        val backing = src("engine/truth/CryptoSpotPaperBacking8788.kt")
        assertTrue(backing.contains("val own = ownRead9842(read)"))
        assertTrue(backing.contains("return classifyAvailability8870(true, true, false, own, admitTimes8788.size, pendingPermits8832.size)"))
        for (gone in listOf("private fun recordBacks8788(", "private fun cellVerdict8886(", "fun effective8886(", "fun effective8910(", "fun record8883("))
            assertFalse(gone, backing.contains(gone))
        // the money bounds stay: four an hour, the -0.1 SOL stop
        assertEquals(4, com.lifecyclebot.engine.truth.CryptoSpotPaperBacking8788.MAX_PER_HOUR_8788)
        assertEquals(0.1, com.lifecyclebot.engine.truth.CryptoSpotPaperBacking8788.LOSS_STOP_SOL_8788, 0.0)
        val alt = src("perps/CryptoAltTrader.kt")
        assertTrue(alt.contains("CryptoTrend8886.READ_9842 to trend8886?.key.orEmpty(),"))
        assertTrue("the tier memory no longer holds a coin its own read backs",
            alt.contains("!CryptoTrend8886.ownReadBacks9842(ownRead9842)"))
        assertTrue("the wallet lock tests the size bought", alt.contains("WalletPositionLock.canOpen(\"CryptoAlt\", requested, balance)"))
        assertFalse(alt.contains("WalletPositionLock.canOpen(\"CryptoAlt\", maxOf(requested, floor), balance)"))
    }

    @Test fun theVolatilityLayerReadsTheStatesTheModuleReturns() {
        val alt = src("perps/CryptoAltTrader.kt")
        assertTrue(alt.contains("val vol9842 = VolatilityRegimeAI.forCoin9838(volKey9842, market.symbol)"))
        assertTrue(alt.contains("VolatilityRegimeAI.VolatilityRegime.ELEVATED, VolatilityRegimeAI.VolatilityRegime.EXTREME ->"))
        assertTrue(alt.contains("if (vol9842.pattern == VolatilityRegimeAI.VolatilityPattern.SQUEEZE) {"))
        assertFalse("no regime named HIGH / LOW / SQUEEZE exists", alt.contains("when (VolatilityRegimeAI.getRegime(market.symbol).name)"))
        assertEquals(setOf("CALM", "NORMAL", "ELEVATED", "EXTREME"),
            com.lifecyclebot.v3.scoring.VolatilityRegimeAI.VolatilityRegime.values().map { it.name }.toSet())
    }

    @Test fun theCryptoLanesDeployedSolIsTheLiveBooks() {
        // 28 Dec 19:11 (live, 0.21 SOL wallet): 98 of 231 live crypto candidates refused on the lock with no live crypto held
        val counted = mapOf("Meme" to 0.03, "CryptoAlt" to 0.12)
        assertEquals(0.0, WalletPositionLock.deployedOf9842(counted, 0.0)["CryptoAlt"]!!, 0.0)
        assertEquals(0.03, WalletPositionLock.deployedOf9842(counted, 0.0)["Meme"]!!, 0.0)
        assertEquals(0.05, WalletPositionLock.deployedOf9842(counted, 0.05)["CryptoAlt"]!!, 0.0)
        assertEquals("an unreadable book keeps the counter", 0.12, WalletPositionLock.deployedOf9842(counted, null)["CryptoAlt"]!!, 0.0)
    }

    // ── R301: xStocks ──

    private fun ownPanel(daily: Double, seed: Int): HlBrain.Panel {
        val r = Random(seed)
        val days = 420
        var p = 100.0
        val close = arrayOf(DoubleArray(days) { p *= 1.0 + daily + r.nextDouble(-0.004, 0.004); p })
        fun nan() = arrayOf(DoubleArray(days) { Double.NaN })
        return HlBrain.Panel(listOf("xs:S$seed"), 0L, close, arrayOf(DoubleArray(days) { 1e6 }), nan(), nan(), nan(), doubleArrayOf(0.006))
    }

    @Test fun eachXStockArmsOnItsOwnHistory() {
        val riser = XsDesk.coinEvalOf9842(HlBrain.evaluate(ownPanel(0.003, 1), 1.0, longOnly = true))
        val faller = XsDesk.coinEvalOf9842(HlBrain.evaluate(ownPanel(-0.003, 2), 1.0, longOnly = true))
        assertTrue("a token whose own second half pays arms itself", riser.armed)
        assertTrue(riser.testDays >= HlBrain.MIN_TEST_DAYS && riser.exposure in 0.0..1.0)
        assertFalse("a falling token does not, whatever the other tokens did", faller.armed)
        assertFalse("an evaluation that could not run is unarmed and flat", XsDesk.coinEvalOf9842(null).armed)
        val evals = mapOf("AAPL" to riser, "TSLA" to faller)
        val live = XsDesk.liveTargets9842(evals)
        assertEquals(setOf("AAPL"), live.keys)
        assertEquals(riser.target * riser.exposure, live.getValue("AAPL"), 1e-12)
        val paper = XsDesk.targetsOf9842(evals)
        assertTrue(paper.values.sum() <= 1.0 + 1e-12)
    }

    @Test fun theDesksRunAndKeepTheirVerdicts() {
        assertTrue(EngineBudget9133.LIVE_LEARNERS_9171.containsAll(setOf("xsDesk", "hlDesk")))
        val xs = src("xstocks/XsDesk.kt")
        assertTrue(xs.contains("evals[sym] = coinEvalOf9842(try { HlBrain.evaluate(own, 1.0, longOnly = true) } catch (_: Throwable) { null })"))
        assertTrue(xs.contains("o.put(\"coinEvals9842\""))
        assertTrue(xs.contains("o.optJSONObject(\"coinEvals9842\")"))
        assertTrue("signing re-checks this coin's own arming", xs.contains("coinEvals9842[symbol]?.armed == true"))
        assertFalse(xs.contains("private var evaluation: HlBrain.Evaluation?"))
    }

    // ── R302: pump.fun paired coins ──

    @Test fun aPairedCurveIsPricedFromItsConvertedRowWhileTokensRemain() {
        // C2mSFCWt (paired with GPRR2u..YvDH), 29 Dec 01:16: qualified at 4.43e-6 USD, ran to 7.25e-6; a paired curve was
        // never priced from its curve here. Its SOL-converted row prices it while its token side says tokens remain.
        val pxSol = 4.43e-6 / 120.0
        assertEquals(pxSol, CurveTruth9352.pick9352(true, true, false, pxSol, 0.0, 0L, pairedProgress = 0.35)!!, 1e-18)
        assertEquals("a print when no row", pxSol, CurveTruth9352.pick9352(true, true, false, 0.0, pxSol, 30_000L, pairedProgress = 0.35)!!, 1e-18)
        assertNull("no token-side reading: not filled in", CurveTruth9352.pick9352(true, true, false, pxSol, 0.0, 0L))
        assertNull("its curve is sold out", CurveTruth9352.pick9352(true, true, false, pxSol, 0.0, 0L, pairedProgress = 1.0))
        assertNull("graduated", CurveTruth9352.pick9352(true, true, true, pxSol, 0.0, 0L, pairedProgress = 0.35))
        assertNull("Mayhem", CurveTruth9352.pick9352(true, true, false, pxSol, 0.0, 0L, mayhem = true, pairedProgress = 0.35))
    }

    @Test fun onlyAPairedBuyInFlightOrHeldHoldsTheNext() {
        val t0 = 1_000_000L
        assertTrue("in flight just after the build", PairedBuy9124.stillHeld9842(t0, t0 + 60_000L, held = false))
        assertFalse("a build never sent or refused no longer holds", PairedBuy9124.stillHeld9842(t0, t0 + 121_000L, held = false))
        assertTrue("a landed, held coin still holds", PairedBuy9124.stillHeld9842(t0, t0 + 60L * 60_000L, held = true))
        assertFalse("forgotten after two hours as before", PairedBuy9124.stillHeld9842(t0, t0 + 121L * 60_000L, held = true))
        val ex = src("engine/Executor.kt")
        assertTrue(ex.contains("LOCAL_PAIRED_BUILD_FAILED_9842_"))
        assertTrue(ex.contains("return paired9842(\"QUOTE_PROGRAM_UNREAD\")"))
        assertTrue(ex.contains("curve.realQuote / 1e9 * f, converted9106 = true)"))
    }
}
