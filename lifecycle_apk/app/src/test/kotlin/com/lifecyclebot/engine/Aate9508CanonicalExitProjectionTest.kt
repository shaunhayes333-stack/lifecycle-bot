package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.CanonicalProtectiveLot9508
import com.lifecyclebot.data.PositionProfitWitness9465
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Canonical
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450
import com.lifecyclebot.engine.truth.ExitReturnBasis9465
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078
import java.lang.reflect.Modifier
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

/** Exact-lot recovery is exercised with the real Position, not a smaller lookalike data class. */
class Aate9508CanonicalExitProjectionTest {
    internal fun row(
        id: String = "LIVE:fixture-mint:second-entry", mode: String = "live", price: Double = .002,
        original: Long = 1_000_000_000L, remaining: Long = original,
        lifecycle: Canonical.Lifecycle = Canonical.Lifecycle.OPEN,
    ) = Canonical.Position(
        positionId = id, mode = mode, mint = "fixture-mint", symbol = "FIXTURE", lane = "EXPRESS",
        runId = "fixture-run", openedAtMs = 2_000L, entryCostSol = .05,
        remainingQtyRaw = BigInteger.valueOf(remaining), originalQtyRaw = BigInteger.valueOf(original),
        soldCostBasisSol = .0, realizedPnlSol = .0, realizedProceedsSol = .0, feesSol = .0,
        tokenDecimals = 6, quantityScale = 6, lifecycle = lifecycle, lastMutationMs = 3_000L,
        quarantineReason = "", entryPriceUsd = price, entryPriceSource = "VERIFIED_FILL",
        entryPoolAddress = "canonical-pool", entryDex = "PUMPSWAP",
    )

    private fun seal(c: Canonical.Position = row()) = EntryStrategySnapshot6450.Snapshot(
        positionId = c.positionId, mint = c.mint, entryLane = c.lane, entryStrategyPid = "fixture-strategy",
        entryTactic = "fixture-tactic", entryRiskProfile = "fixture-risk", entryExitProfile = "fixture-exit",
        entrySource = "fixture-source", entryScore = 87, entryLiquiditySol = 10.0,
        entryMarketCapUsd = 90_000.0, entryTimestampMs = c.openedAtMs,
        entryThresholdSnapshot = "exact-lot-policy;style=fixture-runner", mode8090 = c.mode,
        entryLiquidityUsd = 6_000.0, entryStyle = "FIXTURE_RUNNER",
    )

    internal fun dirty(id: String = "LIVE:fixture-mint:first-entry", paper: Boolean = false) = Position(
        qtyToken = 0.0, entryPrice = .001, entryTime = 1_000L, costSol = .06,
        highestPrice = .010, lowestPrice = .0005, peakGainPct = 900.0,
        entryPhase = "old-phase", entryScore = 99.0, entryLiquidityUsd = 40_000.0, entryMcap = 500_000.0,
        entryPriceSource = "OLD_FILL", entryPoolAddress = "old-pool", entryDex = "old-dex",
        entrySupplyAssumed = 1e9, priceBasisRescaled = true, priceBasisRescaleFactor = 2.0,
        lastRoutePrice = .010, lastRoutePriceTs = 1_900L, routeLockRejects = 17L,
        crossBasisRefusals6895 = 3L, markRefusedAtMs6907 = 1_900L, markRefusedSinceMs7017 = 1_800L,
        entryMcapBackfilled7017 = 500_000.0, catastropheStrike6904 = true, lastTickFloorBreach = true,
        isPaperPosition = paper, tradingMode = "MOONSHOT", tradingModeEmoji = "old-style",
        entryPolicySnapshot = "old-entry-policy", positionId = id,
        lastManagementSwitchAtMs8384 = 1_900L, modeHistory = "STANDARD>MOONSHOT",
        treasuryTakeProfit = 40.0, treasuryStopLoss = 7.0, treasuryEntryPrice = .001, isTreasuryPosition = true,
        blueChipTakeProfit = 30.0, blueChipStopLoss = 6.0, isBlueChipPosition = true,
        shitCoinTakeProfit = 90.0, shitCoinStopLoss = 9.0, isShitCoinPosition = true,
        entryTakeProfitPct = 80.0, entryRequiredEdgePct = 20.0, entryExpectedEdgePct = 90.0,
        topUpCount = 2, topUpCostSol = .02, lastTopUpTime = 1_500L, lastTopUpPrice = .0015,
        partialSoldPct = 75.0, isLongHold = true, buildPhase = 3, targetBuildSol = .1,
        capitalRecovered = true, capitalRecoveredSol = .06, profitLocked = true, profitLockedSol = .1,
        isHouseMoney = true, lockedProfitFloor = .03, pendingVerify = true,
        profitFloorRegressionLogged = true, canonicalAssetClassTag = "OLD_CLASS",
        profitWitness9465 = PositionProfitWitness9465("fixture-mint", id, 1_000L,
            ExitReturnBasis9465.NET_SOL_ON_COST, .00005, 900.0, 1_900L, .001, .010),
    )

