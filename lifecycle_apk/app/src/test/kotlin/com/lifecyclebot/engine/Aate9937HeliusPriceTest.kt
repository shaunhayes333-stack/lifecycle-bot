package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeliusCreditEconomy7881 as Economy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * V5.0.9937 (R614) — each Helius call is charged at its documented price (Helius docs, billing/credits): getTransactionsForAddress
 * is 10 credits in signatures mode and 10 per 100 returned in full mode (10 at least); before the call its limit is its most.
 */
class Aate9937HeliusPriceTest {
    private val host = "mainnet.helius-rpc.com"
    private fun body(opts: JSONObject) = JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "getTransactionsForAddress")
        .put("params", JSONArray().put("addr").put(opts)).toString()

    @Test fun theBirthReadIsTenCreditsNotAHundred() {
        val birth = body(JSONObject().put("transactionDetails", "signatures").put("sortOrder", "asc").put("limit", 1))
        assertEquals(10.0, Economy.creditsFor(host, "/", listOf("getTransactionsForAddress"), birth), 0.0)
    }

    @Test fun fullModeIsTenPerHundredOfItsLimitRoundedUp() {
        assertEquals(10.0, Economy.gtfaCredits9937(JSONObject().put("transactionDetails", "full").put("limit", 100)), 0.0)
        assertEquals(20.0, Economy.gtfaCredits9937(JSONObject().put("transactionDetails", "full").put("limit", 150)), 0.0)
        assertEquals(10.0, Economy.gtfaCredits9937(JSONObject().put("transactionDetails", "full").put("limit", 1)), 0.0)
        assertEquals(100.0, Economy.gtfaCredits9937(JSONObject().put("transactionDetails", "full")), 0.0)   // default 1,000
        assertEquals(10.0, Economy.gtfaCredits9937(null), 0.0)   // signatures is the default mode
    }

    @Test fun aBatchSumsEachCallAndAnUnreadBodyKeepsTheUpperBound() {
        val one = JSONObject(body(JSONObject().put("transactionDetails", "full").put("limit", 100)))
        val batch = JSONArray().put(one).put(JSONObject().put("method", "getAccountInfo").put("params", JSONArray())).toString()
        assertEquals(11.0, Economy.creditsFor(host, "/", listOf("getTransactionsForAddress", "getAccountInfo"), batch), 0.0)
        assertEquals(100.0, Economy.creditsFor(host, "/", listOf("getTransactionsForAddress"), ""), 0.0)
        assertEquals(100.0, Economy.creditsFor(host, "/", listOf("getTransactionsForAddress"), "{not json"), 0.0)
        // every other method keeps its price, with or without the body
        assertEquals(1.0, Economy.creditsFor(host, "/", listOf("getTransaction"), "{}"), 0.0)
        assertEquals(10.0, Economy.creditsFor(host, "/", listOf("getAsset")), 0.0)
        assertEquals(100.0, Economy.creditsFor("api.helius.xyz", "/v0/addresses/x/transactions", emptyList()), 0.0)
    }
}
