package com.lifecyclebot.network

import com.lifecyclebot.network.PumpRoute9118.Hop9118
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger

/** V5.0.9730 (R012) — a stop is built from the kept route and the streamed reserves when the node does not answer (CBDKuM, 25 Dec: 14.2 s to send). */
class Aate9730StopFromFileTest {
    private val coin = "CBDKuMhFVz44p5YXeFUj4oWDHBVT6RP9rMdbUrZ5pump"
    private val sol = PumpLocalTx9117.WSOL_9117
    private fun curve() = Hop9118.Curve(coin, sol, PumpLocalTx9117.Curve9117(900_000_000_000_000L, 35_000_000_000L, 600_000_000_000_000L, false,
        false, false, sol, 30L, 5_000_000_000L), PumpLocalTx9117.TOKEN_2022_9117, 700_000_000_000_000L, PumpRoute9118.Global9118(15_000_000L, 0L))

    @Test fun `the reserves are the stream's and everything else is the kept route's`() {
        val h = PumpRoute9118.withReserves9730(curve(), 32.5, 990_461_538.0) as Hop9118.Curve
        assertEquals(32_500_000_000L, h.curve.virtualQuote); assertEquals(990_461_538_000_000L, h.curve.virtualTokens)
        assertEquals(30L, h.curve.creatorFeeBps); assertEquals(PumpLocalTx9117.TOKEN_2022_9117, h.baseProgram); assertEquals(coin, h.base)
        assertNull(PumpRoute9118.withReserves9730(curve(), 0.0, 1.0)); assertNull(PumpRoute9118.withReserves9730(curve(), 30.0, Double.NaN))
    }

    @Test fun `the floor follows the price now, not the price at the buy`() {
        val raw = 662_026_025_952L
        val then = PumpRoute9118.minOut9118(listOf(curve()), raw, sell = true, slipPct = 25)
        val now = PumpRoute9118.minOut9118(listOf(PumpRoute9118.withReserves9730(curve(), 30.2, 1_043_046_357.0)!!), raw, sell = true, slipPct = 25)
        assertTrue("$now < $then", now in 1 until then)
        val out = 30.2e9 * raw / (1_043_046_357e6 + raw)
        assertTrue("25 % under the present value after fees", now < out * 0.75 && now > out * 0.70)
    }

    @Test fun `a migrated coin keeps its pool and its virtual quote`() {
        val state = PumpRoute9118.Pool9118(coin, sol, "BaseVault", "QuoteVault", false, false, BigInteger.valueOf(1_000_000_000L), 30L)
        val h = PumpRoute9118.withReserves9730(Hop9118.Pool(coin, sol, "PoolKey", state, 1L, 1L), 80.0, 200_000_000.0) as Hop9118.Pool
        assertEquals("PoolKey", h.pool); assertEquals(200_000_000_000_000L, h.baseReserve)
        assertEquals(BigInteger.valueOf(81_000_000_000L), h.effectiveQuote)
    }

    @Test fun `only a coin already on file waits the short time, and only a sale`() {
        fun src(p: String) = listOf("src/main/kotlin", "app/src/main/kotlin").map { File("$it/com/lifecyclebot/$p") }.first { it.isFile }.readText()
        val r = src("network/PumpRoute9118.kt")
        assertTrue(r.contains("if (fromFile9730(mint, System.currentTimeMillis()) == null) return resolve9118(wallet, mint)"))
        assertTrue(r.contains("finally { sellReadUntil9730.remove() }"))
        val e = src("engine/Executor.kt")
        assertEquals(1, Regex("resolveSell9730\\(wallet, ts\\.mint\\)").findAll(e).count())
        assertTrue("a buy still reads the chain", e.contains("val resolved9118 = route.resolve9118(wallet, ts.mint)"))
        assertTrue(PumpRoute9118.SELL_READ_MS_9730 < 2_500L)
    }
}