    private fun project(p: Position, c: Canonical.Position = row(),
                        profile: EntryStrategySnapshot6450.Snapshot? = null): Position =
        requireNotNull(CanonicalExitProjection9508.project(c.mint, p, c, profile))

    @Test fun differentLotUsesCanonicalBasisAndFreshManagementState() {
        val c = row()
        val old = dirty()
        val out = project(old, c)
        assertEquals(c.positionId, out.positionId)
        assertEquals(c.openedAtMs, out.entryTime)
        assertEquals(c.entryPriceUsd, out.entryPrice, 0.0)
        assertEquals(c.entryPriceSource, out.entryPriceSource)
        assertEquals(c.entryPoolAddress, out.entryPoolAddress)
        assertEquals(c.entryDex, out.entryDex)
        assertEquals(0.0, (c.entryPriceUsd / out.entryPrice - 1.0) * 100.0, 0.0)
        assertEquals(project(Position(), c), out)
        assertEquals(900.0, old.peakGainPct, 0.0)
        assertEquals("old-entry-policy", old.entryPolicySnapshot)
    }

    @Test fun everyCurrentPositionFieldStartsFreshForAnotherLot() {
        val old = dirty()
        // Make newly added fields participate too: a future Position.copy field must not silently inherit.
        for (field in Position::class.java.declaredFields.filterNot { Modifier.isStatic(it.modifiers) || it.isSynthetic }) {
            field.isAccessible = true
            when (field.type) {
                java.lang.Double.TYPE -> field.setDouble(old, 17.0)
                java.lang.Long.TYPE -> field.setLong(old, 17L)
                java.lang.Integer.TYPE -> field.setInt(old, 17)
                java.lang.Boolean.TYPE -> field.setBoolean(old, true)
                String::class.java -> field.set(old, "old-${field.name}")
                PositionProfitWitness9465::class.java -> Unit // already non-null, scoped to the old lot
                CanonicalProtectiveLot9508::class.java -> field.set(old, CanonicalProtectiveLot9508("foreign", true))
                com.lifecyclebot.data.PositionSlidingLock9565::class.java -> field.set(old,
                    com.lifecyclebot.data.PositionSlidingLock9565("foreign-mint", "foreign-lot", 17L, "MOONSHOT", true, 12.0, 18L, 0.0001))
                else -> fail("Add a non-default prior-lot fixture for Position.${field.name}")
            }
        }
        assertEquals(project(Position()), project(old))
    }

    @Test fun aModeChangeCannotReuseTheSameTextualPositionId() {
        for (mode in listOf("live", "paper")) {
            val c = row(mode = mode)
            val old = dirty(id = c.positionId, paper = mode == "live")
            assertFalse(CanonicalExitProjection9508.sameLot(c.mint, old, c))
            assertEquals(project(Position(), c), project(old, c))
            assertEquals(mode == "paper", project(old, c).isPaperPosition)
        }
    }

    @Test fun sameLotPartialFillUpdatesCanonicalNumbersAndPreservesManagementState() {
        val c = row(remaining = 250_000_000L, lifecycle = Canonical.Lifecycle.PARTIALLY_CLOSED)
            .copy(soldCostBasisSol = .0375)
        val old = dirty(c.positionId).copy(entryTime = c.openedAtMs, pendingVerify = false)
        val out = project(old, c)
        val expected = old.copy(qtyToken = 250.0, entryPrice = c.entryPriceUsd,
            entryTime = c.openedAtMs, costSol = c.entryCostSol - c.soldCostBasisSol,
            entryPriceSource = c.entryPriceSource, entryPoolAddress = c.entryPoolAddress, entryDex = c.entryDex,
            tradingMode = c.lane, partialSoldPct = 75.0, pendingVerify = false,
            canonicalAssetClassTag = c.assetClass.tag, canonicalProtectiveLot9508 = CanonicalProtectiveLot9508(c.positionId, false))
        assertEquals(expected, out)
        assertSame(old.profitWitness9465, out.profitWitness9465)
        assertTrue(out.capitalRecovered && out.profitLocked && out.catastropheStrike6904 && out.lastTickFloorBreach)
        assertSame(out, project(out, c))
    }

