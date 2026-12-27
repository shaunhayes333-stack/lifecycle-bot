package com.lifecyclebot.perps

/** Match the price accepted for P&L to its own observation clock before publishing it. */
internal object CryptoExitMark9774 {
    fun select(
        raw: Double, observedAtMs: Long, nowMs: Long, effective: Double,
        executable: Pair<Double, Long>? = null, repaired: Pair<Double, Long>? = null,
    ): Pair<Double, Long>? {
        fun fresh(at: Long, ttl: Long) = at > 0L && at <= nowMs && nowMs - at <= ttl
        if (!raw.isFinite() || raw <= 0.0 || !fresh(observedAtMs, 60_000L) ||
            !effective.isFinite() || effective <= 0.0) return null
        if (effective == raw) return raw to observedAtMs
        // The cache may have rotated since inspect(). Never borrow the rejected observation's
        // timestamp or the time a replacement was written into the cache.
        return executable?.takeIf { it.first == effective && fresh(it.second, 60_000L) }
            ?: repaired?.takeIf { it.first == effective && fresh(it.second, 30_000L) }
    }
}
