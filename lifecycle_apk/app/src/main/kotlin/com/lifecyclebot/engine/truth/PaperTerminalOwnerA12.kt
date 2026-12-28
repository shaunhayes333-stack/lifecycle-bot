package com.lifecyclebot.engine.truth

/** Immutable canonical identity expected by one trader's PAPER terminal request. */
data class PaperTerminalOwnerA12(
    val positionId: String,
    val mint: String,
    val lane: String,
    val assetClass: AssetClass,
) {
    fun matches(row: CanonicalPositionAuthority6441.Position?): Boolean =
        row != null && row.positionId == positionId && row.mode.equals("paper", true) &&
            row.mint == mint && row.lane == lane && row.assetClass == assetClass

    fun mayRetire(row: CanonicalPositionAuthority6441.Position?): Boolean =
        row != null && matches(row) && row.remainingQtyRaw.signum() == 0 &&
            !CanonicalPaperTerminalBridge6469.recoveryPending9865(positionId) &&
            (row.lifecycle == CanonicalPositionAuthority6441.Lifecycle.CLOSED || PaperRetire9017.isRetired9017(row))
}
