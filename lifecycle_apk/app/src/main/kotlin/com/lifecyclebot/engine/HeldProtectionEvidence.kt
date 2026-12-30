package com.lifecyclebot.engine

/** Observations only. A diagnostic entry never latches a sale, opens a lease or asserts a fill. */
internal class HeldProtectionEvidence(private val capacity: Int = 256) {
    private class Comparison(val mint: String) {
        var checkedAt = 0L
        var age = 0L
        var mark = 0.0
        var lossMark = 0.0
        var stop = 0.0
        var catastrophe = 0.0
        var trail = 0.0
        var take = 0.0
    }
    private val last = object : LinkedHashMap<String, Comparison>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Comparison>?) = size > capacity
    }

    @Synchronized fun compared(id: String, mint: String, now: Long, age: Long, price: Double, lossPrice: Double,
                               stop: Double, catastrophe: Double, trail: Double, take: Double) {
        if (id.isBlank() || mint.isBlank() || now <= age || age !in 0L..60_000L ||
            !price.isFinite() || price <= 0.0 || !lossPrice.isFinite() || lossPrice <= 0.0) return
        fun armed(level: Double) = level.isFinite() && level > 0.0
        if (!armed(stop) && !armed(catastrophe) && !armed(trail) && !armed(take)) return
        val v = last.getOrPut(id) { Comparison(mint) }
        if (v.mint != mint || now < v.checkedAt) return
        v.checkedAt = now
        v.age = age
        v.mark = price
        v.lossMark = lossPrice
        v.stop = stop
        v.catastrophe = catastrophe
        v.trail = trail
        v.take = take
    }

    /** The last ordinary price stop actually compared on this exact lot.
     * No matched fresh observation is unknown, not the lane's advertised default.
     * The percentage is a price return, NOT the after-cost liquidation return. */
    @Synchronized fun comparedStopPct9883(id: String, mint: String, opened: Long, entry: Double, now: Long): Double? {
        if (!entry.isFinite() || entry <= 0.0 || opened <= 0L) return null
        val v = last[id]?.takeIf {
            it.mint == mint && it.checkedAt in opened..now && now - it.checkedAt in 0L..60_000L &&
                it.age + now - it.checkedAt <= 60_000L
        } ?: return null
        if (!v.stop.isFinite() || v.stop <= 0.0 || v.stop >= entry) return null
        return 100.0 * (v.stop / entry - 1.0)
    }

    @Synchronized fun report(id: String, mint: String, opened: Long, now: Long): String {
        val v = last[id]?.takeIf { it.mint == mint && opened > 0L && it.checkedAt in opened..now }
            ?: return "NO_MATCHED_COMPARISON"
        return "COMPARED(atMs=${v.checkedAt} elapsedMs=${now - v.checkedAt} inputAgeMs=${v.age} " +
            "mark=${v.mark} lossMark=${v.lossMark} stop=${v.stop} catastrophe=${v.catastrophe} " +
            "trail=${v.trail} take=${v.take})"
    }

    companion object {
        val checks = HeldProtectionEvidence()
        val marks = ExitAudit9497.Events(48)

        /** The general estimate window is wider than the profit-floor window. Only the latter
         * controls whether the held worker must try for a newer exact-quantity answer. */
        fun reserveSufficient(exactLive: Boolean, observed: Long, now: Long) =
            !exactLive || ProfitFloorBook9499.fresh(observed, now)
    }
}
