package com.lifecyclebot.engine

import com.lifecyclebot.engine.LeftoverHold9722.endpointCooldownMs9722
import com.lifecyclebot.engine.LeftoverHold9722.heliusRefusal9722
import com.lifecyclebot.engine.LeftoverHold9722.noteUnbackedSale9722
import com.lifecyclebot.engine.LeftoverHold9722.retirable9722
import com.lifecyclebot.engine.LeftoverHold9722.saleTooSoon9722
import com.lifecyclebot.engine.LeftoverHold9722.streams9722
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 24 Dec 16:33: 47 saved rows from November held every stream slot, and one asked for a sale every 2 s. */
class Aate9722LeftoverHoldTest {
    private val hour = 60L * 60_000L
    private val entry = 1_795_218_142_713L   // RoSeiV, 20 November
    private val wallet = 1_798_093_860_000L  // a complete wallet read on 24 December

    private fun retire(entryMs: Long = entry, pending: Boolean = false, ready: Boolean = true, row: Boolean = false,
                       tx: Boolean = false, frozen: Boolean = false, zeroAt: Long = wallet) =
        retirable9722(entryMs, pending, ready, row, tx, frozen, zeroAt)

    @Test fun theNovemberRowLeavesOnceTheWalletIsProvenWithoutIt() = assertTrue(retire())

    @Test fun anythingShortOfFullProofKeepsTheRow() {
        assertFalse("no complete wallet read, or the wallet holds it", retire(zeroAt = 0L))
        assertFalse("a canonical row still owns it", retire(row = true))
        assertFalse("a sent transaction is unresolved", retire(tx = true))
        assertFalse("an issuer-frozen coin is left out of the wallet read", retire(frozen = true))
        assertFalse("a buy still being verified", retire(pending = true))
        assertFalse("the position record is not loaded yet", retire(ready = false))
        assertFalse("no entry time", retire(entryMs = 0L))
        assertFalse("a fresh buy the wallet read may not show", retire(entryMs = wallet - hour + 1))
        assertTrue(retire(entryMs = wallet - hour))
    }

    @Test fun onlyAnOwnedOrFreshCoinHoldsAStream() {
        assertFalse(streams9722(entry, false, false, wallet))
        assertTrue("a real position", streams9722(entry, false, true, wallet))
        assertTrue("just bought", streams9722(wallet - 60_000L, false, false, wallet))
        assertTrue("being verified", streams9722(entry, true, false, wallet))
    }

    @Test fun onlyAnOldRowWithNoPositionBehindItIsAskedLessOften() {
        val now = 1_800_000_000_000L; val old = now - 30L * 86_400_000L
        assertFalse("nothing refused yet", saleTooSoon9722("A", old, now) { false })
        repeat(19) { noteUnbackedSale9722("A", now) }
        assertFalse("the row may still be landing", saleTooSoon9722("A", old, now) { false })
        noteUnbackedSale9722("A", now)
        assertTrue(saleTooSoon9722("A", old, now + 9_999L) { false })
        assertFalse(saleTooSoon9722("A", old, now + 10_000L) { false })
        assertFalse("a buy from the last hour", saleTooSoon9722("A", now - 60_000L, now) { false })
        assertFalse("a real position is never held back", saleTooSoon9722("A", old, now) { true })
        assertFalse("and its count is dropped", saleTooSoon9722("A", old, now) { false })
    }

    @Test fun onlyARefusalIsLeftOutLonger() {
        assertEquals(listOf(30L, 60L, 120L, 240L, 300L, 300L),
            (1..6).map { endpointCooldownMs9722("HTTP403", it, 30_000L) / 1_000L })
        for (c in listOf("HTTP429", "HTTP503", "TLS", "RPC:x")) assertEquals(30_000L, endpointCooldownMs9722(c, 0, 30_000L))
    }

    @Test fun aRefusedKeyIsAnOwnerAction() {
        assertTrue(heliusRefusal9722(false, 403)!!.contains("dashboard.helius.dev"))
        assertNull("a rate limit is not a refusal", heliusRefusal9722(false, 429))
        assertNull(heliusRefusal9722(true, 200))
    }

    @Test fun theBookTheStreamsAndTheSaleUseTheRule() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
        val exec = src("engine/Executor.kt")
        assertTrue(exec.contains("if (!closeProven9722 && !leftoverRetirable9722(mint, pos, zeroAt8094)) return false"))
        assertTrue(exec.contains("if (unbackedSaleTooSoon9722(ts, reason)) return SellResult.WAITING_POSITION_PROOF"))
        assertTrue("the saved row goes with the runtime row", exec.contains("PositionPersistence.removePosition(mint, pos.positionId, false)"))
        assertTrue("the exit sweep never reaches a row without a canonical row",
            src("engine/BotService.kt").substringAfter("WalletReconciler.reconcileWalletHoldings(status, w, isPaperMode = false)")
                .take(200).contains("executor.retireLeftovers9722("))
        assertTrue(src("engine/DataOrchestrator.kt").contains("LeftoverHold9722.streams9722("))
        assertTrue(src("network/SolanaWallet.kt").contains("LeftoverHold9722.endpointCooldownMs9722("))
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("LeftoverHold9722.heliusRefusal9722("))
    }
}
