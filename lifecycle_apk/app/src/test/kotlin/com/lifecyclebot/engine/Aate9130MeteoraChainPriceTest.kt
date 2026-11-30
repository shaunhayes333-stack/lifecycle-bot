package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ConcentratedPrice8418
import com.lifecyclebot.engine.truth.CurveCustody8881
import com.lifecyclebot.engine.truth.OnChainDepth8038
import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.GradTicks8018
import com.lifecyclebot.network.ValidatorMarket8506
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext

/**
 * V5.0.9130 — Meteora DAMM v2 and DBC coins are priced on chain from their pool's sqrt_price (1 Dec 01:45: 47 of 58 lost
 * hour marks were venue OTHER), and the pool the chain launch feed saw created is a pool hint for the reader.
 */
class Aate9130MeteoraChainPriceTest {
    private val wsol = OnChainDepth8038.WSOL
    private val coinBytes = ByteArray(32) { (it * 5 + 3).toByte() }
    private val coin = io.github.novacrypto.base58.Base58.base58Encode(coinBytes)
    private val wsolBytes = io.github.novacrypto.base58.Base58.base58Decode(wsol)

    @Before fun reset() { ConcentratedPrice8418.resetForTests8418() }
    @After fun clean() { ConcentratedPrice8418.resetForTests8418() }

    private fun putU128(data: ByteArray, off: Int, v: BigInteger) {
        val be = v.toByteArray()
        for (i in 0 until 16) data[off + i] = if (i < be.size) be[be.size - 1 - i] else 0
    }

    private fun sqrtX64(raw: Double): BigInteger =
        BigDecimal(Math.sqrt(raw)).multiply(BigDecimal(BigInteger.ONE.shiftLeft(64)), MathContext.DECIMAL128).toBigInteger()

    private fun rel(expected: Double, actual: Double?, tol: Double = 1e-9) {
        assertNotNull(actual)
        assertTrue("expected $expected got $actual", Math.abs(actual!! - expected) <= tol * Math.abs(expected))
    }

    private fun dammV2(coinIsA: Boolean, rawBPerA: Double): ByteArray {
        val d = ByteArray(8 + 1104)
        (if (coinIsA) coinBytes else wsolBytes).copyInto(d, 168)
        (if (coinIsA) wsolBytes else coinBytes).copyInto(d, 200)
        putU128(d, 456, sqrtX64(rawBPerA))
        return d
    }

    private fun dbc(rawQuotePerBase: Double, migrated: Int = 0, progress: Int = 0): ByteArray {
        val d = ByteArray(8 + 416)
        for (i in 0 until 8) d[i] = CurveCustody8881.DBC_DISC_8881[i].toByte()
        coinBytes.copyInto(d, 136)
        putU128(d, 280, sqrtX64(rawQuotePerBase))
        d[305] = migrated.toByte(); d[308] = progress.toByte()
        return d
    }

    @Test fun dammV2PriceIsItsSqrtPriceInBothMintOrders() {
        // 1 coin (6 dp) = 2e-6 SOL. Coin is a: raw(b per a) = 2e-6 x 10^(9-6) = 2e-3.
        rel(2e-6, ConcentratedPrice8418.decode8418(OnChainDepth8038.METEORA_DAMM_V2_8418, dammV2(true, 2e-3), coin, 6, 9))
        // SOL is a: raw(coin per SOL) = 5e5 x 10^(6-9) = 500.
        rel(2e-6, ConcentratedPrice8418.decode8418(OnChainDepth8038.METEORA_DAMM_V2_8418, dammV2(false, 500.0), coin, 6, 9))
        assertNull("another coin's pool", ConcentratedPrice8418.decode8418(OnChainDepth8038.METEORA_DAMM_V2_8418, dammV2(true, 2e-3),
            "Other111111111111111111111111111111111111", 6, 9))
        assertNull("short account", ConcentratedPrice8418.decode8418(OnChainDepth8038.METEORA_DAMM_V2_8418, ByteArray(400), coin, 6, 9))
        assertEquals("CHAIN_METEORA_DAMM_V2_SQRT_9130", ConcentratedPrice8418.sourceOf8418(OnChainDepth8038.METEORA_DAMM_V2_8418))
    }

    @Test fun dbcPriceNeedsAProvenQuoteAndALiveCurve() {
        val d = dbc(2e-3)   // base = coin (6 dp), quote = SOL (9 dp)
        assertNull("quote not proven", ConcentratedPrice8418.decode8418(OnChainDepth8038.METEORA_DBC_9130, d, coin, 6, 9))
        rel(2e-6, ConcentratedPrice8418.decode8418(OnChainDepth8038.METEORA_DBC_9130, d, coin, 6, 9, quoteProven9130 = true))
        assertNull("migrated", ConcentratedPrice8418.decode8418(OnChainDepth8038.METEORA_DBC_9130, dbc(2e-3, migrated = 1), coin, 6, 9, quoteProven9130 = true))
        assertNull("curve complete", ConcentratedPrice8418.decode8418(OnChainDepth8038.METEORA_DBC_9130, dbc(2e-3, progress = 1), coin, 6, 9, quoteProven9130 = true))
        val wrongDisc = d.copyOf().also { it[0] = 0 }
        assertNull("not a VirtualPool", ConcentratedPrice8418.decode8418(OnChainDepth8038.METEORA_DBC_9130, wrongDisc, coin, 6, 9, quoteProven9130 = true))
        assertNull("another coin's pool", ConcentratedPrice8418.decode8418(OnChainDepth8038.METEORA_DBC_9130, d,
            "Other111111111111111111111111111111111111", 6, 9, quoteProven9130 = true))
        assertEquals("CHAIN_METEORA_DBC_SQRT_9130", ConcentratedPrice8418.sourceOf8418(OnChainDepth8038.METEORA_DBC_9130))
    }

