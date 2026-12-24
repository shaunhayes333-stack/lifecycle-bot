package com.lifecyclebot.engine

/**
 * Storage for the existing sliding and runner floors. One key per mint, lot,
 * entry, generation and verified unit-cost epoch. Polling a cached quote
 * cannot advance the floor or count as a second correction.
 */
internal class ProfitFloorBook9499(private val capacity: Int = 2_000) {
    private class Window {
        var at = 0L
        var now = Double.NaN
        var floor = Double.NaN
        var trigger = 0L
        var lastOffer = 0L
        var unsent9724 = 0
    }
    private val windows = object : LinkedHashMap<String, Window>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Window>?) = size > capacity
    }

    @Synchronized fun saved(key: String): Double? = windows[key]?.floor?.takeIf { it.isFinite() }
    @Synchronized fun seen(key: String, at: Long): Boolean = (windows[key]?.at ?: 0L) >= at

    /** Restore only a level, never a trigger or an offer timestamp. Call after fresh exact-lot validation. */
    @Synchronized fun restoreLevel9565(key: String, floor: Double) {
        if (key.isBlank() || !floor.isFinite() || floor <= 0.0) return
        val w = windows.getOrPut(key) { Window() }
        if (!w.floor.isFinite() || floor > w.floor) w.floor = floor
    }

    /** Returns the triggering quote clock only when this floor should offer its exit. */
    @Synchronized fun observe(key: String, at: Long, now: Long, current: Double, peak: Double,
                              candidate: Double, retryMs: Long): Long? {
        if (key.isBlank() || !fresh(at, now) || !current.isFinite() || !peak.isFinite() || current > peak) return null
        val w = windows.getOrPut(key) { Window() }
        if (at < w.at || (at == w.at && current != w.now)) return null
        if (at > w.at) {
            w.at = at
            w.now = current
            if (candidate.isFinite() && candidate > 0.0 && candidate < peak &&
                (!w.floor.isFinite() || candidate > w.floor)) w.floor = candidate
            if (!w.floor.isFinite() || current > w.floor) {
                w.trigger = 0L
                w.lastOffer = 0L
                w.unsent9724 = 0
                return null
            }
            if (w.trigger == 0L) w.trigger = at
        }
        if (w.trigger == 0L || (w.lastOffer > 0L && now - w.lastOffer < retryMs)) return null
        w.lastOffer = now
        return w.trigger
    }

    /**
     * V5.0.9724 — the offer made for [trigger] was refused before anything was signed (another sale of the same coin held
     * the sell lock). The crossing still stands, so the next offer may go [FAST_RETRY_MS_9724] after [now] instead of
     * waiting out the whole retry gap. The first [FAST_RETRIES_9724] refusals of one crossing only; then the normal gap.
     */
    @Synchronized fun unsent9724(key: String, trigger: Long, now: Long, retryMs: Long): Boolean {
        val w = windows[key] ?: return false
        if (trigger <= 0L || w.trigger != trigger || w.lastOffer <= 0L || w.unsent9724 >= FAST_RETRIES_9724) return false
        w.unsent9724++
        w.lastOffer = minOf(w.lastOffer, now - retryMs + FAST_RETRY_MS_9724).coerceAtLeast(1L)
        return true
    }

    @Synchronized fun stillDue(key: String, trigger: Long, at: Long, now: Long, current: Double): Boolean {
        val w = windows[key] ?: return false
        return trigger > 0L && w.trigger == trigger && fresh(at, now) && at >= w.at &&
            (at != w.at || current == w.now) && current.isFinite() && current <= w.floor
    }

    companion object {
        const val FAST_RETRY_MS_9724 = 400L
        const val FAST_RETRIES_9724 = 8
        fun fresh(at: Long, now: Long): Boolean = at > 0L && now - at in 0L..5_000L
    }
}
