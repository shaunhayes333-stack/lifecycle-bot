package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CurveReserves7951
import com.lifecyclebot.network.CurveFees9106
import com.lifecyclebot.network.QuoteTruth8952
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9106 — a paired pump.fun curve (quoted in a tokenized stock, a wrapped major, USDC or another coin) is read in its
 * own asset: an event's SOL-valued reserves are the curve's reading, an account read is converted or not used, and the
 * pool pump.fun's migration created proves the graduation.
 */
class Aate9106PairedCurveTest {
    private val PAIRED = "PairedCurve9106aaaaaaaaaaaaaaaaaaaaaaaaapump"
    private val SOL_COIN = "SolCurve9106aaaaaaaaaaaaaaaaaaaaaaaaaaaapump"
    private val TSLAX = "XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB"
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Before fun fresh() { QuoteTruth8952.resetForTest8952(); CurveReserves7951.resetForTest7951(); CurveFees9106.resetForTest9106() }
    @After fun back() { QuoteTruth8952.resetForTest8952(); CurveReserves7951.resetForTest7951(); CurveFees9106.resetForTest9106() }

    @Test fun aLamportReadOfAPairedCurveIsConvertedByDecimalsAndRate() {
        // 8-decimal asset worth 1.6 SOL: raw / 1e9 understates the units 10x, then each unit is 1.6 SOL
        assertEquals(16.0, QuoteTruth8952.lamportFactorOf9106(8, 1.6)!!, 1e-12)
        // USDC (6 decimals) with SOL at 160 USD: raw / 1e9 understates 1000x, each dollar is 1/160 SOL
        assertEquals(6.25, QuoteTruth8952.lamportFactorOf9106(6, 1.0 / 160.0)!!, 1e-12)
        assertEquals(1.0, QuoteTruth8952.lamportFactorOf9106(9, 1.0)!!, 1e-12)
        assertNull(QuoteTruth8952.lamportFactorOf9106(8, Double.NaN))
        assertNull(QuoteTruth8952.lamportFactorOf9106(-1, 1.0))
        assertEquals("a SOL curve is read as it always was", 1.0, QuoteTruth8952.lamportFactor9106(SOL_COIN, 1_000L)!!, 0.0)
        QuoteTruth8952.noteNonSol8952(PAIRED, QuoteTruth8952.OTHER, Double.NaN, 1_000L)
        assertNull("a paired curve whose quote asset is not named yet is not read as lamports", QuoteTruth8952.lamportFactor9106(PAIRED, 1_000L))
        QuoteTruth8952.notePair9106(PAIRED, TSLAX)
        assertEquals(TSLAX, QuoteTruth8952.quoteMintOf9105(PAIRED))
        QuoteTruth8952.notePair9106(SOL_COIN, "So11111111111111111111111111111111111111112")
        assertNull(QuoteTruth8952.quoteMintOf9105(SOL_COIN))
    }

    @Test fun aPairedCurvesConvertedReservesAreItsReading() {
        val now = System.currentTimeMillis()
        QuoteTruth8952.noteNonSol8952(PAIRED, QuoteTruth8952.OTHER, Double.NaN, now)
        // an unconverted account read (raw quote units as lamports) is still refused
        CurveReserves7951.noteAccount7951(PAIRED, 50.0, 800_000_000.0, 20.0, now)
        assertNull(CurveReserves7951.realSolIfActive8046(PAIRED, now))
        CurveReserves7951.noteAccount7951(PAIRED, 50.0, 800_000_000.0, 20.0, now, converted9106 = true)
        assertEquals(20.0, CurveReserves7951.realSolIfActive8046(PAIRED, now)!!, 0.0)
        assertEquals(50.0 / 800_000_000.0, CurveReserves7951.priceSolFor7951(PAIRED, now, 60_000L), 1e-18)
        // its depth is what was observed, not the 30-SOL invariant on its price
        assertEquals(20.0, CurveReserves7951.realSolFor9106(PAIRED, 50.0 / 800_000_000.0, now), 0.0)
        val px = 40.0 / 804_750_000.0
        assertEquals(CurveReserves7951.realSolFromPrice8418(px), CurveReserves7951.realSolFor9106(SOL_COIN, px, now), 0.0)
        assertTrue(CurveReserves7951.statusLine7951().contains("pairedWrites9106=1"))
    }

