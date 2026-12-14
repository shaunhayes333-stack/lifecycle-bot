package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Canonical
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Executes the entire production BotService method with storage/provider boundary adapters. */
class ActualSnapshotTest {
    private val fixtures = Aate9508CanonicalExitProjectionTest()

    @Before fun reset() {
        RuntimeModeAuthority.paper = false
        TradeHistoryStore.buys = emptyMap()
        TradeHistoryStore.reads = 0
        TokenMapAuthority.cached = null
        PipelineHealthCollector.labels.clear()
        Canonical.rows = emptyList()
        Canonical.getHook = null
        Canonical.scopeHook = null
        PipelineHealthCollector.committedHook = null
        EntryStrategySnapshot6450.lookupHook = null
        EntryStrategySnapshot6450.profiles = emptyMap()
    }

    private fun token(p: Position) = TokenState("fixture-mint", position = p,
        lastPrice = .002, lastPriceUpdate = System.currentTimeMillis())

    @Test fun frozen9507ProductionNegativeControlAndCurrentMethodDisagreeForAnotherLot() {
        val c = fixtures.row()
        Canonical.rows = listOf(c)
        val prior = fixtures.dirty().copy(pendingVerify = false)
        val legacy = LegacySnapshot9507Harness()
        legacy.status.tokens[c.mint] = token(prior)
        val poisoned = legacy.run().single().position
        assertEquals(c.positionId, poisoned.positionId)
        assertEquals(c.openedAtMs, poisoned.entryTime)
        assertEquals(.001, poisoned.entryPrice, 0.0)
        assertEquals(100.0, (c.entryPriceUsd / poisoned.entryPrice - 1.0) * 100.0, 0.0)
        assertEquals(75.0, poisoned.partialSoldPct, 0.0)
        assertEquals(900.0, poisoned.peakGainPct, 0.0)
        assertTrue(poisoned.profitLocked && poisoned.capitalRecovered && poisoned.catastropheStrike6904)
        assertEquals(prior.positionId, poisoned.profitWitness9465!!.positionId)

        val current = CurrentSnapshotHarness()
        current.status.tokens[c.mint] = token(prior)
        val corrected = current.run().single().position
        assertEquals(c.entryPriceUsd, corrected.entryPrice, 0.0)
        assertEquals(c.entryPoolAddress, corrected.entryPoolAddress)
        assertEquals(0.0, corrected.partialSoldPct, 0.0)
        assertEquals(0.0, corrected.peakGainPct, 0.0)
        assertFalse(corrected.profitLocked || corrected.capitalRecovered || corrected.catastropheStrike6904)
        assertNull(corrected.profitWitness9465)
        assertSame(corrected, current.run().single().position)
    }

    @Test fun frozen9507ModeLeakIsNotCopiedByTheCurrentMethod() {
        val c = fixtures.row()
        Canonical.rows = listOf(c)
        val prior = fixtures.dirty(id = c.positionId, paper = true)
        val legacy = LegacySnapshot9507Harness()
        legacy.status.tokens[c.mint] = token(prior)
        val bad = legacy.run().single().position
        assertFalse(bad.isPaperPosition)
        assertTrue(bad.profitLocked)
        assertEquals(.001, bad.entryPrice, 0.0)
        val current = CurrentSnapshotHarness()
        current.status.tokens[c.mint] = token(prior)
        val good = current.run().single().position
        assertFalse(good.isPaperPosition || good.profitLocked)
        assertEquals(.002, good.entryPrice, 0.0)
    }

    @Test fun previouslyStamped9507OutputWithAForeignWitnessIsRepairedOnUpgrade() {
        val c = fixtures.row()
        Canonical.rows = listOf(c)
        val legacy = LegacySnapshot9507Harness()
        legacy.status.tokens[c.mint] = token(fixtures.dirty().copy(pendingVerify = false))
        val poisoned = legacy.run().single().position
        assertEquals(c.positionId, poisoned.positionId)
        assertNotEquals(c.positionId, poisoned.profitWitness9465!!.positionId)
        val current = CurrentSnapshotHarness()
        current.status.tokens[c.mint] = token(poisoned)
        val repaired = current.run().single().position
        assertEquals(c.entryPriceUsd, repaired.entryPrice, 0.0)
        assertNull(repaired.profitWitness9465)
        assertEquals(0.0, repaired.peakGainPct, 0.0)
        assertFalse(repaired.profitLocked || repaired.capitalRecovered)
        assertEquals(0.0, repaired.partialSoldPct, 0.0)
    }

