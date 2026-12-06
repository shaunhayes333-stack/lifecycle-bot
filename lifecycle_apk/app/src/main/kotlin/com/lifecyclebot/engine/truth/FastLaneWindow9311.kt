package com.lifecyclebot.engine.truth

/** Scheduling time for an existing event, never new admission evidence or a renewed fire. */
internal object FastLaneWindow9311 {
    private const val ORDINARY_WINDOW_MS = 5_000L
    private const val ORDINARY_FIRST_WAIT_MS = 3_000L

    /** Invalid/future/expired original clocks have no remaining window. */
    fun remainingMs(atMs: Long, nowMs: Long, windowMs: Long): Long =
        if (atMs > 0L && windowMs > 0L && nowMs >= atMs && nowMs - atMs < windowMs)
            windowMs - (nowMs - atMs) else 0L

    /** null means ordinary event; zero means a named fire has already expired or no longer matches. */
    fun deadlineNs(nowNs: Long, originalRemainingMs: Long?): Long =
        nowNs + (originalRemainingMs ?: ORDINARY_WINDOW_MS).coerceIn(0L, 120_000L) * 1_000_000L

    fun firstDeadlineNs(nowNs: Long, deadlineNs: Long, hasOriginalWindow: Boolean): Long =
        if (hasOriginalWindow) deadlineNs else minOf(deadlineNs, nowNs + ORDINARY_FIRST_WAIT_MS * 1_000_000L)
}
