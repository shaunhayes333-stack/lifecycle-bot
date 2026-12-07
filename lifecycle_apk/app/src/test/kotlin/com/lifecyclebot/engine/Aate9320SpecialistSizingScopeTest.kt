package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.SpecialistMiner7972
import com.lifecyclebot.engine.truth.TraderSizingBridge6444
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test

/** Controlled matches prove identity isolation, not that this captured mint incurred a realized sizing loss. */
class Aate9320SpecialistSizingScopeTest {
    private val mint = "FE3Ks2qEkpqELyJzGaGPKQePM1wwawTJR6csS1pApump"
    private val at = 1_796_581_725_599L
    private val version = 17L
    private val key = "MOONSHOT|mkt=PUMP_SOL|bp=GE70|mc=10_30K"

    @Suppress("UNCHECKED_CAST")
    private fun promoted(): MutableMap<String, SpecialistMiner7972.Spec> =
        SpecialistMiner7972::class.java.getDeclaredField("promoted").apply { isAccessible = true }
            .get(SpecialistMiner7972) as MutableMap<String, SpecialistMiner7972.Spec>

    @Before @After fun clear() {
        com.lifecyclebot.network.QuoteTruth8952.resetForTest8952()
        promoted().clear()
        (SpecialistMiner7972::class.java.getDeclaredField("matched").apply { isAccessible = true }
            .get(SpecialistMiner7972) as MutableMap<*, *>).clear()
    }

    private fun token() = TokenState(mint = mint, symbol = "FIXTURE").apply {
        lastMcap = 20_000.0; lastBuyPressurePct = 80.0
    }

    private fun seed(key: String = this.key, floor: Double = 50.0): SpecialistMiner7972.Spec =
        SpecialistMiner7972.Spec(key, at - 1_000L,
            SpecialistMiner7972.Stat(30, floor * 30, floor * floor * 30, 30, 30))
            .also { promoted()[key] = it }

    private fun intent(lane: String = "MOONSHOT", mode: String = "LIVE", generation: Long = version,
                       mint: String = this.mint) = ExecutableOpenGate.ExecutionIntent(
        attemptId = "fixture-attempt", candidateId = "fixture-candidate-$generation", candidateVersion = generation,
        mint = mint, mode = mode, canonicalLane = lane, fdgVerdict = "BUY", fdgAllowed = true,
        authorityVersion = generation, resolvedSize = 0.1, createdAt = at + 1L, symbol = "FIXTURE",
        finalDecision6613 = ExecutableOpenGate.CanonicalFinalDecision6613.BUY,
    )

    private fun match(ts: TokenState = token(), lane: String = "MOONSHOT", paper: Boolean = false,
                      generation: Long = version, now: Long = at) =
        SpecialistMiner7972.match7972(ts, lane, now, generation, paper)

    private fun size(i: ExecutableOpenGate.ExecutionIntent? = intent(), now: Long = at + 2L, existing: Double = 1.0) =
        SpecialistMiner7972.sizeMult7974(mint, existing, now, i)

    private fun proposalIntent(
        proposalVersion: Long? = version,
        supplied: ExecutableOpenGate.ExecutionIntent? = intent(),
        lane: String = "MOONSHOT", paper: Boolean = false, proposalMint: String = mint,
    ) = TraderSizingBridge6444.specialistIntentForProposal9320(proposalMint, lane, paper, proposalVersion, supplied)

    @Test fun explicitlyBoundProposalKeepsTheExistingSpecialistUplift() {
        seed(); match()
        val bound = intent()
        assertSame(bound, proposalIntent(supplied = bound))
        assertEquals(1.5, size(proposalIntent(supplied = bound)), 1e-12)
    }

    @Test fun anActiveSameMintAndLaneIntentDoesNotAuthorizeAnUnrelatedProposal() {
        seed(); match()
        @Suppress("UNCHECKED_CAST")
        val active = ExecutableOpenGate::class.java.getDeclaredField("activeExecutionIntents6519")
            .apply { isAccessible = true }.get(ExecutableOpenGate) as MutableMap<String, ExecutableOpenGate.ExecutionIntent>
        val fixtureKey = "LIVE:$mint:$version"
        val previous = active.put(fixtureKey, intent().copy(createdAt = System.currentTimeMillis()))
        try {
            assertNull(proposalIntent(proposalVersion = null, supplied = null))
            assertEquals(1.0, size(proposalIntent(proposalVersion = null, supplied = null)), 1e-12)
            assertNull(proposalIntent(proposalVersion = version + 1L, supplied = null))
        } finally {
            if (previous == null) active.remove(fixtureKey) else active[fixtureKey] = previous
        }
    }

