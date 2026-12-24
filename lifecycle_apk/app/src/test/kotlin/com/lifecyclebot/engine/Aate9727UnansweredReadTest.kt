package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeliusCreditEconomy7881 as Economy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9727 — a read nobody answered says nothing about the coin, and a page of the newest trades is not the launch. */
class Aate9727UnansweredReadTest {
    @Test fun `a history page the wire will refuse is never admitted, and the decision's own reads still go out`() {
        val now = System.currentTimeMillis()
        var sent = 0
        while (sent < 20_000 && Economy.authorizeWire8397("api.helius.xyz", "/v0/addresses/x/transactions", emptyList(), null, now)) sent++
        assertTrue("the tier's share of the day is spent", sent in 1 until 20_000)
        assertTrue(Economy.wireWouldRefuse9727(Economy.Consumer.SWAP_CANDLES, 100.0, now))
        assertNull("no job starts for a read that cannot go out", Economy.reserve8386(Economy.Consumer.SWAP_CANDLES, 100.0, false, now))
        val stage = Economy.reserveStage9727(Economy.Consumer.SWAP_CANDLES, 100.0, now)
        val held = Economy.reserve8386(Economy.Consumer.SWAP_CANDLES, 100.0, true, now)
        for ((who, lease) in listOf("a waiting decision" to stage, "a held chart" to held)) {
            assertNotNull("$who is paid from the decision reserve", lease)
            assertTrue(Economy.authorizeWire8397("api.helius.xyz", "/v0/addresses/x/transactions", emptyList(), lease, now))
            assertFalse("one lease, one page", Economy.authorizeWire8397("api.helius.xyz", "/v0/addresses/x/transactions", emptyList(), lease, now))
            Economy.finish8386(lease!!)
        }
        assertFalse(Economy.admit(Economy.Consumer.BUNDLE_SCAN, 100.0, now))
        assertFalse("a one-credit decision read is not a history page", Economy.wireWouldRefuse9727(Economy.Consumer.DECISION_TAPE_8397, 1.0, now))
        assertTrue(Economy.authorizeWire8397("mainnet.helius-rpc.com", "/", listOf("getMultipleAccounts"), null, now))
    }

    @Test fun `the first block is read only from a page that reaches the launch`() {
        val born = 1_800_000_000_000L
        assertTrue("fewer than a page: all of the coin's trades", BundleDetector.reachesLaunch9727(false, born + 600_000L, null))
        assertTrue("a full page that still starts at the birth", BundleDetector.reachesLaunch9727(true, born + 1_000L, born))
        assertFalse("a busy coin's newest 80 trades", BundleDetector.reachesLaunch9727(true, born + 45_000L, born))
        assertFalse("a full page of a coin with no known birth", BundleDetector.reachesLaunch9727(true, born, null))
    }

    @Test fun `an unanswered bundle read is not kept as an answer`() {
        val mint = "Unanswered9727" + "1".repeat(26) + "pump"
        kotlinx.coroutines.runBlocking { BundleDetector.analyze(mint, "X", "00000000-0000-0000-0000-000000009727") }
        assertNull(BundleDetector.cachedFresh7763(mint))
        assertEquals(44, mint.length)
    }
}