    @Test fun entryClockNormalizationDoesNotMakeTheSameLotLoseItsLocks() {
        val c = row()
        val old = dirty(c.positionId).copy(entryTime = c.openedAtMs + 79L, pendingVerify = false)
        val out = project(old, c)
        assertEquals(c.openedAtMs, out.entryTime)
        assertTrue(out.profitLocked)
        assertEquals(old.entryPolicySnapshot, out.entryPolicySnapshot)
        assertSame(old.profitWitness9465, out.profitWitness9465)
    }

    @Test fun canonicalPartialHistoryIsRecoveredForANewRuntimeRow() {
        val c = row(remaining = 250_000_000L, lifecycle = Canonical.Lifecycle.PARTIALLY_CLOSED)
            .copy(soldCostBasisSol = .0375)
        val out = project(dirty(), c)
        assertEquals(75.0, out.partialSoldPct, 0.0)
        assertEquals(250.0, out.qtyToken, 0.0)
        assertEquals(.0125, out.costSol, 1e-12)
        assertFalse(out.capitalRecovered || out.profitLocked || out.isHouseMoney)
    }

    @Test fun unknownOriginalQuantityCannotInventAPartialHistory() {
        val c = row().copy(originalQtyRaw = BigInteger.ZERO)
        assertEquals(0.0, project(dirty(), c).partialSoldPct, 0.0)
        assertEquals(75.0, project(dirty(c.positionId), c).partialSoldPct, 0.0)
    }

    @Test fun missingCanonicalBasisStaysUnknownAndStillProjectsFundedInventory() {
        for (price in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val c = row(price = price)
            val out = project(dirty(), c)
            assertEquals(0.0, out.entryPrice, 0.0)
            assertEquals(0.0, out.highestPrice, 0.0)
            assertTrue(out.isOpen)
            assertEquals(c.positionId, out.positionId)
            assertEquals(1_000.0, out.qtyToken, 0.0)
        }
    }

    @Test fun fundedQuarantineAndSmallUnsoldPositionsKeepProtectiveProjection() {
        val q = row(price = 0.0, lifecycle = Canonical.Lifecycle.QUARANTINED)
            .copy(quarantineReason = "ONCHAIN_COST_PENDING", entryCostSol = 0.0)
        assertTrue(project(dirty(), q).isOpen)
        assertEquals(0.0, project(dirty(), q).costSol, 0.0)
        val tiny = row(original = 500_000L)
        val small = project(dirty(), tiny)
        assertEquals(.5, small.qtyToken, 0.0)
        assertEquals(0.0, small.partialSoldPct, 0.0)
        assertTrue(small.isOpen)
    }

    @Test fun fractionalCanonicalPartialKeepsItsSoldShareAndProtectiveExposure() {
        val c = row(original = 2_000_000L, remaining = 500_000L,
            lifecycle = Canonical.Lifecycle.PARTIALLY_CLOSED).copy(soldCostBasisSol = .0375)
        val out = project(dirty(), c)
        assertEquals(.5, out.qtyToken, 0.0)
        assertEquals(75.0, out.partialSoldPct, 0.0)
        assertTrue(out.canonicalProtectiveLot9508!!.matches(c.positionId, false))
        assertTrue(out.isOpen && out.hasTokens)
        val legacyDust = Position(qtyToken = .5, partialSoldPct = 75.0)
        assertFalse(legacyDust.isOpen || legacyDust.hasTokens)
        assertFalse(out.copy(qtyToken = 0.0).isOpen || out.copy(qtyToken = 0.0).hasTokens)
    }

    @Test fun protectiveMarkerNeverMakesEmptyOrInvalidQuantitiesOpen() {
        for (qty in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            val p = Position(qtyToken = qty, positionId = "fixture",
                canonicalProtectiveLot9508 = CanonicalProtectiveLot9508("fixture", true))
            assertFalse(p.isOpen || p.hasTokens)
        }
        assertFalse(Position().isOpen || Position().hasTokens)
        assertFalse(Position(qtyToken = .5, partialSoldPct = 75.0,
            canonicalProtectiveLot9508 = CanonicalProtectiveLot9508("fixture", true)).isOpen)
    }

