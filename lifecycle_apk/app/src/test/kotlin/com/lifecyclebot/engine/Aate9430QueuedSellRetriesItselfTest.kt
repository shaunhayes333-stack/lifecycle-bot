package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9430 — a queued non-emergency sell wakes its own retry at the 5 s B1 cap, not the main loop's next pass (LDR +14 s -> +235 s). */
class Aate9430QueuedSellRetriesItselfTest {
    @Test fun normalAndEmergencyEachWakeTheirOwn() {
        PendingSellQueue.clear()
        val urgent = ArrayList<String>(); val normal = ArrayList<String>()
        PendingSellQueue.urgentRetry8387 = { m, _ -> urgent += m }
        PendingSellQueue.normalRetry9430 = { m, _ -> normal += m }
        try {
            PendingSellQueue.add("MintE", "E", "DEEP_CATASTROPHE_EXIT_-45PCT:PENDING_RETRY")
            PendingSellQueue.add("MintN", "N", "THESIS_TIME_STOP_7739_LAUNCH_EARLY_12PCT")
            assertEquals(listOf("MintE"), urgent)
            assertEquals(listOf("MintN"), normal)
            assertEquals(1, PendingSellQueue.take8387("MintN")!!.retryCount)
        } finally { PendingSellQueue.urgentRetry8387 = null; PendingSellQueue.normalRetry9430 = null; PendingSellQueue.clear() }
        assertEquals(5_000L, com.lifecyclebot.engine.sell.ProtectiveExitClass7807.capNormalWindowMs(Long.MAX_VALUE))
    }

    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(s.contains("PendingSellQueue.normalRetry9430 = { mint, reason -> normalPendingSell9430(mint, reason) }"))
        val fn = s.substringAfter("private fun normalPendingSell9430(").substringBefore("private val RAPID_WAKE_PCT_8008")
        assertTrue(fn.contains("val sell = PendingSellQueue.take8387(mint) ?: return@launch"))
        assertTrue(fn.contains("executor.requestSell(ts, com.lifecyclebot.engine.sell.CloseLease.canonicalReason(sell.reason), wallet, wallet.getSolBalance())"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9430."))
    }
}
