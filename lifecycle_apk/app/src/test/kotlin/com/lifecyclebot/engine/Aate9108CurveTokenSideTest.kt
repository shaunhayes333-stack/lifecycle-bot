package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.market.MemeMeta7973
import com.lifecyclebot.engine.truth.CurveProgress9108
import com.lifecyclebot.engine.truth.SignalTape8828
import com.lifecyclebot.network.QuoteTruth8952
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9108 — a curve is measured on its token side (the same for every quote asset), and graduation is the chain's, never
 * a market-cap level.
 */
class Aate9108CurveTokenSideTest {
    private val SOL_COIN = "TokSide9108aaaaaaaaaaaaaaaaaaaaaaaaaaaaapump"
    private val PAIRED = "TokPair9108aaaaaaaaaaaaaaaaaaaaaaaaaaaaapump"
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Before fun fresh() { CurveProgress9108.resetForTest9108(); QuoteTruth8952.resetForTest8952() }
    @After fun back() { CurveProgress9108.resetForTest9108(); QuoteTruth8952.resetForTest8952() }

    @Test fun theTokenSideIsExact() {
        assertEquals(0.0, CurveProgress9108.fraction9108(793_100_000.0), 1e-12)
        assertEquals(0.5, CurveProgress9108.fraction9108(396_550_000.0), 1e-12)
        assertEquals(1.0, CurveProgress9108.fraction9108(0.0), 0.0)
        assertTrue(CurveProgress9108.fraction9108(-1.0).isNaN())
        // a fresh curve: 1,073M virtual, 793.1M real -> the price multiplies (1073 / 279.9)^2 = 14.70x to completion
        assertEquals(14.6957, CurveProgress9108.multipleToComplete9108(1_073_000_000.0, 793_100_000.0), 1e-3)
        assertEquals(1.0, CurveProgress9108.multipleToComplete9108(279_900_000.0, 0.0), 1e-12)
        assertTrue(CurveProgress9108.multipleToComplete9108(100.0, 100.0).isNaN())
        // the BondingCurve account: vTok u64 @8, realTok u64 @24 (raw, 6 decimals)
        val acc = ByteArray(81)
        fun put(off: Int, v: Long) { for (i in 0 until 8) acc[off + i] = ((v ushr (8 * i)) and 0xFF).toByte() }
        put(8, 1_073_000_000_000_000L); put(24, 793_100_000_000_000L)
        assertEquals(1_073_000_000.0 to 793_100_000.0, CurveProgress9108.fromAccount9108(acc))
        assertNull(CurveProgress9108.fromAccount9108(ByteArray(20)))
    }

    @Test fun aPairedCurvesProgressIsItsTokenSideOnly() {
        val now = System.currentTimeMillis()
        QuoteTruth8952.noteNonSol8952(PAIRED, QuoteTruth8952.OTHER, Double.NaN, now)
        assertTrue("no reading: unknown, never a SOL-raised guess", MemeMeta7973.curveProgress8803(PAIRED, now).isNaN())
        CurveProgress9108.note9108(PAIRED, 700_000_000.0, 420_100_000.0, now)
        assertEquals(1.0 - 420_100_000.0 / 793_100_000.0, MemeMeta7973.curveProgress8803(PAIRED, now), 1e-12)
        CurveProgress9108.note9108(PAIRED, 900_000_000.0, 600_000_000.0, now - 10_000L)   // older: not taken
        assertEquals(420_100_000.0, CurveProgress9108.reading9108(PAIRED, now)!!.realTokens, 0.0)
        assertTrue(CurveProgress9108.statusLine9108().contains("coins=1"))
    }

