package com.lifecyclebot.engine

import com.lifecyclebot.network.JupiterHolders8128
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9855 (R400) — every watched coin in each 3 s Jupiter token request, up to 100, with its organic score and 5-minute flow. */
class Aate9854JupiterBatchTest {
    private val mint = "Hold8128Mint".padEnd(44, 'H')

    @Test fun oneAnswerCarriesEachCoinsOwnHoldersScoreAndFiveMinuteFlow() {
        val other = "Other9854".padEnd(44, 'O')
        val body = """[{"id":"$mint","holderCount":50,"organicScore":12.5,"audit":{"topHoldersPercentage":33.1},
            "stats5m":{"numBuys":7,"numSells":3,"buyVolume":120.5,"sellVolume":40.0,"numOrganicBuyers":4}},
            {"id":"$other","holderCount":9}]"""
        val all = JupiterHolders8128.parseAll9854(body, 9L)
        val r = all[mint]!!
        assertEquals(setOf(mint, other), all.keys)
        assertEquals(9, all[other]!!.holders)
        assertNull(all[other]!!.organicScore)
        assertTrue(JupiterHolders8128.parseAll9854("[invalid JSON", 1L).isEmpty())
        assertEquals(50, r.holders); assertEquals(12.5, r.organicScore!!, 1e-9); assertEquals(33.1, r.topHoldersPct!!, 1e-9)
        assertEquals(7, r.buys5m); assertEquals(3, r.sells5m); assertEquals(120.5, r.buyVolume5m!!, 1e-9)
        assertEquals(40.0, r.sellVolume5m!!, 1e-9); assertEquals(4, r.organicBuyers5m); assertEquals(9L, r.atMs)
        val bare = JupiterHolders8128.parseAll9854("""[{"id":"$mint"}]""", 1L)[mint]!!
        assertNull("a field Jupiter left out stays null, never a guess", bare.organicScore)
        assertNull(bare.holders)
    }

    @Test fun eachRequestCarriesTheStalestWatchedCoinsUpToOneHundred() {
        val now = 10_000L
        val watched = (0 until 150).associate { "m$it" to now - it }
        val b = JupiterHolders8128.batch9854(watched, { k -> if (k == "m5") 50L else if (k == "m7") null else 100L }, now)
        assertEquals(JupiterHolders8128.BATCH_9854, b.size)
        assertEquals(listOf("m7", "m5"), b.take(2))
        assertTrue("a coin nobody asked about for two minutes drops out",
            JupiterHolders8128.batch9854(mapOf("old" to 0L), { null }, JupiterHolders8128.WATCH_MS_9854 + 1L).isEmpty())
    }

    @Test fun theRequestGoesToJupitersDocumentedHostWithTheKey() {
        val s = File("src/main/kotlin/com/lifecyclebot/network/JupiterHolders8128.kt").readText()
        assertTrue(s.contains("\"https://api.jup.ag/tokens/v2/search?query=\""))
        assertTrue(s.contains("get8128(SEARCH_URL_8128 + mints.joinToString(\",\"))"))
        assertTrue(s.contains(".apply { if (key.isNotBlank()) header(\"x-api-key\", key) }"))
    }
}
