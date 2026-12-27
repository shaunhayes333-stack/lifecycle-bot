package com.lifecyclebot.engine.truth

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HolderMissRetryTest {
    private fun trade(mint: String, atMs: Long, now: Long) {
        TradeTape8100.note8285(mint, 3.0e-8, 1.0, 3.3e7, true, TradeTape8100.SRC_HELIUS_8169,
            signature = "holder-$mint-$atMs", eventMs = atMs, recvMs = now, wallet = "test-holder")
    }

    @Test fun cachedEmptyListReopensOnlyForALaterTradeInTheSameMint() {
        val now = System.currentTimeMillis()
        val mint = "ChangedEmptyHolderTestBBBBBBBBBBBBBBBBBpump"
        val prior = JSONObject()
        val miss = OnChainHolderConcentration7379.HolderMiss(now)
        miss.noteEmptyList(prior to now - 25_000L, prior)
        assertFalse(miss.changedSinceEmpty(mint, now))
        trade(mint, now - 1_000L, now)
        assertTrue(miss.changedSinceEmpty(mint, now))
        assertFalse(miss.changedSinceEmpty(mint.lowercase(), now))
        assertFalse(miss.changedSinceEmpty(mint, now - 1_001L))
    }

    @Test fun transportMissNewResponseAndRecentListKeepTheirCooldown() {
        val now = System.currentTimeMillis()
        val mint = "UnchangedEmptyHolderTestBBBBBBBBBBBBBBBpump"
        trade(mint, now - 1_000L, now)
        val miss = OnChainHolderConcentration7379.HolderMiss(now)
        val prior = JSONObject()
        assertFalse(miss.changedSinceEmpty(mint, now))
        miss.noteEmptyList(null, prior)
        assertFalse(miss.changedSinceEmpty(mint, now))
        miss.noteEmptyList(prior to now - 30_000L, JSONObject())
        assertFalse(miss.changedSinceEmpty(mint, now))
        miss.noteEmptyList(prior to now - 14_999L, prior)
        assertFalse(miss.changedSinceEmpty(mint, now))
        assertTrue(miss.changedSinceEmpty(mint, now + 1L))
        miss.noteEmptyList(prior to now - 1_000L, prior)
        assertFalse(miss.changedSinceEmpty(mint, now + 20_000L))
    }
}
