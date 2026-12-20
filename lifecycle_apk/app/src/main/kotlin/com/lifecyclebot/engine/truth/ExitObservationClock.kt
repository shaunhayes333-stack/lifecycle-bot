package com.lifecyclebot.engine.truth

/** Time boundaries for observations, never for orders. Never derive a close mark from a later tick. */
internal object ExitObservationClock {
    fun entryAt(closedAt: Long, heldMs: Long, canonicalOpen: Long? = null): Long? = when {
        closedAt <= 0L || heldMs < 0L || heldMs >= closedAt -> null
        // SellFinalizationCoordinator and CanonicalPaperTerminalBridge compute this
        // interval from the sealed entry timestamp and this exact settlement.
        heldMs > 0L -> closedAt - heldMs
        else -> canonicalOpen?.takeIf { it in 1L until closedAt }
    }

    fun entryFor(env: CanonicalFinalizedTradeBus6464.Envelope): Long? {
        if (env.positionId.isBlank() || env.mint.isBlank() || !env.terminal) return null
        if (env.holdingTimeMs != 0L) return entryAt(env.atMs, env.holdingTimeMs)
        // No snapshot interval. Only the exact closed canonical lot can supply an opening.
        val row = CanonicalPositionAuthority6441.getPosition(env.positionId) ?: return null
        if (row.positionId != env.positionId || row.mint != env.mint || !row.mode.equals(env.mode, true) ||
            row.lifecycle != CanonicalPositionAuthority6441.Lifecycle.CLOSED || row.remainingQtyRaw.signum() != 0) return null
        return entryAt(env.atMs, 0L, row.openedAtMs)
    }

    fun price(px: Double, at: Long, from: Long, through: Long, now: Long, maxAge: Long): Double? =
        px.takeIf { it.isFinite() && it > 0.0 && from > 0L && at in from..through && through <= now &&
            now - at in 0L..maxAge }
}