    @Test fun dbcAndDammV2AreDepthOnlyVenuesPricedFromState() {
        assertEquals(168 to 200, OnChainDepth8038.vaultOffsets8038(OnChainDepth8038.METEORA_DBC_9130))
        assertEquals("MeteoraDBC", OnChainDepth8038.venueName8418(OnChainDepth8038.METEORA_DBC_9130))
        assertTrue(OnChainDepth8038.concentrated8418(OnChainDepth8038.METEORA_DBC_9130))
        assertTrue(OnChainDepth8038.priceInState8418(OnChainDepth8038.METEORA_DBC_9130))
        assertTrue(OnChainDepth8038.priceInState8418(OnChainDepth8038.METEORA_DAMM_V2_8418))
        assertEquals(CurveCustody8881.DBC_PROGRAM_8881, OnChainDepth8038.METEORA_DBC_9130)
        // the held-pool feed assumes wSOL and cannot prove a DBC quote; DAMM v2 proves both mints and is followed
        assertFalse(GradTicks8018.followable8419(OnChainDepth8038.METEORA_DBC_9130))
        assertFalse(GradTicks8018.vaultRatioPrices8419(OnChainDepth8038.METEORA_DBC_9130))
        assertTrue(GradTicks8018.followable8419(OnChainDepth8038.METEORA_DAMM_V2_8418))
        assertEquals(listOf("bv", "qv", "P"), OnChainDepth8038.readKeys8418("bv" to "qv", "P", OnChainDepth8038.METEORA_DBC_9130))
    }

    private fun vault(mint: String, ui: String, dec: Int) = JSONObject().put("data", JSONObject().put("parsed",
        JSONObject().put("info", JSONObject().put("mint", mint).put("tokenAmount", JSONObject().put("uiAmountString", ui).put("decimals", dec)))))

    private fun acct(d: ByteArray) = JSONObject().put("data", JSONArray().put(java.util.Base64.getEncoder().encodeToString(d)).put("base64"))

    @Test fun aDbcReadRecordsTheCurvePriceAndStaysDepthOnly() {
        val out = OnChainDepth8038.accept8418(coin, "DbcPool9130", OnChainDepth8038.METEORA_DBC_9130,
            vault(coin, "800000000", 6), vault(wsol, "12", 9), acct(dbc(2e-3)), 1_000L)
        assertEquals(OnChainDepth8038.Accept8418.CONCENTRATED, out)
        val px = ConcentratedPrice8418.fresh8418(coin, 90_000L, 2_000L)
        rel(2e-6, px!!.solPerCoin)
        assertEquals("CHAIN_METEORA_DBC_SQRT_9130", px.source)
        assertNull("never a vault-ratio price", OnChainDepth8038.freshRead8198(coin, 90_000L, 2_000L))
    }

    @Test fun aDammV2ReadRecordsItsStatePrice() {
        val out = OnChainDepth8038.accept8418(coin, "DammPool9130", OnChainDepth8038.METEORA_DAMM_V2_8418,
            vault(wsol, "40", 9), vault(coin, "1000000", 6), acct(dammV2(false, 500.0)), 1_000L)
        assertEquals(OnChainDepth8038.Accept8418.CONCENTRATED, out)
        rel(2e-6, ConcentratedPrice8418.fresh8418(coin, 90_000L, 2_000L)!!.solPerCoin)
    }

    @Test fun theChainLaunchPoolIsAHint() {
        val pool = io.github.novacrypto.base58.Base58.base58Encode(ByteArray(32) { (it * 3 + 1).toByte() })
        val mint = io.github.novacrypto.base58.Base58.base58Encode(ByteArray(32) { (it * 9 + 2).toByte() })
        assertNull(ValidatorMarket8506.poolFor9130(mint))
        ValidatorMarket8506.notePool(ChainLaunchFeed8179.Launch8179(mint, wsol, pool, ChainLaunchFeed8179.Venue8179.METEORA,
            "METEORA_DBC", "InitializeVirtualPoolWithSplToken", "sig9130", 1L, 1_000L, 0.0, true, true))
        assertEquals(pool, ValidatorMarket8506.poolFor9130(mint))
        assertNull(ValidatorMarket8506.poolFor9130(""))
    }
}
