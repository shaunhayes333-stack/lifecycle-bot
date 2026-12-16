package com.lifecyclebot.perps

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import java.math.BigInteger

/** Learning-only proof. Never authorizes or changes a venue request or settlement. */
internal object MetalLiveOutcomeA11 {
    fun entryKey(positionId: String, paper: Boolean): String = "METALS_A11:${if (paper) "paper" else "live"}:$positionId"

    fun confirmedPercent(
        requestedId: String, symbol: String, appliedNow: Boolean, signature: String?,
        before: CanonicalPositionAuthority6441.Position, after: CanonicalPositionAuthority6441.Position,
        actualMintDelta: BigInteger?, proceeds: Double,
    ): Double? = DeskLiveOutcomeProofA11.confirmedPercent(
        DeskLiveOutcomeProofA11.Desk.METALS,
        requestedId, symbol, appliedNow, signature, before, after, actualMintDelta, proceeds,
    )
}
