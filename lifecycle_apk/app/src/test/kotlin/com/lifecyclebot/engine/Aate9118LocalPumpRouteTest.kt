package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.SellRouteEndpoint8144
import com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Route8144
import com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Venue8144
import com.lifecyclebot.network.HeliusSenderEnvelope7250
import com.lifecyclebot.network.PumpCurveKeys7269
import com.lifecyclebot.network.PumpLocalTx9117
import com.lifecyclebot.network.PumpRoute9118
import com.lifecyclebot.network.PumpRoute9118.Hop9118
import io.github.novacrypto.base58.Base58
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.util.Base64

/**
 * V5.0.9118 — every pump trade the local build left out is one `multi_hop_swap` route (pump-public-docs MULTI_HOP_SWAP.md):
 * Cashback coins, coins paired with a pump coin, curve-completing buys (SYNTHETIC_MIGRATION.md), PumpSwap pools, and sells.
 */
class Aate9118LocalPumpRouteTest {
    private val r = PumpRoute9118
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun k(seed: Int) = Base58.base58Encode(ByteArray(32) { (it * 13 + seed).toByte() })
    private val user = k(3); private val a = k(5); private val b = k(7)
    private val g = PumpRoute9118.Global9118(15_000_000L, 0L)

    private fun curve(vTok: Long, vQuote: Long, realTok: Long, realQuote: Long = 0L, quote: String = PumpLocalTx9117.WSOL_9117,
                      cashback: Boolean = false, mayhem: Boolean = false) =
        PumpLocalTx9117.Curve9117(vTok, vQuote, realTok, false, mayhem, cashback, quote, 0L, realQuote)

    @Test fun thePublishedPumpSwapAddressesDerive() {
        assertEquals(r.GLOBAL_CONFIG_9118, PumpCurveKeys7269.findProgramAddress7392(listOf("global_config".toByteArray()), r.AMM_PROGRAM_9118))
        assertEquals(r.AMM_FEE_CONFIG_9118, PumpCurveKeys7269.findProgramAddress7392(listOf("fee_config".toByteArray(),
            Base58.base58Decode(r.AMM_PROGRAM_9118)), "pfeeUxB6jkeY1Hxd7CsFCAjcbHA9rWtchMGdZ6VojVZ"))
        assertEquals(r.PUMP_GLOBAL_9118, PumpCurveKeys7269.findProgramAddress7392(listOf("global".toByteArray()), PumpLocalTx9117.PUMP_PROGRAM_9117))
        assertEquals(r.PUMP_EVENT_AUTHORITY_9118, PumpCurveKeys7269.findProgramAddress7392(listOf("__event_authority".toByteArray()), PumpLocalTx9117.PUMP_PROGRAM_9117))
    }

    @Test fun aPoolAccountIsReadWithItsSignedVirtualQuote() {
        val d = ByteArray(300); r.DISC_POOL_9118.copyInto(d, 0)
        Base58.base58Decode(a).copyInto(d, 43); Base58.base58Decode(PumpLocalTx9117.WSOL_9117).copyInto(d, 75)
        Base58.base58Decode(k(9)).copyInto(d, 139); Base58.base58Decode(k(11)).copyInto(d, 171)
        d[244] = 1
        val neg = BigInteger.valueOf(-5_000L).toByteArray().let { be -> ByteArray(16) { i -> if (i < be.size) be[be.size - 1 - i] else 0xff.toByte() } }
        neg.copyInto(d, 245)
        val p = r.decodePool9118(d)!!
        assertEquals(a, p.baseMint); assertEquals(PumpLocalTx9117.WSOL_9117, p.quoteMint); assertEquals(k(9), p.baseVault)
        assertTrue(p.cashback); assertEquals(BigInteger.valueOf(-5_000L), p.virtualQuote)
        assertNull(r.decodePool9118(ByteArray(300)))
        val gd = ByteArray(1104); gd[146] = 0x40; gd[1096] = 50
        r.decodeGlobal9118(gd).let { assertEquals(0x40L, it.poolMigrationFee); assertEquals(50L, it.block0TaxBps) }
    }

