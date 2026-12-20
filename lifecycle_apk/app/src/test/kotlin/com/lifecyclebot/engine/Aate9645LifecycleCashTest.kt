package com.lifecyclebot.engine

import android.content.Context
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Aate9645LifecycleCashTest {
    private val tracker = TokenLifecycleTracker
    private fun held(block: (String, File, (String) -> Unit) -> Unit) {
        val mint = "receipt-${System.nanoTime()}"
        val dir = Files.createTempDirectory("aate-lifecycle-9645-").toFile()
        val context = Mockito.mock(Context::class.java)
        Mockito.`when`(context.filesDir).thenReturn(dir)
        val app = tracker.javaClass.getDeclaredField("appCtx").apply { isAccessible = true }
        val previous = app.get(null)
        app.set(null, null)
        try {
            tracker.onBuyPending(mint, "LOT", "pump.fun", 1.0)
            tracker.onBuyConfirmed(mint, "purchase", 100.0)
            block(mint, File(dir, "token_lifecycle.json")) { method ->
                app.set(null, context)
                try {
                    tracker.javaClass.getDeclaredMethod(method).apply { isAccessible = true }.invoke(tracker)
                } finally { app.set(null, null) }
            }
        } finally {
            tracker.forceClearUnheld(mint, "fixture")
            tracker.purgeTerminalRecord(mint)
            app.set(null, previous)
            dir.deleteRecursively()
        }
    }

    @Test fun pendingIsNotPaidAndOldPartialCannotReopenAfterRestart() = held { mint, _, disk ->
        tracker.onSellPending(mint, "one")
        tracker.onSellPending(mint, "one")
        disk("saveToDisk")
        disk("restoreFromDisk")
        tracker.onSellSettled(mint, "one", 0.3, 70.0)
        tracker.onSellSettled(mint, "two", 0.2, 50.0)
        tracker.onSellSettled(mint, "three", 0.0, 0.0)
        disk("saveToDisk")
        disk("restoreFromDisk")
        tracker.onSellSettled(mint, "three", 0.7, 0.0)
        tracker.onSellSettled(mint, "one", 0.3, 70.0)
        tracker.onSellPending(mint, "two")
        disk("saveToDisk")
        disk("restoreFromDisk")
        tracker.onSellSettled(mint, "three", 0.9, 0.0)
        val r = requireNotNull(tracker.get(mint))
        assertEquals(1.2, r.solRecovered, 1e-12)
        assertEquals(0.2, r.realizedPnlSol, 1e-12)
        assertEquals(100.0, r.soldTokenQty, 0.0)
        assertEquals(listOf("one", "two", "three"), r.sellTxs)
        assertEquals(TokenLifecycleTracker.Status.CLEARED, r.status)
        tracker.onBuyPending(mint, "NEW", "jupiter", 0.5)
        tracker.onBuyConfirmed(mint, "new-buy", 25.0)
        tracker.onSellSettled(mint, "three", 0.7, 0.0)
        assertEquals(0.0, tracker.get(mint)!!.solRecovered, 0.0)
        assertEquals(25.0, tracker.get(mint)!!.currentWalletTokenQty, 0.0)
    }

    @Test fun legacySubmissionsAreUnresolvedAndNewReceiptsRemainDistinct() = held { mint, file, disk ->
        tracker.onSellPending(mint, "old")
        disk("saveToDisk")
        val rows = JSONArray(file.readText())
        val row = (0 until rows.length()).map { rows.getJSONObject(it) }.single { it.getString("mint") == mint }
        row.remove("sellSettlement9645")
        row.put("solRecovered", 0.4)
        file.writeText(rows.toString())
        disk("restoreFromDisk")
        tracker.onSellSettled(mint, "old", 0.4, 60.0)
        tracker.onSellSettled(mint, "new", 0.5, null)
        disk("saveToDisk")
        disk("restoreFromDisk")
        tracker.onSellSettled(mint, "old", 0.4, 60.0)
        tracker.onSellSettled(mint, "new", 0.5, 10.0)
        val r = requireNotNull(tracker.get(mint))
        assertEquals(0.9, r.solRecovered, 1e-12)
        assertEquals(10.0, r.currentWalletTokenQty, 0.0)
        assertEquals(setOf("old"), r.unresolvedSellHistory9645)
        assertEquals(setOf("new"), r.appliedSellCash9645)
    }

    @Test fun deferredBalanceCannotReopenAndPaperReasonsAreLotLocal() = held { mint, _, _ ->
        tracker.onSellSettled(mint, "slice", 0.2, null)
        tracker.onSellSettled(mint, "close", 1.0, 0.0)
        tracker.onSellSettled(mint, "slice", 0.2, 85.0)
        assertEquals(0.0, tracker.get(mint)!!.currentWalletTokenQty, 0.0)
        assertEquals(1.2, tracker.get(mint)!!.solRecovered, 1e-12)
        repeat(2) {
            tracker.onBuyPending(mint, "PAPER", "jupiter", 0.5)
            tracker.onBuyConfirmed(mint, "paper-buy", 25.0)
            tracker.onSellSettled(mint, "PAPER:stop", 0.4, 0.0)
            assertEquals(0.4, tracker.get(mint)!!.solRecovered, 0.0)
        }
    }

    @Test fun competingCallbacksCreditOnlyOnce() = held { mint, _, _ ->
        val pool = Executors.newFixedThreadPool(8)
        try {
            (1..32).map { pool.submit { tracker.onSellSettled(mint, "same", 0.4, 60.0) } }
                .forEach { it.get(3, TimeUnit.SECONDS) }
            val r = requireNotNull(tracker.get(mint))
            assertEquals(0.4, r.solRecovered, 0.0)
            assertEquals(40.0, r.soldTokenQty, 0.0)
        } finally { pool.shutdownNow() }
    }
}