    @Test fun aCopiedProtectionMarkerCannotAuthorizeAnotherPositionOrMode() {
        val c = row(original = 2_000_000L, remaining = 500_000L,
            lifecycle = Canonical.Lifecycle.PARTIALLY_CLOSED)
        val out = project(Position(), c)
        assertTrue(out.isOpen && out.hasTokens)
        for (foreign in listOf(out.copy(positionId = "different-lot"), out.copy(isPaperPosition = true))) {
            assertFalse(foreign.isOpen || foreign.hasTokens)
        }
    }

    @Test fun aProvenForeignCheckpointRepairsAlreadyStampedPriorLotState() {
        val c = row()
        val poisoned = dirty().copy(positionId = c.positionId, entryTime = c.openedAtMs)
        assertTrue(poisoned.profitWitness9465!!.valid9465())
        assertFalse(CanonicalExitProjection9508.sameLot(c.mint, poisoned, c))
        assertEquals(project(Position(), c), project(poisoned, c))
        val foreignMint = poisoned.copy(profitWitness9465 = poisoned.profitWitness9465!!.copy(
            positionId = c.positionId, mint = "different-mint"))
        assertEquals(project(Position(), c), project(foreignMint, c))
    }

    @Test fun unwitnessedSameIdHistoryCannotBeCalledForeignFromPriceDifferenceAlone() {
        val c = row()
        val old = dirty(c.positionId).copy(entryTime = c.openedAtMs, profitWitness9465 = null, pendingVerify = false)
        val out = project(old, c)
        assertEquals(c.entryPriceUsd, out.entryPrice, 0.0)
        assertTrue(out.profitLocked)
        assertEquals(old.peakGainPct, out.peakGainPct, 0.0)
        // This is an explicit migration limit: without exact contrary evidence,
        // a historical same-ID lock may be legitimate and cannot be discarded.
    }

    @Test fun exactSealedEntryProfileIsRecoveredInsteadOfThePriorLotsPolicy() {
        val c = row()
        val profile = seal(c)
        val out = project(dirty(), c, profile)
        assertEquals(profile.entryThresholdSnapshot, out.entryPolicySnapshot)
        assertEquals(profile.entryScore.toDouble(), out.entryScore, 0.0)
        assertEquals(profile.entryLiquidityUsd, out.entryLiquidityUsd, 0.0)
        assertEquals(profile.entryMarketCapUsd, out.entryMcap, 0.0)
        assertEquals("🔗", out.tradingModeEmoji)
        assertEquals(0.0, out.entryTakeProfitPct, 0.0) // an unrecorded target is unknown, never copied or guessed
        assertEquals(profile, seal(c))
    }

    @Test fun anotherPositionMintModeOrLaneCannotSupplyARecoveryProfile() {
        val c = row()
        val s = seal(c)
        for (wrong in listOf(s.copy(positionId = "other"), s.copy(mint = "other"),
            s.copy(mode8090 = "paper"), s.copy(mode8090 = "unknown"), s.copy(entryLane = "MOONSHOT"))) {
            val out = project(dirty(), c, wrong)
            assertEquals("", out.entryPolicySnapshot)
            assertEquals(0.0, out.entryScore, 0.0)
        }
    }

    @Test fun sameLotKeepsItsExistingPolicyAndFillsOnlyAnAbsentPolicy() {
        val c = row()
        val old = dirty(c.positionId)
        assertEquals(old.entryPolicySnapshot, project(old, c, seal(c)).entryPolicySnapshot)
        assertEquals(seal(c).entryThresholdSnapshot,
            project(old.copy(entryPolicySnapshot = ""), c, seal(c)).entryPolicySnapshot)
    }

    @Test fun correctedBasisDoesNotMakeAnOldWitnessPermissionForANewComparison() {
        PositionDisplayTruth8078.resetProfitWitnessForTest9465()
        try {
            val c = row().copy(entryCostSol = .06)
            val old = dirty(c.positionId).copy(entryTime = c.openedAtMs, priceBasisRescaled = false, pendingVerify = false,
                profitWitness9465 = PositionProfitWitness9465(c.mint, c.positionId, c.openedAtMs,
                    ExitReturnBasis9465.NET_SOL_ON_COST, .00005, 900.0, 3_000L, .001, .010))
            val out = project(old, c)
            assertSame(old.profitWitness9465, out.profitWitness9465)
            assertEquals(old.peakGainPct, out.peakGainPct, 0.0)
            val ts = TokenState(c.mint, position = out)
            assertNull(PositionDisplayTruth8078.verifiedRawHigh9465(ts, out.entryPrice, 4_000L))
            assertEquals("DENOMINATOR_CHANGED", ExitReturnBasis9465.comparisonStatus(
                ExitReturnBasis9465.NET_SOL_ON_COST, out.profitWitness9465!!.denominator,
                ExitReturnBasis9465.unitCost(out.costSol, out.qtyToken)))
        } finally { PositionDisplayTruth8078.resetProfitWitnessForTest9465() }
    }

