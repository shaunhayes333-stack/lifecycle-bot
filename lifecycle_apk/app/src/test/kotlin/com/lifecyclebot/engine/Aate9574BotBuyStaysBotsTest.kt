package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.WorkerBudget9574
import com.lifecyclebot.network.SignedTxLedger8085
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9574 R159 — a buy the bot sent stays the bot's.
 * 23:49 report (build 9514 live): BOWIE (2rfqNmyo9rugijDtFhKkgzPaGDGMEYux6HVKRU9Jpump) BUY confirmed on chain at 23:37:47
 * in 6.4 s; its worker was cut by the 15 s budget (SUPERVISOR_TIMEOUT_PER_MINT|2rfqNmyo9r count=1); the fill was never
 * booked (BUY ok=2 for three buys on chain) and the wallet scan filed BOWIE as OWNER_MANUAL_7976, outside the bot's exits.
 */
class Aate9574BotBuyStaysBotsTest {
    private val bowie = "2rfqNmyo9rugijDtFhKkgzPaGDGMEYux6HVKRU9Jpump"
    private val bowieSig = "bowieBuySig"
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun `BOWIE's own signed buy is the bot's, not the owner's`() {
        // 9514: fill lots only -> no lot for BOWIE -> ruled the owner's hand buy.
        val lotsOnly = OwnerManualHoldings7976.evidence9574(listOf("twoSig" to "TWOmint"), emptyList(), emptyList())
        assertTrue(OwnerManualHoldings7976.ownerManual7976(false, bowieSig, lotsOnly.signatures, bowie in lotsOnly.mints))
        // 9574: its signed-tx row and its confirmed leg are the bot's evidence.
        val ev = OwnerManualHoldings7976.evidence9574(listOf("twoSig" to "TWOmint"), listOf(bowieSig to bowie), listOf(bowieSig to bowie))
        assertFalse(OwnerManualHoldings7976.ownerManual7976(false, bowieSig, ev.signatures, bowie in ev.mints))
        // Only the confirmed leg survived a restart: still the bot's.
        val legOnly = OwnerManualHoldings7976.evidence9574(emptyList(), emptyList(), listOf(bowieSig to bowie))
        assertFalse(OwnerManualHoldings7976.ownerManual7976(false, bowieSig, legOnly.signatures, bowie in legOnly.mints))
        // A coin the owner bought by hand (TNSR) is still his.
        assertTrue(OwnerManualHoldings7976.ownerManual7976(false, "tnsrHandSig", ev.signatures, "TNSRmint" in ev.mints))
        assertEquals(setOf("twoSig"), ev.lotSignatures)
    }

    @Test fun `a refused or failed buy is no evidence, a sent one is`() {
        assertTrue(OwnerManualHoldings7976.signedBuyCounts9574("BUY", SignedTxLedger8085.State.CONFIRMED))
        assertTrue(OwnerManualHoldings7976.signedBuyCounts9574("BUY", SignedTxLedger8085.State.SUBMIT_ATTEMPTED))
        assertFalse(OwnerManualHoldings7976.signedBuyCounts9574("BUY", SignedTxLedger8085.State.SUBMIT_REJECTED))
        assertFalse(OwnerManualHoldings7976.signedBuyCounts9574("BUY", SignedTxLedger8085.State.FAILED_ON_CHAIN))
        assertFalse(OwnerManualHoldings7976.signedBuyCounts9574("BUY", SignedTxLedger8085.State.EXPIRED_PROVEN))
        assertFalse(OwnerManualHoldings7976.signedBuyCounts9574("SELL", SignedTxLedger8085.State.CONFIRMED))
    }

    @Test fun `the worker budget waits for a sent buy and cuts an unsent one`() = runBlocking {
        val now = { System.currentTimeMillis() }
        val cut = WorkerBudget9574.run9574(bowie, 100L, now, sent = { false }) { delay(400L); true }
        assertNull(cut)
        val kept = WorkerBudget9574.run9574(bowie, 100L, now, sent = { true }) { delay(400L); true }
        assertEquals(true, kept)
        assertTrue(WorkerBudget9574.keepWaiting9574(true, 15_000L, 15_000L))
        assertFalse(WorkerBudget9574.keepWaiting9574(true, 15_000L + WorkerBudget9574.MAX_HOLD_MS_9574, 15_000L))
        assertFalse(WorkerBudget9574.keepWaiting9574(false, 15_001L, 15_000L))
    }

    @Test fun `a buy marks itself sent only between its send and its return`() {
        val m = "SENTmint9574"
        assertFalse(WorkerBudget9574.sent9574(m))
        WorkerBudget9574.hold9574(m) {
            WorkerBudget9574.onTx9574(m, "BUY", "SIGNED")
            assertFalse(WorkerBudget9574.sent9574(m))
            WorkerBudget9574.onTx9574(m, "BUY", "SUBMIT_ATTEMPTED")
            assertTrue(WorkerBudget9574.sent9574(m))
        }
        assertFalse(WorkerBudget9574.sent9574(m))
    }

    @Test fun `wired where the buy, the worker, the watchdog and the wallet scan run`() {
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("com.lifecyclebot.engine.truth.WorkerBudget9574.run9574(mint, SUPERVISOR_WORKER_TIMEOUT_MS"))
        assertTrue(bot.contains("supervisorAwaitWorkerBudget8418(leaseId, released, mint)"))
        assertEquals(2, Regex("""!com\.lifecyclebot\.engine\.truth\.WorkerBudget9574\.sent9574\(lease\.mint\)""").findAll(bot).count())
        assertTrue(src("engine/Executor.kt").contains("WorkerBudget9574.hold9574(ts.mint)"))
        assertTrue(src("network/SignedTxLedger8085.kt").contains("WorkerBudget9574.onTx9574(e.mint, e.side, to.name, nowMs)"))
        val owner = src("engine/OwnerManualHoldings7976.kt")
        assertTrue(owner.contains("SignedTxLedger8085.allRows8144()"))
        assertTrue(owner.contains("ExecTrace9087.confirmedSends9574(\"BUY\")"))
        assertTrue(src("engine/truth/ReconcileLineageLedger8144.kt").contains("\"exec_trace_9087.jsonl\""))
    }
}
