package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusSenderEnvelope7250
import com.lifecyclebot.network.PairedBuy9124
import com.lifecyclebot.network.PumpLocalTx9117
import io.github.novacrypto.base58.Base58
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/** V5.0.9124 — a coin paired with a non-pump token is bought with SOL in one transaction: Jupiter's swap + the v3 buy. */
class Aate9124PairedBuyTest {
    private val p = PairedBuy9124
    private fun k(s: Int) = Base58.base58Encode(ByteArray(32) { (it * 29 + s).toByte() })
    private val user = k(1); private val mint = k(2); private val quote = k(3); private val jupProg = k(4); private val table = k(5)

    private fun ix(prog: String, vararg accs: Triple<String, Boolean, Boolean>) = JSONObject().put("programId", prog)
        .put("accounts", JSONArray().apply { accs.forEach { put(JSONObject().put("pubkey", it.first).put("isSigner", it.second).put("isWritable", it.third)) } })
        .put("data", Base64.getEncoder().encodeToString(byteArrayOf(7, 7)))

    @Test fun aLookupTableListsItsAddressesAfterItsHeader() {
        val d = ByteArray(56 + 64); Base58.base58Decode(k(9)).copyInto(d, 56); Base58.base58Decode(k(10)).copyInto(d, 88)
        assertEquals(listOf(k(9), k(10)), p.lookupAddresses9124(d))
        assertEquals(emptyList<String>(), p.lookupAddresses9124(ByteArray(10)))
    }

    @Test fun theTransactionLoadsTableKeysAndKeepsSignersAndProgramsStatic() {
        val loadedW = k(20); val loadedR = k(21)
        val jup = JSONObject()
            .put("setupInstructions", JSONArray().put(ix(jupProg, Triple(user, true, true), Triple(loadedW, false, true))))
            .put("swapInstruction", ix(jupProg, Triple(user, true, true), Triple(loadedW, false, true), Triple(loadedR, false, false)))
            .put("cleanupInstruction", ix(jupProg, Triple(user, true, true)))
        val tx = p.pairedTx9124(user, mint, PumpLocalTx9117.TOKEN_2022_9117, quote, PumpLocalTx9117.TOKEN_2022_9117, jup, 1_000L, 5L, 10_000L,
            mapOf(table to listOf(k(30), loadedW, loadedR, jupProg)))
        val raw = Base64.getDecoder().decode(tx)
        val statics = PumpLocalTx9117.keysOf9117(tx)
        assertEquals(user, statics[0])
        assertTrue("table keys are loaded, not static", loadedW !in statics && loadedR !in statics)
        assertTrue("an invoked program stays static even when a table holds it", jupProg in statics)
        assertTrue(statics.containsAll(listOf(PumpLocalTx9117.PUMP_PROGRAM_9117, mint, quote)))
        // the lookup section: one table, writable index 1, readonly index 2
        val tail = raw.copyOfRange(raw.size - 36, raw.size)
        assertEquals(1, raw[raw.size - 37].toInt())
        assertTrue(tail.copyOfRange(0, 32).contentEquals(Base58.base58Decode(table)))
        assertEquals(listOf<Byte>(1, 1, 1, 2), tail.copyOfRange(32, 36).toList())
        assertNotNull(PumpLanding8288.replaceBlockhash8288(raw, ByteArray(32) { 1 }))
        assertTrue(HeliusSenderEnvelope7250.build(tx, user, 200_000L).hasComputeUnitPrice)
        val buyData = p.DISC_BUY_EXACT_QUOTE_IN_V3 + ByteArray(8) { ((1_000L ushr (8 * it)) and 0xff).toByte() }
        assertTrue(contains(raw, buyData))
    }

    private fun contains(h: ByteArray, n: ByteArray): Boolean {
        outer@ for (i in 0..h.size - n.size) { for (j in n.indices) if (h[i + j] != n[j]) continue@outer; return true }
        return false
    }

    @Test fun wired() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("if (resolved9118 == null && why == \"LOCAL_PUMP_PAIRED_COIN_9117\" && curve != null)"))
        // V5.0.9842 (R302) — a stopped paired build is counted by why
        assertTrue(ex.contains("val spendable = q.raw.optString(\"otherAmountThreshold\").toLongOrNull()?.takeIf { it > 0L } ?: return paired9842(\"NO_SWAP_MINIMUM\")"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/network/JupiterApi.kt").readText().contains("postOrThrow(\"\$base/swap-instructions\""))
    }
}
