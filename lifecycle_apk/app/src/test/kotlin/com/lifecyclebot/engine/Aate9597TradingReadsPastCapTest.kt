package com.lifecyclebot.engine

import com.lifecyclebot.network.DataBudget9369 as B
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9597 — owner, 17 Dec: past the 10 GB data cap the bot stood still (5.0.9595 13:22 and 5.0.9596 14:57 reports:
 * today=15216MB / 15755MB, refusedHttp=55835 / 67850, every safety read refused, 20 -> admitted 0). Past the cap trading
 * reads go on; streams stay shut and background research waits.
 */
class Aate9597TradingReadsPastCapTest {
    private fun sigs(limit: Int) = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"getSignaturesForAddress\",\"params\":[\"M\",{\"limit\":$limit,\"commitment\":\"confirmed\"}]}"

    @Test fun tradingReadsAreNotBackground() {
        // the reads the two reports show refused: RugCheck, the public RPC account reads, DexScreener, pump.fun
        assertFalse(B.background9597("api.rugcheck.xyz", "/v1/tokens/M/report", emptyList(), ""))
        assertFalse(B.background9597("api.mainnet-beta.solana.com", "/", listOf("getAccountInfo"), "{\"method\":\"getAccountInfo\"}"))
        assertFalse(B.background9597("solana-rpc.publicnode.com", "/", listOf("getTokenSupply"), ""))
        assertFalse(B.background9597("mainnet.helius-rpc.com", "/", listOf("getAccountInfo"), ""))
        assertFalse(B.background9597("api.dexscreener.com", "/latest/dex/tokens/M", emptyList(), ""))
        assertFalse(B.background9597("frontend-api-v3.pump.fun", "/coins/M", emptyList(), ""))
    }

    @Test fun backgroundResearchStillWaits() {
        assertTrue(B.background9597("superbrain-x.aws-ap-northeast-1.turso.io", "/v2/pipeline", emptyList(), ""))
        assertTrue(B.background9597("t.me", "/s/channel", emptyList(), ""))
        assertTrue(B.background9597("api.geckoterminal.com", "/api/v2/networks/solana/pools/P/ohlcv/minute", emptyList(), ""))
        assertTrue(B.background9597("api.helius.xyz", "/v0/addresses/A/transactions", emptyList(), ""))
    }

    @Test fun onlyTheLongHistoryPageWaits() {
        assertTrue(B.background9597("api.mainnet-beta.solana.com", "/", listOf("getSignaturesForAddress"), sigs(1000)))
        assertFalse("the 200-row short page (9513) is a trading read", B.background9597("api.mainnet-beta.solana.com", "/", listOf("getSignaturesForAddress"), sigs(200)))
        assertTrue("an unreadable limit is the node's default 1,000", B.background9597("api.mainnet-beta.solana.com", "/", listOf("getSignaturesForAddress"), ""))
        assertEquals(200, B.LONG_HISTORY_ROWS_9597)
    }

    @Test fun theCapAndTheStreamsAreUnchanged() {
        assertEquals(10_000_000_000L, B.DAY_BUDGET_BYTES_9369)
        assertEquals(2, B.band9390(10_000_000_000L))
        val d = File("src/main/kotlin/com/lifecyclebot/network/DataBudget9369.kt").readText()
        assertTrue(d.contains("if (spent && (doorRead9425(req) || !background9597(req.url.host, req.url.encodedPath, methods, body))) { pastCapLet9597.incrementAndGet(); return chain.proceed(req) }"))
        assertTrue(d.contains("fun spent9369(nowMs: Long = System.currentTimeMillis()): Boolean = usedToday9369(nowMs) >= TRADING_CEILING_BYTES_9390"))
        val w = File("src/main/kotlin/com/lifecyclebot/network/HeliusWebSocket.kt").readText()
        assertTrue("no new per-mint stream past the cap", w.contains("if (DataBudget9369.spent9369()) return"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9597."))
    }
}
