package com.lifecyclebot.v3.scoring

import com.lifecyclebot.engine.truth.AssetClass
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Cpa

/** Native statistics may read only the exact externally settled MANIPULATED lot, never a history search. */
internal object ManipulatedCloseReceiptA25 {
    fun select(mint: String, paper: Boolean, nativeEntryMs: Long, settledPositionId: String?,
               read: (String) -> Cpa.Position?): Cpa.Position? {
        if (mint.isBlank() || nativeEntryMs <= 0L || settledPositionId.isNullOrBlank()) return null
        val row = read(settledPositionId) ?: return null
        return row.takeIf {
            it.positionId == settledPositionId && it.mint == mint &&
                it.mode.equals(if (paper) "paper" else "live", true) &&
                it.assetClass == AssetClass.SOLANA_TOKEN && it.lane.equals("MANIPULATED", true) &&
                it.lifecycle == Cpa.Lifecycle.CLOSED && it.remainingQtyRaw.signum() == 0 &&
                nativeEntryMs in it.openedAtMs..it.lastMutationMs
        }
    }
}
