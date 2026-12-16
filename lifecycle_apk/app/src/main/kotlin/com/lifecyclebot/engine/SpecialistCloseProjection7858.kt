package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441

/** Specialist inventory is a projection. A sell request alone cannot close it. */
internal object SpecialistCloseProjection7858 {
    /** An old sell receipt cannot remove a same-mint replacement native position. */
    fun matchesExpectedLotA03(
        expected: com.lifecyclebot.data.Position,
        paper: Boolean,
        nativePaper: Boolean,
        nativePositionId: String?,
        nativeEntryTimeMs: Long,
    ): Boolean = expected.positionId.isNotBlank() && expected.isPaperPosition == paper && nativePaper == paper &&
        if (!nativePositionId.isNullOrBlank()) nativePositionId == expected.positionId
        else expected.entryTime > 0L && expected.entryTime == nativeEntryTimeMs

    /** Only a unique settled lot belonging to this owner and overlapping its native position can train it. */
    fun settledOutcome(mint: String, paper: Boolean, entryTimeMs: Long, ownerLane: String):
        com.lifecyclebot.engine.truth.WholePositionEconomics7835.Outcome? {
        val mode = if (paper) "PAPER" else "LIVE"
        val row = CanonicalPositionAuthority6441.closedPositions().singleOrNull {
            it.mint == mint && it.mode.equals(mode, true) &&
                it.lane.replace("_", "").equals(ownerLane.replace("_", ""), true) &&
                entryTimeMs in it.openedAtMs..it.lastMutationMs && it.remainingQtyRaw.signum() == 0
        } ?: return null
        return runCatching { com.lifecyclebot.engine.truth.WholePositionEconomics7835.from(row) }.getOrNull()
    }

    fun mayClose(mint: String, paper: Boolean, entryTimeMs: Long): Boolean {
        val mode = if (paper) "PAPER" else "LIVE"
        val finalized = try {
            val stillOpen = CanonicalPositionAuthority6441.openPositions().any {
                it.mint == mint && it.mode.equals(mode, true) && it.remainingQtyRaw.signum() > 0
            } || (!paper && CanonicalPositionAuthority6441.protectiveInventory7807("live").any {
                it.mint == mint && it.remainingQtyRaw.signum() > 0
            })
            !stillOpen && CanonicalPositionAuthority6441.closedPositions().any {
                it.mint == mint && it.mode.equals(mode, true) &&
                    it.lastMutationMs >= entryTimeMs && it.remainingQtyRaw.signum() == 0
            }
        } catch (_: Throwable) { false }
        if (!finalized) try {
            PipelineHealthCollector.labelInc("SPECIALIST_CLOSE_AWAIT_CANONICAL_FINALITY_7858")
            ForensicLogger.lifecycle("SPECIALIST_CLOSE_AWAIT_CANONICAL_FINALITY_7858",
                "mint=$mint mode=$mode action=retain_inventory_and_exit_owner")
        } catch (_: Throwable) {}
        return finalized
    }
}
