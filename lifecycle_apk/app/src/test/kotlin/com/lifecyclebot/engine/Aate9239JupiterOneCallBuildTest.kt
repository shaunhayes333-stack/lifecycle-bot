package com.lifecyclebot.engine

import com.lifecyclebot.network.JupiterApi
import io.github.novacrypto.base58.Base58
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * V5.0.9239 — a live buy is quoted and built by Jupiter's one-call GET /swap/v2/build (Swap V2 docs: route, compute-budget
 * price, setup / swap / cleanup / other instructions, addressesByLookupTableAddress, blockhashWithMetadata with the blockhash
 * as bytes) and compiled here with our compute-unit limit; any failure takes the v6 quote as before.
 */
class Aate9239JupiterOneCallBuildTest {
    private val user = "9xQeWvG816bUx9EPjHmaT23yvVM2ZWbrrpZb9PusVFin"
    private val prog = "JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4"
    private val pool = "58oQChx4yWmvKdwLLZzBi4ChoCc2fqCUWBkwMihLYQo2"
    private val table = "4sKLJ1Qoudh8PJyqBeuKocYdsZvxTcRShUt9aKqwhgvC"

    private fun ix(program: String, vararg acc: Pair<String, Boolean>) = JSONObject().put("programId", program)
        .put("accounts", JSONArray().apply { acc.forEach { (k, w) -> put(JSONObject().put("pubkey", k).put("isSigner", k == user).put("isWritable", w)) } })
        .put("data", Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3)))

    private fun response(): JSONObject {
        val hash = JSONArray().apply { for (i in 0 until 32) put(i + 1) }
        return JSONObject().put("outAmount", "1000").put("otherAmountThreshold", "950")
            .put("computeBudgetInstructions", JSONArray().put(JSONObject().put("programId", "ComputeBudget111111111111111111111111111111")
                .put("accounts", JSONArray()).put("data", Base64.getEncoder().encodeToString(byteArrayOf(3, 1, 0, 0, 0, 0, 0, 0, 0)))))
            .put("setupInstructions", JSONArray())
            .put("swapInstruction", ix(prog, user to true, pool to true))
            .put("cleanupInstruction", JSONObject.NULL)
            .put("otherInstructions", JSONArray())
            .put("addressesByLookupTableAddress", JSONObject().put(table, JSONArray().put(pool)))
            .put("blockhashWithMetadata", JSONObject().put("blockhash", hash).put("lastValidBlockHeight", 123))
    }

    @Test fun theResponseIsReadAndCompiled() {
        val r = response()
        val hash = JupiterApi.blockhash9239(r.getJSONObject("blockhashWithMetadata"))!!
        assertEquals(32, hash.size); assertEquals(1, hash[0].toInt()); assertEquals(32, hash[31].toInt())
        assertNull(JupiterApi.blockhash9239(JSONObject().put("blockhash", JSONArray().put(1))))
        val b58 = Base58.base58Encode(hash)
        assertEquals(hash.toList(), JupiterApi.blockhash9239(JSONObject().put("blockhash", b58))!!.toList())
        val ixs = JupiterApi.buildIxs9239(r)
        assertEquals(3, ixs.size)
        assertEquals("our compute-unit limit first", 2, ixs[0].data[0].toInt())
        assertEquals(3, ixs[1].data[0].toInt())
        assertEquals(prog, ixs[2].program)
        assertEquals(mapOf(table to listOf(pool)), JupiterApi.tables9239(r))
        val tx = Base64.getDecoder().decode(com.lifecyclebot.network.PairedBuy9124.compileV0WithLookups9124(user, ixs, JupiterApi.tables9239(r), hash))
        // 1 signature slot, then the v0 message: 0x80, header (3), static keys (payer, compute budget, program), blockhash
        val msg = tx.copyOfRange(65, tx.size)
        assertEquals(0x80, msg[0].toInt() and 0xff)
        val nStatic = msg[4].toInt()
        val hashAt = 5 + 32 * nStatic
        assertEquals("the build's own blockhash is in the message", hash.toList(), msg.copyOfRange(hashAt, hashAt + 32).toList())
    }

    @Test fun wired() {
        val j = File("src/main/kotlin/com/lifecyclebot/network/JupiterApi.kt").readText()
        assertTrue(j.contains("if (inputMint == SOL_MINT && left9116 == null && apiKey.isNotBlank())"))
        assertTrue(j.contains("?: getQuoteV6(inputMint = inputMint, outputMint = outputMint, amountRaw = amountRaw, slippageBps = slippageBps)"))
        assertTrue(j.contains("val built9239 = quote.router == ROUTER_BUILD_9239 && quote.swapTransaction.isNotBlank() && quote.inputMint == SOL_MINT"))
        assertTrue(j.contains("/swap/v2/build?inputMint="))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText().contains("JupiterApi.statusLine9239()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 344. A buy is quoted and built in one Jupiter call (9239)"))
    }
}