    @Test fun recoveredCanonicalIdPreservesCapturedPolicyAndCurrentProtectiveState() {
        val c = fixtures.row()
        val pending = Position(positionId = "LIVE:fixture-mint:reserved-attempt", qtyToken = 1_000.0,
            entryPrice = .001, entryTime = c.openedAtMs, costSol = .05, isPaperPosition = false,
            tradingMode = c.lane, pendingVerify = true, entryPolicySnapshot = "verified-attempt-policy",
            entryTakeProfitPct = 77.0, entryScore = 89.0, entryLiquidityUsd = 8_000.0, entryMcap = 40_000.0)
        val runtime = TokenState(c.mint, position = pending)
        val captured = requireNotNull(VerifiedEntryHandoff9508.capture(runtime, pending.positionId, "attempt", 1L))
        val receipt = VerifiedEntryHandoff9508.Receipt(c.mint, false, "attempt", 1L)
        receipt.recordCommitted(c.positionId, c.mint, false, 1L)
        Canonical.rows = listOf(c) // successful mirror has just published OPEN under a recovered ID
        val current = CurrentSnapshotHarness()
        current.status.tokens[c.mint] = runtime
        current.providerPrice = .0021
        pending.entryPolicySnapshot = "late-mutation-does-not-rewrite-the-capture"

        val protective = current.run().single() // interleave before the verified callback seals its entry
        assertSame(runtime, protective)
        assertEquals(c.positionId, protective.position.positionId)
        assertEquals("", protective.position.entryPolicySnapshot)
        assertSame(runtime, current.providerTargets.single())
        protective.position.catastropheStrike6904 = true
        protective.position.lastTickFloorBreach = true
        protective.position.peakGainPct = 40.0
        val promoted = requireNotNull(VerifiedEntryHandoff9508.publish(runtime, captured, receipt))
        assertEquals("verified-attempt-policy", promoted.entryPolicySnapshot)
        assertEquals(77.0, promoted.entryTakeProfitPct, 0.0)
        assertEquals(89.0, promoted.entryScore, 0.0)
        assertEquals(8_000.0, promoted.entryLiquidityUsd, 0.0)
        assertEquals(80_000.0, promoted.entryMcap, 0.0)
        assertEquals(c.entryPriceUsd, promoted.entryPrice, 0.0)
        assertTrue(promoted.catastropheStrike6904 && promoted.lastTickFloorBreach)
        assertEquals(40.0, promoted.peakGainPct, 0.0)
        assertEquals(.0021, runtime.lastPrice, 0.0)
        val seal = VerifiedEntryHandoff9508.forSeal(captured, receipt)
        assertEquals(c.entryPriceUsd, seal.entryPrice, 0.0)
        assertEquals("verified-attempt-policy", seal.entryPolicySnapshot)
        assertEquals(77.0, seal.entryTakeProfitPct, 0.0)
        assertSame(promoted, current.run().single().position)
    }

    @Test fun unrelatedLatestBuyCannotPriceAnUnknownCanonicalEntry() {
        val c = fixtures.row(price = 0.0)
        Canonical.rows = listOf(c)
        TradeHistoryStore.buys = mapOf(c.mint to Buy(.007, .008))
        val legacy = LegacySnapshot9507Harness()
        assertEquals(.007, legacy.run().single().position.entryPrice, 0.0)
        assertEquals(1, TradeHistoryStore.reads)

        val current = CurrentSnapshotHarness()
        val out = current.run().single().position
        assertEquals(0.0, out.entryPrice, 0.0)
        assertTrue(out.isOpen)
        assertEquals(1, TradeHistoryStore.reads) // no journal fallback in the current method
        assertTrue(PipelineHealthCollector.labels.contains("MISSING_MARK_CAUSE_7001_NO_ENTRY_PRICE"))
        assertTrue(PipelineHealthCollector.labels.contains("CANONICAL_EXIT_MARK_REFRESH_QUEUED_6513"))
    }

    @Test fun noCanonicalRowsCannotPromoteLegacyRuntimeRowsIntoExitAuthority() {
        val current = CurrentSnapshotHarness()
        val prior = fixtures.dirty().copy(qtyToken = 1_000.0)
        current.status.tokens["fixture-mint"] = token(prior)
        assertTrue(current.run().isEmpty())
        assertSame(prior, current.status.tokens["fixture-mint"]!!.position)
        assertEquals(0, TradeHistoryStore.reads)
    }

