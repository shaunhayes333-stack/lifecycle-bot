package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9796 (R258) — the safety check never reads the holder list on the decision thread; the live door still needs it. */
class Aate9796SafetyHolderAsyncTest {
    private val src = File("src/main/kotlin/com/lifecyclebot/engine/TokenSafetyChecker.kt").readText()

    @Test fun theCheckNeverWaitsOnTheHolderRead() {
        assertFalse("no blocking holder read is left in the safety check", src.contains("OnChainHolderConcentration7379.observation8522("))
        assertTrue(src.contains("OnChainHolderConcentration7379.peek8522(mint, if (paper) Long.MAX_VALUE else HOLDER_FRESH_MS_9796, nowMs)"))
        assertTrue(src.contains("OnChainHolderConcentration7379.requestFresh(mint, HOLDER_FRESH_MS_9796)"))
        assertTrue(src.contains("private fun chainHoldersRead9358(mint: String, paper: Boolean): Boolean = holderNow9796(mint, paper) != null"))
    }

    @Test fun aReportMadeBeforeTheReadLandedIsRedone() {
        assertTrue(TokenSafetyChecker.holderLanded9796(-1.0, landed = true))
        assertFalse("holders already known", TokenSafetyChecker.holderLanded9796(42.0, landed = true))
        assertFalse("nothing landed yet", TokenSafetyChecker.holderLanded9796(-1.0, landed = false))
        assertTrue(src.contains("?.takeUnless { c ->   // V5.0.9796 (R258)"))
    }

    @Test fun aLiveBuyStillWaitsForTheChainRead() {
        val gate = File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        assertTrue(gate.contains("OnChainHolderConcentration7379.peek8522(ts.mint, SAFETY_FRESH_MS, nowMs)"))
        assertTrue(gate.contains("if (holder8522.freshPct == null) pendingProofs.add(\"HOLDER_DATA_UNKNOWN\")"))
        val read = File("src/main/kotlin/com/lifecyclebot/engine/truth/OnChainHolderConcentration7379.kt").readText()
        assertTrue("the landed read re-runs the deferred coin", read.contains("ProofLanded9409.landed9409(mint)"))
    }
}