    @Test fun anIntentWithoutAnExplicitProposalVersionCannotIncreaseTheRequest() {
        seed(); match()
        assertNull(proposalIntent(proposalVersion = null))
        assertNull(proposalIntent(proposalVersion = 0L))
        assertEquals(1.0, size(proposalIntent(proposalVersion = null)), 1e-12)
    }

    @Test fun suppliedIntentMustMatchTheProposalVersionAndAllCallSiteIdentity() {
        seed(); match()
        assertNull(proposalIntent(proposalVersion = version + 1L))
        assertNull(proposalIntent(lane = "CORE"))
        assertNull(proposalIntent(paper = true))
        assertNull(proposalIntent(proposalMint = "HMJBpHAaDYYm3D9mWYQ31wu4oEm7k3xThd3SfBFzpump"))
        assertNull(proposalIntent(proposalMint = ""))
    }

    @Test fun boundProposalLaneAliasStillUsesTheSameCanonicalScope() {
        val bound = intent(lane = "BLUE_CHIP")
        assertSame(bound, proposalIntent(supplied = bound, lane = "BLUECHIP"))
    }

    @Test fun identicalFinalIntentKeepsTheProvenFloor() {
        val sp = seed()
        assertSame(sp, match())
        assertEquals(1.5, size(), 1e-12)
        assertEquals(1.8, size(existing = 1.8), 1e-12)
    }

    @Test fun anotherLaneCannotBorrowTheMintsMatch() {
        seed(); match()
        assertEquals(1.2, size(intent(lane = "SHITCOIN"), existing = 1.2), 1e-12)
    }

    @Test fun paperAndLiveNeverShareSizingAuthority() {
        seed(); match(paper = true)
        assertEquals(1.0, size(intent(mode = "LIVE")), 1e-12)
        assertEquals(1.5, size(intent(mode = "PAPER")), 1e-12)
    }

    @Test fun anotherCandidateGenerationCannotReuseTheReceipt() {
        seed(); match()
        assertEquals(1.0, size(intent(generation = version + 1L)), 1e-12)
    }

    @Test fun currentNoMatchInvalidatesOnlyItsExactScope() {
        seed(); val ts = token(); match(ts)
        ts.lastMcap = 2_000_000.0
        assertNull(match(ts, now = at + 1L))
        assertEquals(1.0, size(), 1e-12)
    }

    @Test fun anotherScopeNoMatchCannotEraseAValidReceipt() {
        seed(); match()
        assertNull(match(lane = "CASHGEN", now = at + 1L))
        assertEquals(1.5, size(), 1e-12)
    }

    @Test fun futureMatchClockCannotIncreaseTheRequest() {
        seed(); match(now = at + 10L)
        assertEquals(1.0, size(now = at + 2L), 1e-12)
    }

    @Test fun expiredMatchCannotIncreaseTheRequest() {
        seed(); match()
        assertEquals(1.0, size(now = at + 600_001L), 1e-12)
    }

    @Test fun unversionedAdvisoryMatchStillAdmitsButCannotStampSizing() {
        val sp = seed()
        assertSame(sp, match(generation = 0L))
        assertEquals(1.0, size(), 1e-12)
    }

    @Test fun unknownOrShadowModeStillMatchesWithoutSizingAuthority() {
        val sp = seed()
        assertSame(sp, SpecialistMiner7972.match7972(token(), "MOONSHOT", at, version, null))
        assertEquals(1.0, size(), 1e-12)
    }

    @Test fun provisionalSignalWithoutFinalIntentKeepsItsRequest() {
        seed(); match()
        assertEquals(1.3, size(null, existing = 1.3), 1e-12)
        assertEquals(1.3, SpecialistMiner7972.sizeMult7974(mint, 1.3, at + 2L), 1e-12)
    }

