package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.CanonicalProtectiveLot9508
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Canonical
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450

/**
 * Project the selected protective lot, never a different entry retained at the same mint.
 * This owns no wallet, lifecycle or exit policy. An unknown canonical fill stays unpriced;
 * funded quarantines still receive a position for the existing protective/mark-repair paths.
 */
internal object CanonicalExitProjection9508 {
    fun sameLot(mint: String, previous: Position, row: Canonical.Position): Boolean =
        mint == row.mint && row.positionId.isNotBlank() && previous.positionId == row.positionId &&
            previous.isPaperPosition == row.mode.equals("paper", true) &&
            // 9507 could already have stamped this ID over an older lot. A valid
            // typed checkpoint from another mint/ID proves that inherited state;
            // a price correction alone does not, and must not erase real locks.
            previous.profitWitness9465?.let {
                !it.valid9465() || (it.mint == mint && it.positionId == row.positionId)
            } != false

    private fun exactProfile(row: Canonical.Position, profile: EntryStrategySnapshot6450.Snapshot?) =
        profile?.takeIf {
            it.positionId == row.positionId && it.mint == row.mint &&
                it.mode8090.equals(row.mode, true) && it.entryLane.equals(row.lane, true)
        }

    private fun soldShare(row: Canonical.Position): Double? =
        if (row.originalQtyRaw.signum() > 0 && row.remainingQtyRaw.signum() >= 0 &&
            row.remainingQtyRaw <= row.originalQtyRaw) {
            // Same original-quantity denominator as the canonical partial-fill committer.
            (100.0 * (1.0 - row.remainingQtyRaw.toDouble() / row.originalQtyRaw.toDouble()))
                .takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
        } else null

