package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeliusSwapCandles7819
import com.lifecyclebot.engine.truth.LiveBootRecovery8074
import com.lifecyclebot.network.DexScreenerSocialSource
import com.lifecyclebot.network.HeliusSupplyBatch8533
import com.lifecyclebot.network.TokenAccountsStream9216
import com.lifecyclebot.perps.InsiderWalletTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9732 — ten more register items, from the 25 December phone report: R028 R029 R018 R032 R017 R038 R034 R016 R030 R039. */
class Aate9732NextTenTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun read(body: String) = TokenAccountsStream9216.readAnswered9732(body.byteInputStream())

    @Test fun r028_a_refused_wallet_read_is_not_an_empty_wallet() {
        assertNull("the node's own refusal inside a 200", read("""{"jsonrpc":"2.0","error":{"code":429,"message":"Too many requests"},"id":1}"""))
        assertEquals("a wallet that is really empty", 0, read("""{"jsonrpc":"2.0","result":{"value":[]},"id":1}""")!!.size)
        assertEquals(1, read("""{"result":{"value":[{"account":{"data":{"parsed":{"info":{"mint":"M1","tokenAmount":{"uiAmount":5.0,"decimals":6}}}}}}]}}""")!!.size)
        val t = src("perps/InsiderWalletTracker.kt")
        val fetch = t.substringAfter("suspend fun fetchHoldings(").substringBefore("suspend fun fetchRecentTransactions(")
        assertTrue("no snapshot is written on no answer", fetch.indexOf("return@withContext null") in 1 until fetch.indexOf("holdingsCache[walletAddress] = result"))
        assertTrue(t.contains("val current = fetchHoldings(wallet.address) ?: return@forEach"))
    }

    @Test fun r029_the_first_look_is_a_baseline_and_r018_the_node_limiter_is_asked_first() {
        val t = src("perps/InsiderWalletTracker.kt")
        val scan = t.substringAfter("private suspend fun scanForSignalsInner8305()")
        assertTrue(scan.indexOf("baselines9732.incrementAndGet()") in 1 until scan.indexOf("action = \"NEW_POSITION\""))
        val rpc = t.substringAfter("private suspend fun rpcGetTokenAccounts(")
        assertTrue(rpc.indexOf("KeylessRpc8359.beforeCall8359(SOLANA_RPC)) return@withContext null") in 1 until rpc.indexOf("client.newCall(request)"))
    }

    @Test fun r039_what_a_trader_holds_is_remembered_between_scans() {
        val now = 1_000_000_000L
        val w = InsiderWalletTracker.worthOf9732(listOf("MintC", "MintA", "MintB", "MintA"), now)
        assertTrue(w.holds("MintB", now + 5 * 60_000L))   // the next scan is five minutes away
        assertFalse(w.holds("MintD", now))
        assertFalse("an old read says nothing", w.holds("MintB", now + InsiderWalletTracker.WORTH_MAX_AGE_MS_9732 + 1))
    }

    @Test fun r032_a_blind_wallet_asks_once_a_gap() {
        val t = 5_000_000_000L
        assertTrue(LiveBootRecovery8074.claimSee9732(t))
        assertFalse(LiveBootRecovery8074.claimSee9732(t + LiveBootRecovery8074.SEE_GAP_MS_9732 - 1))
        assertTrue(LiveBootRecovery8074.claimSee9732(t + LiveBootRecovery8074.SEE_GAP_MS_9732))
        assertTrue("still blind after three minutes", LiveBootRecovery8074.blindPure8074(t, t + 1, t + 3 * 60_000L))
        assertTrue("still refused", src("engine/truth/LiveBootRecovery8074.kt").substringAfter("askToSee9732(nowMs)\n").trimStart().startsWith("return \"WALLET_BLIND_8074\""))
    }

    @Test fun r017_one_component_cannot_flood_the_log() {
        val at = 7_000_000_000L
        val c = "Flood9732"
        assertEquals(ErrorLogger.INFO_PER_SECOND_9732, (1..500).count { ErrorLogger.infoRoom9732(c, at) })
        assertTrue("another component is untouched", ErrorLogger.infoRoom9732("Other9732", at))
        assertTrue("the next second is new", ErrorLogger.infoRoom9732(c, at + 1_000L))
        assertEquals(500, (1..500).count { ErrorLogger.infoRoom9732("BotService", at) })
        assertTrue("only INFO", src("engine/ErrorLogger.kt").contains("if (level == Level.INFO && !infoRoom9732(component"))
    }

    @Test fun r038_the_birth_read_asks_for_a_page_the_budget_lets_out() {
        val step = src("engine/truth/TokenBirthHydrator7441.kt").substringAfter("private fun createOnlyBirth9727(").substringBefore("internal fun shortPageEnds9513(")
        assertTrue(step.contains("fetchPage(rpc, account, null, SHORT_PAGE_9513)"))
        val budget = com.lifecyclebot.network.DataBudget9369
        fun held(limit: Int) = budget.background9597("api.mainnet-beta.solana.com", "/", listOf("getSignaturesForAddress"), """{"params":["x",{"limit":$limit}]}""")
        assertTrue("what it asked before", held(1_000))
        assertFalse("what it asks now", held(com.lifecyclebot.engine.truth.TokenBirthHydrator7441.SHORT_PAGE_9513))
    }

    @Test fun r034_zANT_a_coin_we_never_watched_may_read_its_chart() {
        val h = HeliusSwapCandles7819; h.resetChartless9732()
        try {
            val t = 1_798_144_860_556L; val near = HeliusSwapCandles7819.PRIORITY_NEAR_DECISION_8284
            assertTrue(h.claimChartless9732("6beEYC", near, 1, t))
            assertFalse("a coin with a chart", h.claimChartless9732("charted", near, HeliusSwapCandles7819.CHARTLESS_BARS_9732, t))
            assertFalse("a coin no lane is deciding on", h.claimChartless9732("bulk", near - 1, 0, t))
            repeat(HeliusSwapCandles7819.CHARTLESS_PER_HOUR_9732 - 1) { assertTrue(h.claimChartless9732("c$it", near, 0, t)) }
            assertFalse("the hour is spent", h.claimChartless9732("late", near, 0, t + 1))
            assertTrue(h.claimChartless9732("nextHour", near, 0, t + 3_600_000L))
        } finally { h.resetChartless9732() }
    }

    @Test fun r016_a_refused_supply_batch_does_not_shut_its_coins_out() {
        val b = HeliusSupplyBatch8533; b.resetForTest9732()
        try {
            b.unanswered9732(listOf("A", "B"), 1_000L, own = true)
            assertTrue(b.resting9732(1_000L + HeliusSupplyBatch8533.OWN_WAIT_MS_9732 - 1))
            assertFalse(b.resting9732(1_000L + HeliusSupplyBatch8533.OWN_WAIT_MS_9732))
            assertTrue(b.statusLine(), b.statusLine().contains("failed=0 ownWaits9732=1"))
        } finally { b.resetForTest9732() }
    }

    @Test fun r030_a_header_lookup_rests_and_keeps_its_own_label() {
        val s = src("network/DexScreenerSocialSource.kt")
        assertFalse("never the pair lookups' label", s.contains("host = \"dexscreener\""))
        val t = 9_000_000_000_000L
        DexScreenerSocialSource.ordersRefused9732("Mint9732", t)
        assertTrue(DexScreenerSocialSource.ordersResting9732(t + DexScreenerSocialSource.ORDER_REST_MS_9732 - 1))
        assertFalse(DexScreenerSocialSource.ordersResting9732(t + DexScreenerSocialSource.ORDER_REST_MS_9732))
        DexScreenerSocialSource.ordersRefused9732("Mint9732", 0L)
    }
}
