package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.sell.CloseLease
import com.lifecyclebot.engine.sell.SellExecutionLocks
import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SwapQuote
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SellRefusalOwnershipTest {
    @Test fun rejectedSliceDoesNotReleaseWaitingStop() {
        val mint = "GuardedRefusalMint"
        val ts = TokenState(mint, position = Position(isPaperPosition = false))
        val wrong = SwapQuote(JSONObject(), 99_000_000L, 0.0, inputMint = "other",
            outputMint = JupiterApi.SOL_MINT, inAmount = 1L)
        assertTrue(SellExecutionLocks.tryAcquire(mint))
        val owner = SellExecutionLocks.workerStamp(mint)!!
        try {
            assertNotNull(CloseLease.acquire(mint, "X", "RAPID_CATASTROPHE_STOP"))
            repeat(8) {
                assertFalse(ProfitExitTruth8163.acceptQuote(ts, "RUNNER_BANK", wrong, 500, releaseLocks = false))
                assertTrue(CloseLease.isLeased(mint))
                assertEquals(owner, SellExecutionLocks.acquiredAtMs(mint))
                assertFalse(SellExecutionLocks.tryAcquire(mint))
            }
        } finally {
            CloseLease.release(mint, "TEST")
            SellExecutionLocks.releaseOwned7835(mint, owner)
        }
    }

    @Test fun paperAndProofHandoffsCannotReleaseByMintAndSlicesDoNotOwnFullLeases() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertFalse(src.contains("SellExecutionLocks.forceRelease(ts.mint)"))
        assertFalse(src.contains("SellExecutionLocks.release(ts.mint)"))
        val checks = src.lineSequence().filter { "ProfitExitTruth8163.acceptQuote(" in it }.toList()
        for (part in listOf("activeQuote7228", "PARTIAL_TAKE_PROFIT", "reason, quote, dynSlipCap"))
            assertTrue(checks.single { part in it }.contains("releaseLocks = false"))
        val policy = File("src/main/kotlin/com/lifecyclebot/engine/ProfitExitTruth8163.kt").readText()
        assertTrue(policy.lineSequence().single { "fun preflight(" in it }.contains("releaseLocks: Boolean = false"))
        assertFalse(policy.contains("SellExecutionLocks.release("))
    }
}