    @Test fun aMatchingSameLotWitnessRemainsUsable() {
        PositionDisplayTruth8078.resetProfitWitnessForTest9465()
        try {
            val c = row(price = .001)
            val saved = PositionProfitWitness9465(c.mint, c.positionId, c.openedAtMs,
                ExitReturnBasis9465.NET_SOL_ON_COST, .00005, 900.0, 3_000L, .001, .010)
            val out = project(dirty(c.positionId).copy(entryTime = c.openedAtMs,
                priceBasisRescaled = false, profitWitness9465 = saved), c)
            assertEquals(.010, PositionDisplayTruth8078.verifiedRawHigh9465(
                TokenState(c.mint, position = out), out.entryPrice, 4_000L)!!, 0.0)
        } finally { PositionDisplayTruth8078.resetProfitWitnessForTest9465() }
    }

    @Test fun theOriginalPendingGuideCannotBecomeAProvenFillPeak() {
        val c = row()
        val draft = Position(positionId = c.positionId, isPaperPosition = false, pendingVerify = true,
            qtyToken = 1_000.0, entryTime = c.openedAtMs, entryPrice = .010, highestPrice = .020,
            lowestPrice = .005, peakGainPct = 100.0, entrySupplyAssumed = 1e9,
            entryPolicySnapshot = "this-entry-policy")
        val out = project(draft, c)
        assertEquals(.002, out.entryPrice, 0.0)
        assertEquals(.002, out.highestPrice, 0.0)
        assertEquals(.002, out.lowestPrice, 0.0)
        assertEquals(0.0, out.peakGainPct, 0.0)
        assertEquals(0.0, out.entrySupplyAssumed, 0.0)
        assertEquals(.2, out.priceBasisRescaleFactor, 1e-12)
        assertEquals("this-entry-policy", out.entryPolicySnapshot)
        val protected = out.copy(highestPrice = .003, peakGainPct = 50.0,
            catastropheStrike6904 = true, lastTickFloorBreach = true)
        val again = project(protected, c)
        assertSame(protected, again)
        assertEquals(.003, again.highestPrice, 0.0)
        assertEquals(50.0, again.peakGainPct, 0.0)
        assertTrue(again.catastropheStrike6904 && again.lastTickFloorBreach)
    }

    @Test fun aCompatibleCashWitnessSurvivesTheFirstKnownRawEntryPrice() {
        val c = row()
        val cash = PositionProfitWitness9465(c.mint, c.positionId, c.openedAtMs,
            ExitReturnBasis9465.NET_SOL_ON_COST, .00005, 64.0, 3_000L)
        val old = Position(positionId = c.positionId, isPaperPosition = false, qtyToken = 1_000.0,
            entryTime = c.openedAtMs, entryPrice = 0.0, costSol = .05, highestPrice = .9,
            peakGainPct = 64.0, profitWitness9465 = cash)
        val out = project(old, c)
        assertEquals(.002, out.highestPrice, 0.0)
        assertEquals(64.0, out.peakGainPct, 0.0)
        assertSame(cash, out.profitWitness9465)
        assertFalse(out.profitWitness9465!!.hasRawPrice9465())
        assertEquals("MATCHED_UNIT_BASIS", ExitReturnBasis9465.comparisonStatus(cash.returnBasis,
            cash.denominator, ExitReturnBasis9465.unitCost(out.costSol, out.qtyToken)))
    }

    @Test fun malformedOrTerminalRowsCannotCreateAPosition() {
        val c = row()
        val old = dirty()
        assertNull(CanonicalExitProjection9508.project("wrong-mint", old, c))
        for (bad in listOf(c.copy(positionId = ""), c.copy(mode = "unknown"),
            c.copy(lifecycle = Canonical.Lifecycle.CLOSED), c.copy(lifecycle = Canonical.Lifecycle.PENDING_ENTRY),
            c.copy(lifecycle = Canonical.Lifecycle.QUARANTINED, quarantineReason = "DUST_UNROUTABLE_7714"),
            c.copy(quantityScale = -1), c.copy(quantityScale = 19), c.copy(remainingQtyRaw = BigInteger.ZERO),
            c.copy(remainingQtyRaw = BigInteger.valueOf(-1L)))) {
            assertNull(CanonicalExitProjection9508.project(c.mint, old, bad))
        }
    }
}
