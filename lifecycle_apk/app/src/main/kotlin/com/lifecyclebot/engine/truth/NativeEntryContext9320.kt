package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.TradeEnvironment

/** Native lane views carry the committed lot's USD/token basis and its sealed decision observations separately. */
object NativeEntryContext9320 {
    data class Context(
        val positionId: String,
        val mint: String,
        val isPaper: Boolean,
        val attemptId: String,
        val sourceEntryTimeMs: Long,
        val entryTimeMs: Long,
        val confirmed: Boolean,
        val entryPriceUsd: Double? = null,
        val remainingCostSol: Double? = null,
        val originalCostSol: Double? = null,
        val originalQty: Double? = null,
        val decisionMarketCapUsd: Double? = null,
        val decisionLiquidityUsd: Double? = null,
        val decisionScore: Double? = null,
        val observations: Map<String, Double> = emptyMap(),
        val lane: String = "",
        val decisionDeployer: String? = null,
    ) {
        fun observation(key: String): Double? = observations[AdaptiveEntryWitness8527.PREFIX + key]
    }

    fun pending(mint: String, isPaper: Boolean, attemptId: String, entryTimeMs: Long, positionId: String = "", lane: String = ""): Context? {
        val owner = CanonicalLaneIdentity6506.canonical(lane)
        if (mint.isBlank() || owner.isBlank() || (attemptId.isBlank() && positionId.isBlank()) || entryTimeMs <= 0L) return null
        return Context(positionId, mint, isPaper, attemptId, entryTimeMs, entryTimeMs, false, lane = owner)
    }

    /** The price already has its USD denomination from the canonical fill; never divide SOL by tokens here. */
    fun confirmed(
        position: CanonicalPositionAuthority6441.Position?,
        seal: EntryStrategySnapshot6450.Snapshot?,
        positionId: String,
        mint: String,
        isPaper: Boolean,
        sourceEntryTimeMs: Long,
        attemptId: String = "",
    ): Context? {
        val p = position ?: return null
        if (positionId.isBlank() || p.positionId != positionId || p.mint != mint ||
            !p.mode.equals(if (isPaper) "paper" else "live", true) ||
            p.lifecycle !in setOf(CanonicalPositionAuthority6441.Lifecycle.OPEN, CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED) ||
            p.remainingQtyRaw.signum() <= 0 || p.originalQtyRaw.signum() <= 0 || p.quantityScale !in 0..18 ||
            !p.entryCostSol.isFinite() || p.entryCostSol <= 0.0 || !p.soldCostBasisSol.isFinite() ||
            p.soldCostBasisSol < 0.0 || p.soldCostBasisSol >= p.entryCostSol ||
            !p.entryPriceUsd.isFinite() || p.entryPriceUsd <= 0.0 || p.openedAtMs <= 0L) return null
        val owner = CanonicalLaneIdentity6506.canonical(p.lane)
        if (owner.isBlank()) return null
        val exactSeal = seal?.takeIf {
            CanonicalLaneIdentity6506.canonical(it.entryLane) == owner && it.positionId == positionId && it.mint == mint && it.mode8090.equals(p.mode, true) &&
                it.entryTimestampMs > 0L && (sourceEntryTimeMs <= 0L || it.entryTimestampMs == sourceEntryTimeMs ||
                    sourceEntryTimeMs == p.openedAtMs)
        }
        // A mismatched seal cannot lend another generation's features or bind a pending registration.
        if (seal != null && exactSeal == null) return null
        val sourceTime = exactSeal?.entryTimestampMs ?: sourceEntryTimeMs.takeIf { it > 0L } ?: p.openedAtMs
        val observations = AdaptiveEntryWitness8527.canonicalFeatures8527(exactSeal, mint,
            if (isPaper) TradeEnvironment.PAPER else TradeEnvironment.LIVE, sourceTime)
        val qty = p.originalQtyRaw.toBigDecimal().movePointLeft(p.quantityScale).toDouble()
        if (!qty.isFinite() || qty <= 0.0) return null
        return Context(positionId, mint, isPaper, attemptId, sourceTime, p.openedAtMs, true,
            p.entryPriceUsd, p.entryCostSol - p.soldCostBasisSol, p.entryCostSol, qty,
            observations[AdaptiveEntryWitness8527.PREFIX + "mcap"]?.takeIf { it > 0.0 },
            observations[AdaptiveEntryWitness8527.PREFIX + "liquidity"]?.takeIf { it >= 0.0 },
            observations[AdaptiveEntryWitness8527.PREFIX + "nativeScore8528_" + CanonicalLaneIdentity6506.canonical(p.lane)]
                ?.takeIf { it.isFinite() }, observations.toMap(), owner, exactSeal?.entryDeployer?.takeIf { it.isNotBlank() })
    }

    /** Pending native ownership may be bound only by this same submitted attempt's verified callback. */
    fun canProject(previous: Context?, next: Context): Boolean {
        val old = previous ?: return false
        if (!next.confirmed || old.mint != next.mint || old.isPaper != next.isPaper ||
            old.lane.isBlank() || old.lane != next.lane) return false
        if (old.positionId.isNotBlank() && old.positionId == next.positionId) return true
        if (old.confirmed) return false
        return old.attemptId.isNotBlank() && old.attemptId == next.attemptId &&
            old.sourceEntryTimeMs > 0L && old.sourceEntryTimeMs == next.sourceEntryTimeMs
    }

    /** Unknown decision observations are absent; neither a default zero nor an inferred proxy is an observation. */
    fun holderCount(context: Context): Int? = context.observation("holderCount")
        ?.takeIf { it >= 0.0 && it <= Int.MAX_VALUE && it % 1.0 == 0.0 }?.toInt()

    fun tokenAgeSeconds(context: Context): Int? = context.observation("tokenAge")
        ?.takeIf { it >= 0.0 }?.times(60.0)?.takeIf { it.isFinite() && it <= Int.MAX_VALUE }?.toInt()

    /** A saved actual basis is usable during canonical hydration; a saved pending quote is not. */
    fun restoredBasis(confirmedValue: Double?, savedValue: Double, pending: Boolean): Double? =
        confirmedValue?.takeIf { it.isFinite() && it > 0.0 }
            ?: savedValue.takeIf { !pending && it.isFinite() && it > 0.0 }

    fun highWater(previousConfirmed: Boolean, previousHigh: Double, fillPriceUsd: Double): Double =
        if (previousConfirmed && previousHigh.isFinite() && previousHigh >= fillPriceUsd) previousHigh else fillPriceUsd
}
