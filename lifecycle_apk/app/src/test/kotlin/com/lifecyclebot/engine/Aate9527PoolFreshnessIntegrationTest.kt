package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.OnChainDepth8038
import com.lifecyclebot.network.PoolVirtualQuote8952
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Actual reserve acceptance: the delayed answer must not replace the fresh held reserve or its observation time. */
class Aate9527PoolFreshnessIntegrationTest {
    private fun vault(mint: String, amount: String, decimals: Int) = JSONObject().put("data", JSONObject()
        .put("parsed", JSONObject().put("info", JSONObject().put("mint", mint)
            .put("tokenAmount", JSONObject().put("uiAmountString", amount).put("decimals", decimals)))))

    private fun pumpAccount(virtualRaw: Long): JSONObject {
        val bytes = ByteArray(301)
        intArrayOf(241, 154, 109, 4, 17, 177, 109, 188).forEachIndexed { i, n -> bytes[i] = n.toByte() }
        val encoded = java.math.BigInteger.valueOf(virtualRaw).toByteArray()
        for (i in 0 until 16) bytes[245 + i] =
            if (i < encoded.size) encoded[encoded.size - 1 - i] else if (virtualRaw < 0L) (-1).toByte() else 0
        return JSONObject().put("data", JSONArray().put(java.util.Base64.getEncoder().encodeToString(bytes)).put("base64"))
    }

    @Test fun aDelayedConstantProductAnswerCannotRollBackTheHeldReserve() {
        val mint = "freshness9527-full-mint"
        val owner = OnChainDepth8038.RAYDIUM_CPMM
        fun accept(at: Long, sol: String) = OnChainDepth8038.accept8418(mint, "freshness9527-pool", owner,
            vault(mint, "500000", 6), vault(OnChainDepth8038.WSOL, sol, 9), null, at)
        assertEquals(OnChainDepth8038.Accept8418.CONSTANT_PRODUCT, accept(2_000L, "60"))
        accept(1_000L, "1")
        val current = OnChainDepth8038.freshRead8198(mint, 5_000L, 2_001L)
        assertNotNull(current)
        assertEquals(2_000L, current!!.atMs)
        assertEquals(60.0, current.quoteSol, 0.0)
        assertEquals(500000.0, current.baseTokens, 0.0)
    }

    @Test fun aRejectedNewerPoolDoesNotSuppressValidOlderReserves() {
        val mint = "invalid-newer9527-full-mint"
        val owner = OnChainDepth8038.RAYDIUM_CPMM
        assertEquals(OnChainDepth8038.Accept8418.NOT_COIN_SOL, OnChainDepth8038.accept8418(mint,
            "bad9527-pool", owner, vault("different-full-mint", "500000", 6),
            vault(OnChainDepth8038.WSOL, "80", 9), null, 2_000L))
        assertEquals(OnChainDepth8038.Accept8418.CONSTANT_PRODUCT, OnChainDepth8038.accept8418(mint,
            "valid9527-pool", owner, vault(mint, "500000", 6),
            vault(OnChainDepth8038.WSOL, "30", 9), null, 1_000L))
        assertEquals(1_000L, OnChainDepth8038.freshRead8198(mint, 5_000L, 2_001L)!!.atMs)
    }

    @Test fun delayedVaultsUseTheirOwnVirtualReservesWhileTheSharedCacheKeepsTheNewerPublisher() {
        for ((i, raw) in listOf(5_000_000_000L, 0L, -3_000_000_000L).withIndex()) {
            val mint = "same-response9527-mint-$i"
            val pool = "SameResponse9527Pool$i".padEnd(32, '1')
            // A newer swap/other pool reader has already advanced the shared cache.
            PoolVirtualQuote8952.note8952(pool, 20_000_000_000.0, 2_000L)
            assertEquals(OnChainDepth8038.Accept8418.CONSTANT_PRODUCT, OnChainDepth8038.accept8418(mint,
                pool, OnChainDepth8038.PUMP_AMM, vault(mint, "500000", 6),
                vault(OnChainDepth8038.WSOL, "10", 9), pumpAccount(raw), 1_000L))
            val current = OnChainDepth8038.freshRead8198(mint, 5_000L, 2_001L)!!
            assertEquals(10.0 + raw / 1e9, current.quoteSol, 0.0)
            assertEquals(1_000L, current.atMs)
            assertEquals(30.0, PoolVirtualQuote8952.effectiveSol8952(pool, 10.0)!!, 0.0)
        }
    }

    @Test fun aPairedAssetUsesTheSameResponsesRawQuoteUnitsAndDecimals() {
        val mint = "paired-response9527-full-mint"
        val quote = "paired-response9527-quote-mint"
        val pool = "PairedResponse9527Pool".padEnd(32, '1')
        PoolVirtualQuote8952.note8952(pool, 11_000_000.0, 2_000L)
        val previousRate = OnChainDepth8038.rateFor9105
        try {
            OnChainDepth8038.rateFor9105 = { _, _, _ -> 0.5 }
            assertEquals(OnChainDepth8038.Accept8418.CONSTANT_PRODUCT, OnChainDepth8038.accept8418(mint,
                pool, OnChainDepth8038.PUMP_AMM, vault(mint, "500000", 6), vault(quote, "500", 6),
                pumpAccount(5_000_000L), 1_000L))
            assertEquals(252.5, OnChainDepth8038.freshRead8198(mint, 5_000L, 2_001L)!!.quoteSol, 0.0)
            assertEquals(511.0, PoolVirtualQuote8952.effectiveUnits9105(pool, 500.0, 6)!!, 0.0)
        } finally { OnChainDepth8038.rateFor9105 = previousRate }
    }

    @Test fun aMissingSameResponseFieldCannotImportAFutureCachedVirtualReserve() {
        val mint = "future-virtual9527-full-mint"
        val pool = "FutureVirtual9527Pool".padEnd(32, '1')
        PoolVirtualQuote8952.note8952(pool, 20_000_000_000.0, 2_000L)
        val outcome = OnChainDepth8038.accept8418(mint, pool, OnChainDepth8038.PUMP_AMM,
            vault(mint, "500000", 6), vault(OnChainDepth8038.WSOL, "10", 9), null, 1_000L)
        assertEquals(OnChainDepth8038.Accept8418.OBSERVATION_UNSYNCED_9527, outcome)
        assertNull(OnChainDepth8038.freshRead8198(mint, 5_000L, 2_001L))
        assertEquals(30.0, PoolVirtualQuote8952.effectiveSol8952(pool, 10.0)!!, 0.0)
        // Once a vault response is at least as recent as that cached observation, the existing cache fallback works.
        assertEquals(OnChainDepth8038.Accept8418.CONSTANT_PRODUCT, OnChainDepth8038.accept8418(mint,
            pool, OnChainDepth8038.PUMP_AMM, vault(mint, "500000", 6),
            vault(OnChainDepth8038.WSOL, "10", 9), null, 2_001L))
        assertEquals(30.0, OnChainDepth8038.freshRead8198(mint, 5_000L, 2_002L)!!.quoteSol, 0.0)
    }
}
