package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusSenderEnvelope7250
import com.lifecyclebot.network.LocalProof9119
import com.lifecyclebot.network.MeteoraDbc9119
import com.lifecyclebot.network.PumpLocalTx9117
import io.github.novacrypto.base58.Base58
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * V5.0.9119 — a Meteora DBC curve buy built locally from Meteora's own source (dynamic-bonding-curve `swap`), its amount out
 * quoted by simulation, with its own local-build switch.
 */
class Aate9119MeteoraDbcLocalTest {
    private val d = MeteoraDbc9119
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun k(seed: Int) = Base58.base58Encode(ByteArray(32) { (it * 17 + seed).toByte() })
    private val user = k(1); private val mint = k(2); private val config = k(3); private val bv = k(4); private val qv = k(5); private val poolKey = k(6)

    private fun poolBytes(migrated: Boolean = false, t22: Boolean = false): ByteArray {
        val b = ByteArray(8 + 416); d.POOL_DISC_9119.copyInto(b, 0)
        Base58.base58Decode(config).copyInto(b, 72); Base58.base58Decode(mint).copyInto(b, 136)
        Base58.base58Decode(bv).copyInto(b, 168); Base58.base58Decode(qv).copyInto(b, 200)
        if (t22) b[304] = 1; if (migrated) b[305] = 1
        return b
    }

    @Test fun thePoolAndConfigAreReadAtMeteorasOffsets() {
        val p = d.decodePool9119(poolBytes())!!
        assertEquals(config, p.config); assertEquals(mint, p.baseMint); assertEquals(bv, p.baseVault); assertEquals(qv, p.quoteVault)
        assertFalse(p.token2022Base); assertFalse(p.migrated)
        assertTrue(d.decodePool9119(poolBytes(migrated = true, t22 = true))!!.let { it.migrated && it.token2022Base })
        assertNull(d.decodePool9119(ByteArray(424)))
        val cfg = ByteArray(200); Base58.base58Decode(PumpLocalTx9117.WSOL_9117).copyInto(cfg, 8)
        assertEquals(PumpLocalTx9117.WSOL_9117, d.configQuote9119(cfg))
        assertEquals("Anchor global:swap", "f8c69e91e17587c8", d.DISC_SWAP_9119.joinToString("") { "%02x".format(it) })
    }

    @Test fun theSwapIsOneDbcSwapWithItsEventAccountsAndTheInstructionsSysvar() {
        val pool = d.decodePool9119(poolBytes())!!
        val buy = d.swapTx9119(user, poolKey, pool, PumpLocalTx9117.WSOL_9117, false, 100_000_000L, 1L, 50_000L)
        val keys = PumpLocalTx9117.keysOf9117(buy)
        assertEquals(user, keys[0]); assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys.containsAll(listOf(d.DBC_PROGRAM_9119, d.DBC_POOL_AUTHORITY_9119, "Sysvar1nstructions1111111111111111111111111",
            config, poolKey, bv, qv, mint, PumpLocalTx9117.ata9117(user, mint, PumpLocalTx9117.TOKEN_PROGRAM_9117))))
        val raw = Base64.getDecoder().decode(buy)
        assertTrue(raw.size < 1_232)
        assertTrue(HeliusSenderEnvelope7250.build(buy, user, 200_000L).hasComputeUnitPrice)
        val sell = d.swapTx9119(user, poolKey, d.decodePool9119(poolBytes(t22 = true))!!, PumpLocalTx9117.WSOL_9117, true, 5L, 1L, 50_000L)
        assertTrue(PumpLocalTx9117.keysOf9117(sell).contains(PumpLocalTx9117.ata9117(user, mint, PumpLocalTx9117.TOKEN_2022_9117)))
    }

    @Test fun theAmountOutIsReadFromTheSimulatedAccount() {
        val acct = ByteArray(165); for (i in 0 until 8) acct[64 + i] = ((123_456_789L ushr (8 * i)) and 0xff).toByte()
        val ok = JSONObject().put("result", JSONObject().put("value", JSONObject().put("err", JSONObject.NULL)
            .put("accounts", JSONArray().put(JSONObject().put("data", JSONArray().put(Base64.getEncoder().encodeToString(acct)).put("base64"))))))
        assertNull(d.simulatedError9119(ok)); assertEquals(123_456_789L, d.simulatedAmount9119(ok))
        val bad = JSONObject().put("result", JSONObject().put("value", JSONObject().put("err", JSONObject().put("InstructionError", JSONArray().put(5)))))
        assertTrue(d.simulatedError9119(bad)!!.startsWith("Simulate failed"))
        assertEquals(-1L, d.simulatedAmount9119(bad))
    }

    @Test fun eachVenueHasItsOwnSwitch() {
        val p = LocalProof9119("t")
        repeat(LocalProof9119.OFF_AFTER_9119 - 1) { p.note("x") }
        assertTrue(p.enabled()); p.note(null); p.note("x"); assertTrue("a clean run resets the count", p.enabled())
        repeat(LocalProof9119.OFF_AFTER_9119) { p.note("x") }
        assertFalse(p.enabled()); assertTrue(p.statusLine().contains("on=false"))
    }

    @Test fun wired() {
        val ex = src("engine/Executor.kt")
        assertTrue(ex.contains("tryMeteoraDbcBuy9119(ts, wallet, sol, tradeKey, c, submission8397, intent8198)?.let {"))
        assertTrue(ex.contains("return JupiterBuyPreparation8090(directFill = it, dbcFill9119 = true)"))
        assertTrue(ex.contains("\"METEORA_DBC_LOCAL_9119\"), \"METEORA_DBC_FINAL_SIGN\")"))
        assertTrue(src("engine/truth/ExecTrace9087.kt").contains("LocalProof9119.DBC_9119.statusLine()"))
    }
}
