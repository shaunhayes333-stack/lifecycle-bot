package com.lifecyclebot.engine.truth

/** A necessary (not sufficient) condition for an unfinished horizon to change its book.
 * A mark may be rejected by the original proof/price checks, but it is never skipped
 * when its source timestamp could qualify or its window may expire.
 */
internal object LabelHorizonWork9866 {
    inline fun needed(
        horizons: List<Long>, done: Set<Long>, decisionAt: Long,
        sourceAt: Long, nowMs: Long, maxHorizon: Long = Long.MAX_VALUE,
        grace: (Long) -> Long
    ): Boolean {
        val sourceAge = sourceAt - decisionAt
        for (i in horizons.indices) {
            val h = horizons[i]
            if (h > maxHorizon || h in done) continue
            // The trajectory book explicitly books malformed decision times as unavailable.
            // Let the original book handle any unusual restored clocks.
            if (decisionAt <= 0L || h <= 0L) return true
            val end = h + grace(h)
            if ((sourceAge >= h && sourceAge <= end) || nowMs > decisionAt + end) return true
        }
        return false
    }
}
