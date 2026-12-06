package com.lifecyclebot.engine.truth

/** Keeps a lane's managed-exit book separate from a declared endpoint research horizon. */
internal object LanePocketBasis9308 {
    fun requiresManagedExit(lane: String, horizonMs: Long, laneHoldMs: Long?): Boolean =
        !lane.startsWith("CRYPTO_") && horizonMs == 3_600_000L && laneHoldMs != null && laneHoldMs in 1L..horizonMs

    fun outcome(
        lane: String,
        horizonMs: Long,
        laneHoldMs: Long?,
        endpointNet: Double,
        witnessedManagedNet: Double?,
    ): Double? {
        if (requiresManagedExit(lane, horizonMs, laneHoldMs))
            return witnessedManagedNet?.takeIf { it.isFinite() }
        return endpointNet.takeIf { it.isFinite() }
    }
}
