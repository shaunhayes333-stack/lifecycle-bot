package com.lifecyclebot.engine

import com.lifecyclebot.network.TxShape9887
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9887 — the watched-wallet stream asks for keys and balances only, and both readers read that shape (R601). */
class Aate9887WhaleAccountsShapeTest {
    private val whale = "WhaLe1111111111111111111111111111111111111"
    private val mint = "MemeMint11111111111111111111111111111pump"

    private fun meta(lamportsPre: Long, lamportsPost: Long, tokPre: Double, tokPost: Double): JSONObject {
        fun bal(amt: Double) = JSONObject().put("accountIndex", 0).put("owner", whale).put("mint", mint)
            .put("uiTokenAmount", JSONObject().put("uiAmount", amt))
        return JSONObject().put("err", JSONObject.NULL).put("fee", 5_000L)
            .put("preBalances", JSONArray().put(lamportsPre)).put("postBalances", JSONArray().put(lamportsPost))
            .put("preTokenBalances", JSONArray().put(bal(tokPre))).put("postTokenBalances", JSONArray().put(bal(tokPost)))
    }

    /** Solana's "accounts" detail: the annotated key list beside the signatures, no message, no instructions or logs. */
    private fun accountsShape(m: JSONObject): JSONObject {
        val keys = JSONArray().put(JSONObject().put("pubkey", whale).put("signer", true).put("writable", true).put("source", "transaction"))
        return JSONObject().put("signature", "sig1").put("transaction", JSONObject()
            .put("transaction", JSONObject().put("signatures", JSONArray().put("sig1")).put("accountKeys", keys)).put("meta", m))
    }

    private fun fullShape(m: JSONObject): JSONObject {
        val message = JSONObject().put("accountKeys", JSONArray().put(JSONObject().put("pubkey", whale)))
            .put("instructions", JSONArray().put(JSONObject().put("programId", "x")))
        return JSONObject().put("signature", "sig1").put("transaction",
            JSONObject().put("transaction", JSONObject().put("message", message)).put("meta", m.put("logMessages", JSONArray().put("log"))))
    }

    @Test fun keysAreReadInBothShapes() {
        assertEquals(listOf(whale), TxShape9887.keys(accountsShape(meta(1L, 1L, 0.0, 1.0))))
        assertEquals(listOf(whale), TxShape9887.keys(fullShape(meta(1L, 1L, 0.0, 1.0))))
        assertTrue(TxShape9887.carriesBalances(accountsShape(meta(1L, 1L, 0.0, 1.0))))
        val bare = JSONObject().put("transaction", JSONObject().put("transaction", JSONObject().put("signatures", JSONArray().put("s")))
            .put("meta", JSONObject().put("err", JSONObject.NULL).put("fee", 5_000L)))
        assertFalse(TxShape9887.carriesBalances(bare))   // the readers' balances are missing: the stream goes back to full
        assertTrue(TxShape9887.keys(JSONObject()).isEmpty())
        // V5.0.9900 — a frame with no status meta says nothing about the shape: the subscription stays where it is
        assertTrue(TxShape9887.carriesBalances(JSONObject().put("transaction", JSONObject().put("message", JSONObject().put("accountKeys", JSONArray())))))
        assertTrue(TxShape9887.carriesBalances(JSONObject()))
    }

    @Test fun theCadenceReaderReadsTheSameSwapFromEitherShape() {
        for (shape in listOf(::accountsShape, ::fullShape)) {
            val buy = HeliusCadence8361.swapsOf8361(shape(meta(40_000_000_000L, 10_000_000_000L - 5_000L, 0.0, 1_000.0)), setOf(whale), 7L)
            assertEquals(1, buy.size)
            assertTrue(buy[0].isBuy)
            assertEquals(30.0, buy[0].sol, 1e-6)
            assertEquals(mint, buy[0].mint)
            val sell = HeliusCadence8361.swapsOf8361(shape(meta(1_000_000_000L, 3_000_000_000L - 5_000L, 1_000.0, 0.0)), setOf(whale), 7L)
            assertFalse(sell[0].isBuy)
            assertEquals(2.0, sell[0].sol, 1e-6)
        }
    }

    @Test fun thePushParserReadsTheSameBuyAndSellFromEitherShape() {
        for (shape in listOf(::accountsShape, ::fullShape)) {
            val buys = com.lifecyclebot.network.HeliusPushSwapParser7277.detectBuys(
                shape(meta(40_000_000_000L, 10_000_000_000L - 5_000L, 0.0, 1_000.0)), listOf(whale))
            assertEquals(1, buys.size)
            assertEquals(mint, buys[0].mint)
            val sells = com.lifecyclebot.network.HeliusPushSwapParser7277.detectSells(
                shape(meta(1_000_000_000L, 3_000_000_000L - 5_000L, 1_000.0, 0.0)), listOf(whale))
            assertEquals(1, sells.size)
            assertEquals(1.0, sells[0].soldFraction, 1e-9)
        }
    }

    @Test fun theStreamAsksForTheAccountsShapeAndFallsBackOnce() {
        val ws = File("src/main/kotlin/com/lifecyclebot/network/HeliusEnhancedWS.kt").readText()
        val sub = ws.substringAfter("private fun sendSubscribe(").substringBefore("val whaleId8307")
        assertTrue(sub.contains("put(\"transactionDetails\", whaleDetail9887)"))
        assertTrue(ws.contains("@Volatile private var whaleDetail9887: String = TxShape9887.ACCOUNTS_9887"))
        assertTrue(ws.contains("if (whaleDetail9887 == TxShape9887.ACCOUNTS_9887 && !TxShape9887.carriesBalances(result)) {"))
        val p = File("src/main/kotlin/com/lifecyclebot/network/HeliusPushSwapParser7277.kt").readText()
        assertTrue(p.contains("val keys = TxShape9887.keys(result)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/HeliusCadence8361.kt").readText()
            .contains("val keys = com.lifecyclebot.network.TxShape9887.keys(result)"))
    }
}