    fun project(
        mint: String,
        previous: Position,
        row: Canonical.Position,
        profile: EntryStrategySnapshot6450.Snapshot? = null,
    ): Position? {
        if (mint != row.mint || row.positionId.isBlank() ||
            (!row.mode.equals("paper", true) && !row.mode.equals("live", true)) ||
            row.quantityScale !in 0..18 || row.remainingQtyRaw.signum() <= 0 ||
            (row.lifecycle != Canonical.Lifecycle.OPEN &&
                row.lifecycle != Canonical.Lifecycle.PARTIALLY_CLOSED &&
                row.lifecycle != Canonical.Lifecycle.QUARANTINED)) return null
        if (row.lifecycle == Canonical.Lifecycle.QUARANTINED &&
            !Canonical.isFundedProtectiveQuarantine7807(row)) return null
        val quantity = row.remainingQtyRaw.toBigDecimal().movePointLeft(row.quantityScale).toDouble()
        if (!quantity.isFinite() || quantity <= 0.0) return null
        val cost = (row.entryCostSol - row.soldCostBasisSol).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val entry = row.entryPriceUsd.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val paper = row.mode.equals("paper", true)
        val exact = exactProfile(row, profile)
        val same = sameLot(mint, previous, row)
        val partial = soldShare(row) ?: if (same) previous.partialSoldPct else 0.0
        val exactWitness = previous.profitWitness9465?.takeIf {
            it.valid9465() && it.mint == mint && it.positionId == row.positionId && it.entryTimeMs == row.openedAtMs
        }
        val compatibleRaw = exactWitness?.let { it.hasRawPrice9465() &&
            com.lifecyclebot.engine.truth.ExitReturnBasis9465.sameDenominator(it.rawEntryUsd, entry) } == true
        val compatibleReturn = exactWitness?.let {
            val denominator = if (it.returnBasis == com.lifecyclebot.engine.truth.ExitReturnBasis9465.NET_SOL_ON_COST)
                com.lifecyclebot.engine.truth.ExitReturnBasis9465.unitCost(cost, quantity) else entry
            com.lifecyclebot.engine.truth.ExitReturnBasis9465.sameDenominator(it.denominator, denominator)
        } == true
        val firstVerifiedBasis = same && entry > 0.0 && !compatibleRaw &&
            ((previous.pendingVerify && previous.canonicalProtectiveLot9508?.matches(row.positionId, paper) != true) ||
                previous.entryPrice <= 0.0)
        val resetUnprovedReturn = firstVerifiedBasis && !compatibleReturn

        if (same) {
            val policy = previous.entryPolicySnapshot.ifBlank { exact?.entryThresholdSnapshot.orEmpty() }
            // Most 500 ms protective reads have no change. Keep the live object and its
            // mutable peak/witness state instead of allocating an equal copy every time.
            if (!firstVerifiedBasis && previous.qtyToken == quantity && previous.entryPrice == entry &&
                previous.entryTime == row.openedAtMs && previous.costSol == cost &&
                previous.tradingMode == row.lane && previous.partialSoldPct == partial &&
                previous.entryPriceSource == row.entryPriceSource &&
                previous.entryPoolAddress == row.entryPoolAddress && previous.entryDex == row.entryDex &&
                previous.entryPolicySnapshot == policy && !previous.pendingVerify &&
                previous.canonicalAssetClassTag == row.assetClass.tag &&
                previous.canonicalProtectiveLot9508?.matches(row.positionId, paper) == true) return previous
            return previous.copy(
                qtyToken = quantity, entryPrice = entry, entryTime = row.openedAtMs, costSol = cost,
                entryPriceSource = row.entryPriceSource, entryPoolAddress = row.entryPoolAddress,
                entryDex = row.entryDex, tradingMode = row.lane, partialSoldPct = partial,
                entryPolicySnapshot = policy, pendingVerify = false, canonicalAssetClassTag = row.assetClass.tag,
                // A provisional guide is not an observed peak on the proven fill basis.
                // Once canonical protection has started, preserve its actual evolving state.
                highestPrice = if (firstVerifiedBasis) entry else previous.highestPrice,
                lowestPrice = if (firstVerifiedBasis) entry else previous.lowestPrice,
                peakGainPct = if (resetUnprovedReturn) 0.0 else previous.peakGainPct,
                profitWitness9465 = if (resetUnprovedReturn) null else previous.profitWitness9465,
                entrySupplyAssumed = if (firstVerifiedBasis) 0.0 else previous.entrySupplyAssumed,
                priceBasisRescaled = if (firstVerifiedBasis) true else previous.priceBasisRescaled,
                priceBasisRescaleFactor = if (firstVerifiedBasis && previous.entryPrice > 0.0)
                    entry / previous.entryPrice else previous.priceBasisRescaleFactor,
                canonicalProtectiveLot9508 = previous.canonicalProtectiveLot9508
                    ?.takeIf { it.matches(row.positionId, paper) } ?: CanonicalProtectiveLot9508(row.positionId, paper),
            )
        }

        // A different lot or mode cannot lend peaks, banked shares, stop strikes, route
        // state, profit witnesses or an entry policy. Exact sealed profiles and the
        // existing position-keyed runner/exit books remain available under this row's ID.
        return Position(
            qtyToken = quantity, entryPrice = entry, entryTime = row.openedAtMs, costSol = cost,
            highestPrice = entry, lowestPrice = entry, positionId = row.positionId,
            entryPriceSource = row.entryPriceSource, entryPoolAddress = row.entryPoolAddress,
            entryDex = row.entryDex, isPaperPosition = paper, tradingMode = row.lane,
            tradingModeEmoji = "🔗",
            entryPhase = "CANONICAL_EXIT_RECOVERY_9508",
            entryScore = exact?.entryScore?.toDouble() ?: 0.0,
            entryLiquidityUsd = exact?.entryLiquidityUsd?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
            entryMcap = exact?.entryMarketCapUsd?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
            entryPolicySnapshot = exact?.entryThresholdSnapshot.orEmpty(), partialSoldPct = partial,
            pendingVerify = false, canonicalAssetClassTag = row.assetClass.tag,
            canonicalProtectiveLot9508 = CanonicalProtectiveLot9508(row.positionId, paper),
        )
    }
}
