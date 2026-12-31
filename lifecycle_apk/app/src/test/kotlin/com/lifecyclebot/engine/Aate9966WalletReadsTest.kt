package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9966 (R626) — one wallet read on the wire at a time, its reply kept 1.5 s, every kept reply dropped by a send. */
class Aate9966WalletReadsTest {
    private val w = File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText()

    @Test fun readsShareOneWireCallAndSendsNever() {
        val rpc = w.substringAfter("    private fun rpc(method: String, params: JSONArray): JSONObject {").substringBefore("    private fun rpcWire9966(")
        assertTrue(rpc.contains("if (method == \"sendTransaction\") invalidateReads9966()"))
        assertTrue(rpc.contains("val other = flights9966.putIfAbsent(key, mine)"))
        assertTrue(rpc.contains("if (now - at in 0 until READ_TTL_MS_9966) return JSONObject(text)"))
        assertTrue(w.contains("private val READ_TTL_MS_9966 = 1_500L"))
        val reads = w.substringAfter("private val READS_9966 = setOf(").substringBefore(")")
        for (m in listOf("sendTransaction", "getSignatureStatuses", "getTransaction", "getLatestBlockhash")) assertTrue(m, !reads.contains(m))
    }

    @Test fun everyBalanceResetAfterATradeDropsTheKeptReplies() {
        assertEquals(0, Regex("solBalance8009 = null(?!; invalidateReads9966\\(\\))").findAll(w).count())
        assertTrue(Regex("solBalance8009 = null; invalidateReads9966\\(\\)").findAll(w).count() >= 5)
    }
}
