package com.lifecyclebot.engine

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Aate9645ExitSettlementTest {
    private fun token(i: Int, raw: String, decimals: Int = 6) =
        JSONObject().put("accountIndex", i).put("owner", "owner").put("mint", "mint")
            .put("uiTokenAmount", JSONObject().put("amount", raw).put("decimals", decimals))
    private fun tx(pre: JSONArray = JSONArray().put(token(1, "10")),
                   post: JSONArray = JSONArray().put(token(1, "0"))) =
        JSONObject().put("transaction", JSONObject().put("signatures", JSONArray().put("sig"))
            .put("message", JSONObject().put("accountKeys", JSONArray().put("owner").put("a").put("b"))))
            .put("meta", JSONObject().put("err", JSONObject.NULL).put("fee", 5000)
                .put("preBalances", JSONArray().put(100000000L).put(2000000).put(2000000))
                .put("postBalances", JSONArray().put(110000000L).put(2000000).put(2000000))
                .put("preTokenBalances", pre).put("postTokenBalances", post))
    private fun read(t: JSONObject) = TradeVerifier.parseTransactionForOwner(t, "owner", "mint", "sig")

    @Test fun incompleteOrDifferentTransactionsCannotSupplyAZeroRemainder() {
        for (field in listOf("preTokenBalances", "postTokenBalances", "err", "fee")) {
            assertNull(field, read(tx().also { it.getJSONObject("meta").remove(field) }))
        }
        assertNull(read(tx().also { it.getJSONObject("transaction").getJSONArray("signatures").put(0, "other") }))
        for (bad in listOf("-1", "3.5", "", "foo", "18446744073709551616"))
            assertNull(read(tx(post = JSONArray().put(token(1, bad)))))
        assertNull(read(tx(post = JSONArray().put(token(1, "0", 9)))))
        assertNull(read(tx(post = JSONArray().put(token(1, "2")).put(token(1, "2")))))
        assertNull(read(tx(post = JSONArray())))
    }

    @Test fun validClosureRequiresPresentBalancesAndExcludesRent() {
        val closed = tx(post = JSONArray())
        closed.getJSONObject("meta").getJSONArray("postBalances").put(1, 0L)
        val parsed = requireNotNull(read(closed))
        assertTrue(parsed.preExisted)
        assertFalse(parsed.postExisted)
        assertEquals(BigInteger.TEN, parsed.rawBefore - parsed.rawAfter)
        assertEquals(2_000_000L, parsed.closedRentLamports)
        assertEquals(8_000_000L, TradeVerifier.sellSolReceived7928(parsed.solBefore, parsed.solAfter, parsed.closedRentLamports))
    }

    @Test fun rpcTimeDoesNotAccumulateAnotherBackoffAfterDeadline() {
        assertEquals(0L, TradeVerifier.remainingBackoff9645(8000L, 10000L, 12000L))
        assertEquals(0L, TradeVerifier.remainingBackoff9645(8000L, 10000L, 10000L))
        assertEquals(1L, TradeVerifier.remainingBackoff9645(8000L, 10000L, 9999L))
        assertEquals(2000L, TradeVerifier.remainingBackoff9645(2000L, 10000L, 1000L))
    }

    @Test fun oneMissingAccountAmongSeveralIsNotAProvenDelta() {
        val both = JSONArray().put(token(1, "10")).put(token(2, "3"))
        val one = JSONArray().put(token(2, "3"))
        assertNull(read(tx(both, one)))
        assertNull(read(tx(one, both)))
        val closed = tx(both, one)
        closed.getJSONObject("meta").getJSONArray("postBalances").put(1, 0L)
        val parsed = requireNotNull(read(closed))
        assertEquals(BigInteger.TEN, parsed.rawBefore - parsed.rawAfter)
        assertEquals(2_000_000L, parsed.closedRentLamports)
    }

    @Test fun transfersBetweenOwnerAccountsAreNotAFullSale() {
        val pre = JSONArray().put(token(1,"10")).put(token(2, "3"))
        for (rows in listOf(JSONArray().put(token(1, "0")).put(token(2, "13")),
                JSONArray().put(token(2, "13")).put(token(1, "0")))) {
            val parsed = requireNotNull(read(tx(pre, rows)))
            assertEquals(BigInteger.ZERO, parsed.rawBefore - parsed.rawAfter)
        }
        val partial = requireNotNull(read(tx(pre, JSONArray().put(token(1, "0")).put(token(2, "8")))))
        assertEquals(BigInteger.valueOf(5L), partial.rawBefore - partial.rawAfter)
    }

    @Test fun simultaneousVerifierClaimsHaveOneOwnerAndAnOldResultCannotClearTheNextOne() {
        val mint = "proof-${System.nanoTime()}"
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        try {
            val claims = (1..32).map { idx ->
                pool.submit<Boolean> {
                    start.await()
                    TradeVerifier.beginSell(mint, "signature-$idx", "STOP")
                }
            }
            start.countDown()
            assertEquals(1, claims.count { it.get(3L, TimeUnit.SECONDS) })
            val old = requireNotNull(TradeVerifier.activeSellSig(mint))
            assertTrue(TradeVerifier.endSell(mint, old))
            assertTrue(TradeVerifier.beginSell(mint, "replacement", "STOP"))
            assertFalse(TradeVerifier.endSell(mint, old))
            assertEquals("replacement", TradeVerifier.activeSellSig(mint))
        } finally {
            start.countDown()
            pool.shutdownNow()
            TradeVerifier.activeSellSig(mint)?.let { TradeVerifier.endSell(mint, it) }
        }
    }

    @Test fun historicalBuyPartialAndSellRetainTheirOriginalRawAmountsAndCash() {
        val mint = "9o3iDgNPnZTMF8GcXKxzFTxRqme9mJw5WF7RnXtMpump"
        val owner = "BpDDptyWCTkNzPUUGRJJKbiPRS5skRho1J6shur4uUrG"
        val legs = listOf("buy", "partial", "close").map { name ->
            val result = JSONObject(javaClass.getResourceAsStream("/forensics/rowley-8253/$name.json")!!
                .bufferedReader().use { it.readText() }).getJSONObject("result")
            val sig = result.getJSONObject("transaction").getJSONArray("signatures").getString(0)
            requireNotNull(TradeVerifier.parseTransactionForOwner(result, owner, mint, sig)).also {
                assertEquals(result.optLong("blockTime") * 1000L, it.blockTimeMs9645)
            }
        }
        val (buy, partial, close) = legs
        assertEquals(BigInteger("158329976511"), buy.rawAfter)
        assertEquals(buy.rawAfter, partial.rawBefore)
        assertEquals(BigInteger("63331990605"), partial.rawAfter)
        assertEquals(partial.rawAfter, close.rawBefore)
        assertEquals(BigInteger.ZERO, close.rawAfter)
        assertEquals(29_891_786L, TradeVerifier.buySolSpent7928(buy.solBefore, buy.solAfter, buy.ataRentLamports))
        assertEquals(17_153_559L, TradeVerifier.sellSolReceived7928(partial.solBefore, partial.solAfter, partial.closedRentLamports))
        assertEquals(11_358_235L, TradeVerifier.sellSolReceived7928(close.solBefore, close.solAfter, close.closedRentLamports))
    }
}
