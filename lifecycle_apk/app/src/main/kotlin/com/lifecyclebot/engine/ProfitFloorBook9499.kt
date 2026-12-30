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
        private var aboveSince = 0L
        private var testedLevel = Double.NaN

        /** Use distinct verified quote clocks. A higher target starts a new
         * observation. A dip or a gap loses only the unconfirmed increase.
         * Confirm strictly above the level so it cannot sell on its own arm. */
        fun confirm(atMs: Long, current: Double, level: Double) {
            if (!floor.isFinite() || !level.isFinite() || level <= floor || current <= level) {
                aboveSince = 0L
            } else if (aboveSince == 0L || level != testedLevel || atMs - at > QUOTE_MARK_FRESH_MS_9843) {
                aboveSince = atMs
                testedLevel = level
            } else if (atMs - aboveSince >= 10_000L) {
                floor = level
                aboveSince = 0L
            }
        }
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
                              candidate: Double, retryMs: Long, heldQuote: Boolean = false,
                              sustainedLevel: Double = Double.NaN): Long? {
        // R309: only a proven held sell quote keeps its own 20s clock; a venue mark keeps 5s.
        if (key.isBlank() || !(if (heldQuote) markFresh9843(at, now) else fresh(at, now)) || !current.isFinite() || !peak.isFinite() || current > peak) return null
        val w = windows.getOrPut(key) { Window() }
        if (at < w.at || (at == w.at && current != w.now)) return null
        if (at > w.at) {
            if (candidate.isFinite() && candidate > 0.0 && candidate < peak &&
                (!w.floor.isFinite() || candidate > w.floor)) w.floor = candidate
            w.confirm(at, current, if (heldQuote) sustainedLevel else Double.NaN)
            w.at = at
            w.now = current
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

    // A deliberate hold sent nothing. Re-evaluate on the next mark, preserving
    // the original crossing clock and the throttle for actual dispatches.
    @Synchronized fun held9879(key: String, trigger: Long, offered: Long) {
        val w = windows[key] ?: return
        if (w.trigger == trigger && w.lastOffer == offered) w.lastOffer = 0L
    }

    @Synchronized fun stillDue(key: String, trigger: Long, at: Long, now: Long, current: Double, heldQuote: Boolean = false): Boolean {
        val w = windows[key] ?: return false
        return trigger > 0L && w.trigger == trigger && (if (heldQuote) markFresh9843(at, now) else fresh(at, now)) && at >= w.at &&   // V5.0.9847 (R309)
            (at != w.at || current == w.now) && current.isFinite() && current <= w.floor
    }

    companion object {
        const val FAST_RETRY_MS_9724 = 400L
        const val FAST_RETRIES_9724 = 8
        fun fresh(at: Long, now: Long): Boolean = at > 0L && now - at in 0L..5_000L

        /**
         * V5.0.9847 §THE_FLOOR_READS_A_SELL_QUOTE_AS_FRESH_AS_THE_QUOTE_IS (R309) — owner, 29 Dec 02:44: "fix everything you find
         * along the way". The live floor waited on every poll (28 Dec 16:20 live report: 645 of 645 NO_VERIFIED_RETURN) while the
         * same verified net return passed the 30 s profit read on 356 of 368 reads (lockRead9398). Its mark is a held sell quote
         * stamped at the time it was ASKED (HeldExitQuote8189), and 8262 measured a Jupiter round trip at over 4 s, which is why a
         * held quote counts as an exit mark for [com.lifecyclebot.engine.truth.HeldExitQuote8189.QUOTE_FRESH_MS_8189]. The floor
         * alone kept 5 s, so a Jupiter-priced quote was too old for it on arrival. The floor, its bank and its re-check now take a
         * held quote while the quote itself is fresh. [fresh] keeps 5 s where it times the venue's own reserve reads.
         */
        fun markFresh9843(at: Long, now: Long): Boolean = at > 0L && now - at in 0L..QUOTE_MARK_FRESH_MS_9843

        /** The held quote's own freshness (HeldExitQuote8189.QUOTE_FRESH_MS_8189; Aate9847FloorQuoteFreshTest holds them equal). */
        const val QUOTE_MARK_FRESH_MS_9843 = 20_000L
    }
}