    @Test fun theQuotesFollowTheConstantProductAndTheSyntheticMigration() {
        val c = Hop9118.Curve(a, PumpLocalTx9117.WSOL_9117, curve(1_073_000_000_000_000L, 30_000_000_000L, 793_100_000_000_000L), PumpLocalTx9117.TOKEN_PROGRAM_9117, 1_000_000_000_000_000L, g)
        val net = 100_000_000L * 10_000L / 10_125L
        assertEquals((BigInteger.valueOf(1_073_000_000_000_000L) * BigInteger.valueOf(net) / BigInteger.valueOf(30_000_000_000L + net)).toLong(), r.buyOut9118(c, 100_000_000L))
        // past the curve's end: the remaining tokens plus the pool part at the pool-to-be's price (SYNTHETIC_MIGRATION.md)
        val end = Hop9118.Curve(a, PumpLocalTx9117.WSOL_9117, curve(300_000_000_000_000L, 100_000_000_000L, 10_000_000_000_000L, realQuote = 70_000_000_000L),
            PumpLocalTx9117.TOKEN_PROGRAM_9117, 216_000_000_000_000L, g)
        val out = r.buyOut9118(end, 10_000_000_000L)
        assertTrue("more than the curve had left", out > 10_000_000_000_000L)
        val remaining = BigInteger.valueOf(10_000_000_000_000L); val left = BigInteger.valueOf(290_000_000_000_000L)
        val cq = (BigInteger.valueOf(100_000_000_000L) * remaining + left - BigInteger.ONE) / left
        val after = BigInteger.valueOf(10_000_000_000L * 10_000L / 10_125L) - cq
        val pb = BigInteger.valueOf(206_000_000_000_000L); val pq = BigInteger.valueOf(70_000_000_000L) + cq - BigInteger.valueOf(15_000_000L)
        assertEquals((remaining + (after - BigInteger.ONE) * pb / (pq + after - BigInteger.ONE)).toLong(), out)
        // a pool prices against vault + virtual quote
        val pool = Hop9118.Pool(b, PumpLocalTx9117.WSOL_9117, k(21), PumpRoute9118.Pool9118(b, PumpLocalTx9117.WSOL_9117, k(9), k(11), false, false,
            BigInteger.valueOf(-1_000_000_000L), 0L), 500_000_000_000_000L, 90_000_000_000L)
        val pnet = 1_000_000_000L * 10_000L / 10_150L
        assertEquals((BigInteger.valueOf(500_000_000_000_000L) * BigInteger.valueOf(pnet) / BigInteger.valueOf(89_000_000_000L + pnet)).toLong(), r.buyOut9118(pool, 1_000_000_000L))
        val sold = r.sellOut9118(pool, 1_000_000_000_000L)
        assertEquals((BigInteger.valueOf(89_000_000_000L) * BigInteger.valueOf(1_000_000_000_000L) / BigInteger.valueOf(501_000_000_000_000L) *
            BigInteger.valueOf(9_850L) / BigInteger.valueOf(10_000L)).toLong(), sold)
        // a route chains its hops and takes the slippage once
        assertEquals(r.buyOut9118(pool, r.buyOut9118(c, 5_000L)) * 90L / 100L, r.minOut9118(listOf(c, pool), 5_000L, sell = false, slipPct = 10))
    }

    @Test fun whatTheProgramRefusesIsNotBuiltHere() {
        val sol = Hop9118.Curve(a, PumpLocalTx9117.WSOL_9117, curve(1_000L, 1_000L, 500L), PumpLocalTx9117.TOKEN_PROGRAM_9117, 1_000L, g)
        val paired = Hop9118.Curve(b, a, curve(1_000L, 1_000L, 500L, quote = a), PumpLocalTx9117.TOKEN_2022_9117, 1_000L, g)
        assertNull(r.refusal9118(listOf(sol, paired)))
        assertEquals("LOCAL_ROUTE_MAYHEM_CURVE_9118", r.refusal9118(listOf(Hop9118.Curve(a, PumpLocalTx9117.WSOL_9117, curve(1L, 1L, 1L, mayhem = true), PumpLocalTx9117.TOKEN_PROGRAM_9117, 1L, g))))
        assertEquals("LOCAL_ROUTE_NOT_FROM_SOL_9118", r.refusal9118(listOf(paired)))
        val cashbackA = Hop9118.Curve(a, PumpLocalTx9117.WSOL_9117, curve(1L, 1L, 1L, cashback = true), PumpLocalTx9117.TOKEN_PROGRAM_9117, 1L, g)
        val cashbackB = Hop9118.Curve(b, a, curve(1L, 1L, 1L, quote = a, cashback = true), PumpLocalTx9117.TOKEN_2022_9117, 1L, g)
        assertNull("a cashback coin next to our SOL is allowed", r.refusal9118(listOf(cashbackA)))
        assertEquals("LOCAL_ROUTE_CASHBACK_MIDDLE_9118", r.refusal9118(listOf(cashbackA, cashbackB)))
        assertEquals("a cashback coin away from our SOL is refused", "LOCAL_ROUTE_CASHBACK_MIDDLE_9118", r.refusal9118(listOf(sol, cashbackB)))
        assertEquals("LOCAL_ROUTE_UNRESOLVED_9118", r.refusal9118(emptyList()))
    }