    @Test fun closedRowsAndTheOtherAccountModeStayOutsideTheCurrentSnapshot() {
        val c = fixtures.row()
        Canonical.rows = listOf(c.copy(mode = "paper"), c.copy(lifecycle = Canonical.Lifecycle.CLOSED))
        assertTrue(CurrentSnapshotHarness().run().isEmpty())
        RuntimeModeAuthority.paper = true
        val out = CurrentSnapshotHarness().run().single().position
        assertTrue(out.isPaperPosition)
    }

    @Test fun fundedUnpricedQuarantineStillQueuesProtectiveMarkRepair() {
        val c = fixtures.row(price = 0.0, lifecycle = Canonical.Lifecycle.QUARANTINED)
            .copy(entryCostSol = 0.0, quarantineReason = "ONCHAIN_COST_PENDING")
        Canonical.rows = listOf(c)
        val current = CurrentSnapshotHarness()
        current.status.tokens[c.mint] = token(fixtures.dirty())
        val out = current.run().single().position
        assertEquals(c.positionId, out.positionId)
        assertTrue(out.isOpen)
        assertEquals(0.0, out.entryPrice, 0.0)
        assertTrue(PipelineHealthCollector.labels.contains("CANONICAL_EXIT_MARK_REFRESH_QUEUED_6513"))
        Canonical.rows = listOf(c.copy(remainingQtyRaw = BigInteger.ZERO),
            c.copy(quarantineReason = "LEGACY_REPLAY"))
        assertTrue(current.run().isEmpty())
    }

    @Test fun actualMethodKeepsFractionalPartialInventoryProtectivelyVisible() {
        val c = fixtures.row(original = 2_000_000L, remaining = 500_000L,
            lifecycle = Canonical.Lifecycle.PARTIALLY_CLOSED).copy(soldCostBasisSol = .0375)
        Canonical.rows = listOf(c)
        val current = CurrentSnapshotHarness()
        val out = current.run().single().position
        assertEquals(.5, out.qtyToken, 0.0)
        assertEquals(75.0, out.partialSoldPct, 0.0)
        assertTrue(out.isOpen && out.hasTokens)
        Canonical.rows = listOf(c.copy(lifecycle = Canonical.Lifecycle.CLOSED,
            remainingQtyRaw = BigInteger.ZERO))
        assertTrue(current.run().isEmpty())
    }

    @Test fun actualMethodRecoversExactCachedPolicyWithoutReplacingSameLotLocks() {
        val c = fixtures.row()
        Canonical.rows = listOf(c)
        val s = EntryStrategySnapshot6450.Snapshot(positionId = c.positionId, mint = c.mint,
            entryLane = c.lane, entryStrategyPid = "exact", entryTactic = "exact", entryRiskProfile = "exact",
            entryExitProfile = "exact-exit", entrySource = "exact", entryScore = 80,
            entryLiquiditySol = 10.0, entryMarketCapUsd = 50_000.0, entryTimestampMs = c.openedAtMs,
            entryThresholdSnapshot = "exact-position-policy", mode8090 = c.mode)
        EntryStrategySnapshot6450.profiles = mapOf(c.positionId to s)
        val current = CurrentSnapshotHarness()
        current.status.tokens[c.mint] = token(fixtures.dirty())
        val recovered = current.run().single().position
        assertEquals(s.entryThresholdSnapshot, recovered.entryPolicySnapshot)
        val protected = recovered.copy(profitLocked = true, lockedProfitFloor = .02, peakGainPct = 90.0)
        current.status.tokens[c.mint]!!.position = protected
        assertSame(protected, current.run().single().position)
        assertTrue(protected.profitLocked)
    }

    @Test fun existingFreshPriceCacheHydrationStillUsesTheCanonicalEntry() {
        val c = fixtures.row()
        Canonical.rows = listOf(c)
        val now = System.currentTimeMillis()
        TokenMapAuthority.cached = TokenMap(priceUsd = .0021, updatedAtMs = now,
            sourceScanner = "fixture-cache", poolAddress = c.entryPoolAddress, dexId = c.entryDex)
        val current = CurrentSnapshotHarness()
        val out = current.run().single()
        assertEquals(.0021, out.lastPrice, 0.0)
        assertEquals(now, out.lastPriceUpdate)
        assertEquals(c.entryPriceUsd, out.position.entryPrice, 0.0)
        assertEquals(c.entryPoolAddress, out.position.entryPoolAddress)
    }
}
