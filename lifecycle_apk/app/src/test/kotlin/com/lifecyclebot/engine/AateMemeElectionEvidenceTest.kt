package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.market.SpecialistCandidateBooks7803
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136
import com.lifecyclebot.engine.truth.StrategyElection8243
import com.lifecyclebot.engine.truth.ExecutionDecisionSnapshot
import com.lifecyclebot.engine.truth.ExecutionDecisionSnapshot6510
import com.lifecyclebot.engine.truth.StrategyElection8243.Memo8243
import com.lifecyclebot.engine.truth.StrategyElection8243.Verdict8243
import org.junit.Assert.*
import org.junit.Test

class AateMemeElectionEvidenceTest {
    private val mint = "4".repeat(43)

    @Test fun onlyBareMintSpecialistsUseCoinLocalScores() {
        for (lane in SpecialistCandidateBooks7803.LANES + listOf("BLUE_CHIP", "cash_generation", "SHITCOIN_EXPRESS")) {
            assertTrue(lane, StrategyElection8243.ownMintElection(mint, lane))
            assertFalse(lane, StrategyElection8243.ownMintElection("solana|$mint", lane))
            assertFalse(lane, StrategyElection8243.ownMintElection("cg:magma", lane))
        }
        assertFalse(StrategyElection8243.ownMintElection(mint, "CRYPTO_ALT"))
        assertFalse(StrategyElection8243.ownMintElection(mint, "SHADOW"))
        assertFalse(StrategyElection8243.ownMintElection("", "MOONSHOT"))
    }

    @Test fun bothAnAdmitAndARefusalExpireWhenAnyCoinEvidenceChanges() {
        for (terminal in listOf(Terminal8136.ADMIT, Terminal8136.REFUSE)) {
            val verdict = Verdict8243("EXPRESS", terminal, true, 1.0, "FIRST_PULLBACK_AFTER_RUN", "test")
            val memo = Memo8243(100L, 7L, verdict, 48.0, null, 5L, 6L, 9)
            fun accepts(at: Long = 101, revision: Long = 7, own: Boolean = true, score: Double = 48.0,
                        v3: Int? = null, buyers: Long = 5, tape: Long = 6, risk: Int = 9) =
                memo.matches(at, revision, own, score, v3, buyers, tape, risk)
            assertTrue(accepts())
            assertFalse(accepts(at = 99))
            assertFalse(accepts(at = 101 + StrategyElection8243.MEMO_MS_8243))
            assertFalse(accepts(revision = 8))
            assertFalse(accepts(score = 48.01))
            assertFalse(accepts(score = Double.NaN))
            assertFalse(accepts(v3 = 0))
            assertFalse(accepts(buyers = 6))
            assertFalse(accepts(tape = 7))
            assertFalse(accepts(risk = 10))
            assertTrue(accepts(own = false, score = 1.0, buyers = 6))
            assertFalse(accepts(own = false, revision = 8))
        }
    }

    @Test fun signedFlowOnAnotherMintCannotInvalidateThisMint() {
        BuyerFlow8666.clearForTest()
        try {
            BuyerFlow8666.note(mint, "A".repeat(43), 0.8, true, 100000L, "buy")
            val memo = Memo8243(100000L, 7L, null, 18.0, null, BuyerFlow8666.revision9302(mint), 9L, 1)
            fun accepts() = memo.matches(100003L, 7L, true, 18.0, null, BuyerFlow8666.revision9302(mint), 9L, 1)
            BuyerFlow8666.note("other", "B".repeat(43), 0.6, false, 100001L, "other-sell")
            assertTrue(accepts())
            BuyerFlow8666.note(mint, "B".repeat(43), 0.6, false, 100002L, "sell")
            assertFalse(accepts())
        } finally { BuyerFlow8666.clearForTest() }
    }

    @Test fun qualifiedOwnerAndBackupUseOnlyTheirOwnFiniteConvictions() = withMemeCoordinator {
        val version = 88L
        registerAffinity(mint, setOf("MOONSHOT"))
        registerQualifiedContest7803(mint, version, mapOf(
            "MOONSHOT" to 30.0, "TREASURY" to 30.2, "CASHGEN" to 30.5, "CORE" to Double.NaN))
        val election = elect(mint, listOf("MOONSHOT", "CORE", "TREASURY", "CASHGEN"), candidateVersion = version)
        assertEquals("CASHGEN", election.primaryLane)
        assertEquals("TREASURY", election.secondaryTelemetryLane)
    }

    @Test fun updatedReadyConvictionWinsBeforeSealingAndCannotRewriteASealedOwner() = withMemeCoordinator {
        val version = 177L
        registerAffinity(mint, setOf("MOONSHOT"))
        fun propose(lane: String, conviction: Double) =
            SpecialistCandidateBooks7803.markReady(lane, mint, "T", version, 50, 50.0, "test", conviction)
        propose("MOONSHOT", 66.0)
        propose("CYCLIC", 66.5)
        assertEquals("CYCLIC", preferredReadyOwner7820(mint, version))
        val owner = canRequestExecution(mint, "CYCLIC", version)
        assertTrue(owner.allowed)
        propose("MOONSHOT", 99.0)
        invalidateUnsealedEvidence8253(mint)
        assertEquals("CYCLIC", preferredReadyOwner7820(mint, version))
        assertNull(preferredReadyOwner7820(mint, version) { it != "CYCLIC" })
        val other = canRequestExecution(mint, "MOONSHOT", version)
        assertFalse(other.allowed)
        assertEquals("CYCLIC", other.primaryLane)
        assertEquals(owner.electionId, other.electionId)
    }

    @Test fun aSealedFdgOwnerBeatsNewReadyHintsOnlyOnItsVersion() = withMemeCoordinator {
        val version = 273L
        try {
            SpecialistCandidateBooks7803.markReady("MOONSHOT", mint, "T", version, 90, 90.0, "test")
            ExecutionDecisionSnapshot6510.record(ExecutionDecisionSnapshot(
                mint, version, "BUY", "CASHGEN", 60.0, System.currentTimeMillis(), resolvedSizeSol = 0.05))
            assertEquals("CASHGEN", preferredReadyOwner7820(mint, version))
            assertNull(preferredReadyOwner7820(mint, version) { it != "CASHGEN" })
            SpecialistCandidateBooks7803.markReady("MOONSHOT", mint, "T", version + 1, 90, 90.0, "test")
            assertEquals("MOONSHOT", preferredReadyOwner7820(mint, version + 1))
        } finally { ExecutionDecisionSnapshot6510.resetForTest() }
    }

    private fun withMemeCoordinator(check: LaneExecutionCoordinator.() -> Unit) {
        val before = EnabledTraderAuthority.snapshot()
        LaneExecutionCoordinator.resetForTests()
        try {
            EnabledTraderAuthority.publish(setOf(EnabledTraderAuthority.Trader.MEME))
            LaneExecutionCoordinator.check()
        } finally {
            LaneExecutionCoordinator.resetForTests()
            EnabledTraderAuthority.publish(before)
        }
    }
}