    @Test fun theRouteTransactionIsOneMultiHopSwapTheSenderEnvelopeAccepts() {
        val poolA = Hop9118.Pool(a, PumpLocalTx9117.WSOL_9117, k(21), PumpRoute9118.Pool9118(a, PumpLocalTx9117.WSOL_9117, k(9), k(11), false, false,
            BigInteger.ZERO, 0L), 1_000L, 1_000L, PumpLocalTx9117.TOKEN_2022_9117)
        val curveB = Hop9118.Curve(b, a, curve(1_000L, 1_000L, 500L, quote = a), PumpLocalTx9117.TOKEN_2022_9117, 1_000L, g)
        val buy = r.multiHopTx9118(user, listOf(poolA, curveB), false, b, PumpLocalTx9117.TOKEN_2022_9117, 50_000_000L, 1L, 100_000L)
        val raw = Base64.getDecoder().decode(buy)
        assertTrue(raw.size < 1_232)
        val keys = PumpLocalTx9117.keysOf9117(buy)
        assertEquals(user, keys[0]); assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys.containsAll(listOf(r.AMM_PROGRAM_9118, r.GLOBAL_CONFIG_9118, r.AMM_FEE_CONFIG_9118, k(21), k(9), k(11), r.curveOf9118(b),
            PumpLocalTx9117.ata9117(user, b, PumpLocalTx9117.TOKEN_2022_9117), PumpLocalTx9117.ata9117(user, PumpLocalTx9117.WSOL_9117, PumpLocalTx9117.TOKEN_PROGRAM_9117))))
        assertTrue("the multi-hop data", contains(raw, r.DISC_MULTI_HOP_9118 + le64(50_000_000L) + le64(1L)))
        assertTrue("a SOL pool hop wraps first (SyncNative)", contains(raw, byteArrayOf(1, 17)))
        assertTrue(HeliusSenderEnvelope7250.build(buy, user, 200_000L).hasComputeUnitPrice)
        val sell = r.multiHopTx9118(user, listOf(curveB, poolA), true, b, PumpLocalTx9117.TOKEN_2022_9117, 123L, 1L, 100_000L)
        assertTrue(HeliusSenderEnvelope7250.build(sell, user, 200_000L).wireBytes < 1_232)
        val v3 = r.sellV3Tx9118(user, a, PumpLocalTx9117.TOKEN_PROGRAM_9117, 1_000L, 1L, 100_000L)
        assertTrue(contains(Base64.getDecoder().decode(v3), r.DISC_SELL_V3_9118 + le64(1_000L) + le64(1L)))
        assertTrue(HeliusSenderEnvelope7250.build(v3, user, 200_000L).hasComputeUnitPrice)
        assertEquals(32, Base58.base58Decode(r.canonicalPool9118(a, PumpLocalTx9117.WSOL_9117)).size)
    }

    private fun le64(v: Long) = ByteArray(8) { ((v ushr (8 * it)) and 0xff).toByte() }
    private fun contains(hay: ByteArray, n: ByteArray): Boolean {
        outer@ for (i in 0..hay.size - n.size) { for (j in n.indices) if (hay[i + j] != n[j]) continue@outer; return true }
        return false
    }

    @Test fun aPumpPoolSellGoesLocalFirstWhileTheLocalBuildIsOn() {
        assertEquals(Route8144.PUMPPORTAL, SellRouteEndpoint8144.routeOrder8144(Venue8144.PUMPSWAP, localPump9118 = true).first())
        assertEquals(Route8144.JUPITER, SellRouteEndpoint8144.routeOrder8144(Venue8144.PUMPSWAP).first())
    }

    @Test fun wired() {
        val ex = src("engine/Executor.kt")
        // V5.0.9839 — an urgent sale pays at least its own coin's accounts' fee level (fee9837)
        assertTrue(ex.contains("val localSell9118 = try { localPumpSell9118(ts, wallet, tokenUnits, slipPct, fee9837) } catch (_: Throwable) { null }"))
        assertTrue(ex.contains("val localRoute9118 = try { localPumpBuild9117(ts, wallet, buySol, slipPct, priorityFeeSol) } catch (_: Throwable) { null }"))
        assertTrue(ex.contains("\"PUMPSWAP_LOCAL_9118\""))
        assertTrue(ex.contains("(onActivePumpCurve8693(ts.mint) || localPumpPool9118(ts.mint))"))
    }
}
