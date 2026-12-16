package com.lifecyclebot.perps

import com.lifecyclebot.engine.truth.AssetClass
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.WholePositionEconomics7835
import java.math.BigInteger

/** Learning-only proof. Never authorizes or changes a venue request or settlement. */
internal object DeskLiveOutcomeProofA11 {
    /** Only these exact audited pairs may ask for proof; no caller-supplied strings. */
    enum class Desk(val lane: String, val assetClass: AssetClass) {
        METALS("METALS", AssetClass.METAL),
        FOREX("FOREX", AssetClass.FOREX),
        TOKENIZED_STOCKS("TOKENIZEDSTOCKS", AssetClass.STOCK),
    }

    fun confirmedPercent(
        desk: Desk,
        requestedId: String, symbol: String, appliedNow: Boolean, signature: String?,
        before: CanonicalPositionAuthority6441.Position, after: CanonicalPositionAuthority6441.Position,
        actualMintDelta: BigInteger?, proceeds: Double,
    ): Double? {
        if (!appliedNow || signature.isNullOrBlank() || before.positionId != requestedId ||
            after.positionId != requestedId || before.mode != "live" || after.mode != "live" ||
            before.lane != desk.lane || after.lane != before.lane || before.symbol != symbol ||
            after.symbol != symbol || before.assetClass != desk.assetClass ||
            after.assetClass != before.assetClass || before.mint.isBlank() || after.mint != before.mint ||
            before.runId.isBlank() || before.runId != after.runId || before.openedAtMs != after.openedAtMs ||
            before.entryCostSol != after.entryCostSol || before.remainingQtyRaw.signum() <= 0 ||
            before.lifecycle !in setOf(CanonicalPositionAuthority6441.Lifecycle.OPEN,
                CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED) ||
            actualMintDelta != before.remainingQtyRaw.negate() ||
            !proceeds.isFinite() || proceeds <= 0.0) return null
        // Ensure this mutation's return is represented in the final canonical row.
        val booked = after.realizedProceedsSol - before.realizedProceedsSol
        if (!booked.isFinite() || kotlin.math.abs(booked - proceeds) > maxOf(1e-12, proceeds * 1e-9)) return null
        return runCatching { WholePositionEconomics7835.from(after).returnPct }.getOrNull()?.takeIf { it.isFinite() }
    }
}