    @Test fun aCurveCoinPastElevenThousandIsNotGraduated() {
        BondingCurveTracker.updateSolPrice(130.0)
        val now = System.currentTimeMillis()
        // $20k cap, half the curve sold: the old tracker called this GRADUATED (cap >= 85 SOL x $130)
        val ts = TokenState(mint = SOL_COIN, symbol = "T").apply { lastMcap = 20_000.0 }
        CurveProgress9108.note9108(SOL_COIN, 676_450_000.0, 396_550_000.0, now)
        val c = BondingCurveTracker.evaluate(ts)
        assertFalse(c.isGraduated)
        assertEquals(BondingCurveTracker.CurveStage.MID, c.stage)
        assertEquals(50.0, c.progressPct, 1e-9)
        assertEquals(42.5, c.solRaised, 1e-9)
        // the cap at completion: this one's price multiplies (676.45 / 279.9)^2 = 5.84x
        assertEquals(20_000.0 * Math.pow(676.45 / 279.9, 2.0), c.graduationMcapUsd, 1e-3)
        // a SOL curve's completion cap by its invariant: (30 + 85)^2 / 32.19 = 410.8 SOL
        assertEquals(115.0 * 115.0 / 32.19 * 130.0, BondingCurveTracker.graduationMcapUsd, 1e-6)
        ts.tokenMap.migratedOrGraduated = true
        assertEquals(BondingCurveTracker.CurveStage.GRADUATED, BondingCurveTracker.evaluate(ts).stage)
    }

    @Test fun aPairedCurveIsNeverReadAsSolRaised() {
        val now = System.currentTimeMillis()
        QuoteTruth8952.noteNonSol8952(PAIRED, QuoteTruth8952.OTHER, Double.NaN, now)
        val ts = TokenState(mint = PAIRED, symbol = "P").apply { lastMcap = 40_000.0; tokenMap.realSolReserves = 300.0 }
        val unknown = BondingCurveTracker.evaluate(ts)
        assertEquals(BondingCurveTracker.CurveStage.UNKNOWN, unknown.stage)
        assertFalse(unknown.isGraduated)
        CurveProgress9108.note9108(PAIRED, 330_000_000.0, 40_000_000.0, now)
        val c = BondingCurveTracker.evaluate(ts)
        assertEquals(BondingCurveTracker.CurveStage.GRADUATING, c.stage)
        assertEquals(-1.0, c.solRaised, 0.0)
        assertEquals(-1.0, c.solToGraduation, 0.0)
        val tape = SignalTape8828().also { it.paired9108 = true }
        assertTrue(tape.paired9108)
    }

    @Test fun everyReaderIsWired() {
        assertTrue(src("network/HeliusCurveTape8354.kt").contains("CurveProgress9108.note9108(mint, ev.virtualTokens, ev.realTokens,"))
        assertTrue(src("network/ParallelMarkFanout7088.kt").contains("CurveProgress9108.fromAccount9108(bytes)"))
        assertTrue(src("network/CurveTicks7968.kt").contains("CurveProgress9108.fromAccount9108(bytes)"))
        assertTrue(src("engine/market/MemeMeta7973.kt").contains("CurveProgress9108.progress9108(mint, nowMs)"))
        val tracker = src("engine/BondingCurveTracker.kt")
        assertFalse("graduation is never a cap level", tracker.contains("val graduated  = mcap >= gradMcap"))
        assertTrue(tracker.contains("PumpCurveKeys7269.isGraduated7392(ts.mint) || com.lifecyclebot.network.PumpSwapTape8307.hasProvenPool8801(ts.mint)"))
        assertTrue(src("engine/truth/SignalTape8828.kt").contains("AT_OPEN_EMPTY_20S_9010 -> !paired9108 && atOpen9007(1L, 3L) && emptyCurve9010(c(0))"))
        assertTrue(src("engine/truth/LaunchSniper8748.kt").contains("st.tape.paired9108 = try { com.lifecyclebot.network.QuoteTruth8952.nonSol8952(mint) }"))
        assertTrue(src("engine/truth/LaunchpadMigration8911.kt").contains("(!com.lifecyclebot.network.QuoteTruth8952.nonSol8952(mint) && offCurve8912(entryUsd, solUsd)) || migrated8911(mint)"))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("CurveProgress9108.statusLine9108()"))
    }
}