    private fun put64(b: ByteArray, off: Int, v: Long) { for (i in 0 until 8) b[off + i] = ((v ushr (8 * i)) and 0xFF).toByte() }

    @Test fun aCurveTradeStatesTheFeeItPaid() {
        assertNull("an event older than the fee fields states none", CurveFees9106.stated9106(ByteArray(129)))
        val fixed = ByteArray(258).also { put64(it, 161, 95L); put64(it, 209, 30L) }
        assertEquals(CurveFees9106.Stated9106(95, 30, 0, 0), CurveFees9106.stated9106(fixed))
        // ix_name "buy" (u32 length + bytes), mayhem_mode u8, cashback_fee_bps, cashback, buyback_fee_bps, buyback_fee
        val tailed = ByteArray(258 + 4 + 3 + 1 + 32).also {
            put64(it, 161, 95L); put64(it, 209, 300L); it[258] = 3
            put64(it, 266, 10L); put64(it, 282, 5L)
        }
        assertEquals(CurveFees9106.Stated9106(95, 300, 10, 5), CurveFees9106.stated9106(tailed))
        assertNull("a value no fee can be is a layout that is not this one", CurveFees9106.stated9106(ByteArray(258).also { put64(it, 161, 50_000L) }))
        CurveFees9106.note9106(SOL_COIN, QuoteTruth8952.SOL, CurveFees9106.stated9106(fixed))
        CurveFees9106.note9106(PAIRED, QuoteTruth8952.OTHER, CurveFees9106.stated9106(tailed))
        CurveFees9106.note9106(PAIRED, QuoteTruth8952.OTHER, null)
        assertEquals(125, CurveFees9106.totalBps9106(SOL_COIN))
        assertEquals(395, CurveFees9106.totalBps9106(PAIRED))
        val line = CurveFees9106.statusLine9106()
        assertTrue(line, line.contains("coins=2 coinsOver125bps=1 unreadable=1") && line.contains("SOL:95+30=1") && line.contains("PAIRED:95+300(cb10,bb5)=1"))
        assertTrue(src("network/HeliusCurveTape8354.kt").contains("CurveFees9106.note9106(mint, ev.quote8952, ev.fees9106)"))
        assertTrue(src("network/ChainLaunchFeed8179.kt").contains("fees9106 = CurveFees9106.stated9106(b),"))
    }

    @Test fun everyCurveReaderIsWired() {
        val tape = src("network/HeliusCurveTape8354.kt")
        assertTrue(tape.contains("CurveReserves7951.noteAccount7951(mint, ev.virtualSol, ev.virtualTokens, ev.realSol, tradeAt9729, converted9106 = true, byTrade9729 = true)"))
        assertTrue(tape.contains("QuoteTruth8952.notePair9106(ev.mint, ev.quoteMint8952)"))
        val fan = src("network/ParallelMarkFanout7088.kt")
        assertTrue(fan.contains("val f9106 = QuoteTruth8952.lamportFactor9106(mint)"))
        assertTrue(fan.contains("val priceSol = (vSol / 1e9 * f9106) / (vTok / Math.pow(10.0, PUMP_TOKEN_DECIMALS_7269.toDouble()))"))
        val ticks = src("network/CurveTicks7968.kt")
        assertTrue(ticks.contains("if (QuoteTruth8952.nonSol8952(mint)) { pairedTick9106(mint, bytes); return }"))
        assertTrue(ticks.indexOf("pairedTick9106(mint, bytes); return }") < ticks.indexOf("val (px, mc) = decode7968(bytes) ?: return"))
        val pools = src("network/PumpSwapPools8750.kt")
        assertTrue(pools.contains("TokenFacts.markGraduated(base, \"PUMPSWAP_MIGRATED_POOL_9106\")"))
        assertTrue(pools.contains("QuoteTruth8952.notePair9106(base, quote)"))
        assertTrue(src("network/ChainLaunchFeed8179.kt").contains("converted9106 = ev.quote8952 != QuoteTruth8952.SOL, byTrade9729 = true)"))
        assertTrue(src("network/ValidatorMarket8506.kt").contains("converted9106 = trade.quote8952 != QuoteTruth8952.SOL)"))
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("CurveReserves7951.realSolFor9106(mint, priceSol) * solUsd)"))
    }
}
