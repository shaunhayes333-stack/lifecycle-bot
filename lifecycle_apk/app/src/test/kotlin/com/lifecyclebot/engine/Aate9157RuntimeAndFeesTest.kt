package com.lifecyclebot.engine

import com.lifecyclebot.network.CachedDns9157
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9157 — cached DNS on the shared client, no automatic heap map with live money open, buy rows show their fee. */
class Aate9157RuntimeAndFeesTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun dns_cache_windows() {
        assertTrue(CachedDns9157.fresh9157(1_000L, 1_000L + CachedDns9157.TTL_MS_9157 - 1))
        assertFalse(CachedDns9157.fresh9157(1_000L, 1_000L + CachedDns9157.TTL_MS_9157))
        assertTrue(CachedDns9157.staleUsable9157(1_000L, 1_000L + CachedDns9157.STALE_MS_9157 - 1))
        assertFalse(CachedDns9157.staleUsable9157(1_000L, 1_000L + CachedDns9157.STALE_MS_9157))
        assertTrue(src("network/SharedHttpClient.kt").contains(".dns(CachedDns9157)"))
        assertTrue(CachedDns9157.line9157().startsWith("dnsCache9157[hosts="))
    }

    @Test fun no_automatic_heap_map_with_live_money_open() {
        val h = src("engine/HeapMap8866.kt")
        assertTrue(h.indexOf("if (liveOpen9157())") in 0 until h.indexOf("start8866(app, \"auto-pressure\""))
    }

    @Test fun buy_rows_show_their_fee() {
        assertTrue(src("engine/TradeJournal.kt").contains("val feeSol = sellAmounts?.fee ?: (if (isBuy) e.feeSol.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0 else 0.0)"))
    }
}
