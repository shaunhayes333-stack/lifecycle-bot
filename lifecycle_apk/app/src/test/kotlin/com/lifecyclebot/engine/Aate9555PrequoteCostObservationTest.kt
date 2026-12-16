package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9555PrequoteCostObservationTest {
    private val liveAdvisory = PrequoteCostObservation9555.Action.LIVE_ADVISORY
    private val noHighEstimate = PrequoteCostObservation9555.Action.NO_HIGH_ESTIMATE

    @Test fun sameQualifiedMintAndSizeKeepLookingAtHighModeledCostButRejectAnInvalidRoute() {
        val sealedSize = 0.05
        val estimatedSlippage = 22.0
        val expectedGrossPct = 32.0
        assertTrue(estimatedSlippage >= 18.0) // the frozen parent's prequote veto
        assertEquals(liveAdvisory, PrequoteCostObservation9555.classify("LIVE", estimatedSlippage))
        assertEquals(98_000L, ExecutableEntryFloor8521.minimumOut8521(100_000, null, 200, null))
        assertNull(ExecutableEntryFloor8521.minimumOut8521(0L, null, 200, null))
        assertNull(ExecutableEntryFloor8521.minimumOut8521(100_000, 110_000L, 200, null))
        assertFalse(ExecutableEntryFloor8521.fresh8521(1_000L, 22_000L))
        val gross = ExecutableEntryFloor8521.netPct8521(1.0, 1.0, expectedGrossPct, sealedSize, 0.0, 0.0, 0.0, 0.0)!!
        val modeledNet = ExecutableEntryFloor8521.netPct8521(1.0, 1.01, expectedGrossPct, sealedSize, 2.0, 0.0003, 1.0, 0.0003)!!
        assertEquals(expectedGrossPct, gross, 1e-8)
        assertTrue(modeledNet in 0.0..<gross)
    }

    @Test fun oldPaperAndUnknownCostBehaviorIsUnchanged() {
        assertEquals(PrequoteCostObservation9555.Action.KEEP_PAPER_REFUSAL, PrequoteCostObservation9555.classify("PAPER", 18.0))
        assertEquals(noHighEstimate, PrequoteCostObservation9555.classify("LIVE", 17.999))
        assertEquals(noHighEstimate, PrequoteCostObservation9555.classify("LIVE", Double.NaN))
    }

    @Test fun exactSealedModeAndIndependentExecutorRefusalsRemainWired() {
        val repoSource = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val dispatch = repoSource.substringAfter("val dispatchIntent7835 = ExecutableOpenGate.ticketForAttempt(attemptId)")
            .substringBefore("val gooseVerdict4129")
        val advisory = dispatch.substringAfter("Action.LIVE_ADVISORY -> {").substringBefore("Action.KEEP_PAPER_REFUSAL")
        assertTrue(dispatch.contains("classify(sealedDispatch9555.mode, expectedSlipPct)"))
        assertTrue(advisory.contains("F1_PREDICTED_SLIP_LIVE_ADVISORY_9555"))
        assertFalse(advisory.contains("return"))
        assertTrue(repoSource.contains("val dispatchRefusal7835 = SealedExecutionSize7835.refusal("))
        assertTrue(repoSource.contains("LIVE_BUY_REJECTED_HARD_BLOCK_WALLET_NULL"))
        assertTrue(repoSource.contains("security.validateQuote(BuyImpact9228.forGuard9228("))
        assertTrue(repoSource.contains("slippageGuard.validateQuote(inMint, outMint, amount, slippageBps, inputSol, buyTaker)"))
        assertTrue(repoSource.contains("if (impactPct > liveCfg.maxPoolImpactPct)"))
        assertTrue(repoSource.contains("ExecutableEntryFloor8521.minimumOut8521(out, null, slipBps, null)"))
    }
}