    @Test fun anotherMintCannotUseTheReceipt() {
        seed(); match()
        assertEquals(1.0, size(intent(mint = "HMJBpHAaDYYm3D9mWYQ31wu4oEm7k3xThd3SfBFzpump")), 1e-12)
    }

    @Test fun aNonExecutableOrFutureIntentIsNotSizingAuthority() {
        seed(); match()
        for (bad in listOf(intent().copy(fdgAllowed = false), intent().copy(fdgVerdict = "WAIT"),
            intent().copy(hardNoReasons = listOf("HARD_SAFETY")), intent(mode = "UNKNOWN"),
            intent().copy(createdAt = at + 100L), intent(generation = 0L),
            intent().copy(finalDecision6613 = ExecutableOpenGate.CanonicalFinalDecision6613.UNKNOWN))) {
            assertEquals(1.0, size(bad), 1e-12)
        }
    }

    @Test fun demotedSpecialistCannotKeepAmplifyingThroughItsOldReference() {
        seed(); match(); promoted().clear()
        assertEquals(1.0, size(), 1e-12)
    }

    @Test fun rePromotedSameKeyRequiresANewCandidateMatch() {
        seed(); match(); seed(floor = 80.0)
        assertEquals(1.0, size(), 1e-12)
        match(now = at + 1L)
        assertEquals(1.8, size(), 1e-12)
    }

    @Test fun laterAggregateRevisionCannotRewriteTheCapturedFloor() {
        val sp = seed(); match()
        sp.disc.sum = 3_000.0; sp.disc.sumSq = 300_000.0
        assertEquals(1.5, size(), 1e-12)
    }

    @Test fun canonicalLaneAliasBindsTheSameExistingGeneration() {
        seed("BLUECHIP|mkt=PUMP_SOL|bp=GE70|mc=10_30K")
        assertNotNull(match(lane = "BLUECHIP"))
        assertEquals(1.5, size(intent(lane = "BLUE_CHIP")), 1e-12)
    }

    @Test fun originalMultiplierSanitizationAndCeilingRemain() {
        seed(floor = 500.0); match()
        assertEquals(2.0, size(existing = Double.NaN), 1e-12)
        assertEquals(2.5, size(existing = 2.5), 1e-12)
        assertEquals(1.0, size(null, existing = Double.NaN), 1e-12)
    }

    @Test fun everySpecialistCombinationKeepsItsMarketScope() {
        val facts = listOf("mc=10_30K", "bp=GE70", "dev=WIN", "rg=BULL")
        val sol = SpecialistMiner7972.combos7972("MOONSHOT", facts + "mkt=PUMP_SOL")
        val paired = SpecialistMiner7972.combos7972("MOONSHOT", facts + "mkt=PUMP_PAIRED_ASSET")
        assertTrue(sol.isNotEmpty() && paired.isNotEmpty())
        assertTrue(sol.all { it.startsWith("MOONSHOT|mkt=PUMP_SOL|") })
        assertTrue(paired.all { it.startsWith("MOONSHOT|mkt=PUMP_PAIRED_ASSET|") })
        assertTrue(sol.intersect(paired.toSet()).isEmpty())
        assertEquals(sol, SpecialistMiner7972.combos7972("MOONSHOT", (facts + "mkt=PUMP_SOL").reversed()))
    }

    @Test fun unknownOrConflictingMarketDoesNotAcquireStatisticalAuthority() {
        val facts = listOf("mc=10_30K", "bp=GE70")
        for (market in listOf("mkt=NA", "mkt=", "mkt=PUMP_PAIRED_UNKNOWN")) {
            assertTrue(SpecialistMiner7972.combos7972("MOONSHOT", facts + market).isEmpty())
        }
        assertTrue(SpecialistMiner7972.combos7972("MOONSHOT", facts + listOf("mkt=PUMP_SOL", "mkt=PUMP_PAIRED_ASSET")).isEmpty())
    }

    @Test fun legacyUnscopedSpecialistIsRetainedButCannotMatchCurrentMarketFacts() {
        seed("MOONSHOT|bp=GE70|mc=10_30K")
        assertNull(match())
        assertEquals(1, promoted().size)
        assertEquals(listOf("MOONSHOT|bp=GE70|mc=10_30K"),
            SpecialistMiner7972.combos7972("MOONSHOT", listOf("mc=10_30K", "bp=GE70")))
    }
}
