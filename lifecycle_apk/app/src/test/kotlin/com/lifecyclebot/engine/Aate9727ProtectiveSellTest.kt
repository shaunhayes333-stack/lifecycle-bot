package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.ProtectiveExitClass7807
import com.lifecyclebot.engine.sell.SellProof9727
import com.lifecyclebot.engine.sell.SellRouteFinality8144
import com.lifecyclebot.network.UnlandedSend9727
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** V5.0.9727 (P0-04) — a decided stop or profit lock sells at once; how much slippage it accepts is a separate question. */
class Aate9727ProtectiveSellTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theStopsThatWereParkedNoLongerWaitForAProof() {
        // 3wKcXUXe 122.5 s, LDR 406 s, 7wqLRbHX 191.6 s
        for (r in listOf("RAPID_FLUID_STOP", "THESIS_TIME_STOP_7739", "UNDERWATER_TIME_STOP_7739",
            "COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363", "TRAIL_STOP", "HARD_STOP", "RAPID_CATASTROPHE_STOP", "RUG_DRAIN")) {
            assertTrue(r, SellProof9727.sellsWithoutProofWait9727(r))
            assertTrue("$r is read on the short proof clock", SellRouteFinality8144.bypassesQueue8144(r))
        }
    }

    @Test fun aSaleIntoStrengthOrAnIdleExitKeepsTheStrictBalance() {
        for (r in listOf("TAKE_PROFIT", "PROFIT_TAKE_25", "SPIKE_CAPTURE_TIER_2", "TIME_EXIT", "STALE_FLAT_CULL_7353", "", null))
            assertFalse("$r", SellProof9727.sellsWithoutProofWait9727(r))
    }

    @Test fun theFluidStopStillPaysNoEmergencySlippage() {
        assertFalse(ProtectiveExitClass7807.isEmergency("RAPID_FLUID_STOP"))
        assertFalse(ProtectiveExitClass7807.isEmergency("COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363"))
        assertFalse(ProtectiveExitClass7807.acceptsPoorImpact("RAPID_FLUID_STOP"))
    }

    @Test fun anUnlandedSellIsReSentUntilItLandsOrDies() {
        assertFalse(UnlandedSend9727.resend(1_000L, 5_000L))
        for (s in 2..45) assertTrue("still pushed at $s s", UnlandedSend9727.resend(s * 1_000L, 2_000L))
        assertFalse("not twice in one step", UnlandedSend9727.resend(30_000L, 1_999L))
        assertFalse(UnlandedSend9727.askExpiry(9_000L, 60_000L))
        assertTrue(UnlandedSend9727.askExpiry(10_001L, 60_000L))
        assertFalse(UnlandedSend9727.askExpiry(20_000L, 3_999L))
        val await = src("network/SolanaWallet.kt").substringAfter("fun awaitConfirmation(").substringBefore("fun signSendAndConfirm(")
        assertTrue(await.contains("UnlandedSend9727.resend(elapsed,"))
        assertTrue("only a proven expiry frees the sell to be signed again", await.contains("SignedTxLedger8085.expiredProven(false, validity9852(bh, row9852?.signedB64.orEmpty()))"))   // V5.0.9854 (R500): a nonce sell's expiry reads its nonce
    }

    @Test fun everyBalanceDoorOfASellAsksTheSameQuestion() {
        val x = src("engine/Executor.kt")
        assertTrue(x.contains("val protective8739 = try { com.lifecyclebot.engine.sell.SellProof9727.sellsWithoutProofWait9727(reason) }"))
        assertTrue(x.contains("val emergency8094 = com.lifecyclebot.engine.sell.SellProof9727.sellsWithoutProofWait9727(reason)"))
        val empty = x.substringAfter("// V5.9.751 — Base44 ticket item #5.").substringBefore("val stop8363 = StopBroadcast8363.rescue8363(")
        assertTrue(empty.contains("val retryBalances = if (com.lifecyclebot.engine.sell.SellProof9727.sellsWithoutProofWait9727(reason))"))
        assertTrue(empty.contains("SellAmountAuthority.resolveForExitNoRetry9676(ts.mint, wallet, reason)"))
        // The recorded amount is still clamped to the wallet's last read and refused for an absent or frozen account.
        val e = src("engine/Exits8363.kt").substringAfter("private fun eligible8363(").substringBefore("fun releaseWait8363(")
        assertTrue(e.contains("sellsWithoutProofWait9727(reason)"))
        assertTrue(e.contains("isFrozen(ts.mint)"))
        assertTrue(e.contains("absent.count >= 2"))
    }
}
