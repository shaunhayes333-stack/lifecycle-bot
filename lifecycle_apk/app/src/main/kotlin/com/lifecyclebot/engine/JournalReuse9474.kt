package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade

/** Called only while the existing validation build lock is held. One preceding raw frame at most.
 * A revision never inherits totals. Reuse only the exact same accepted paper input with unchanged
 * mutable PnL and validation ceiling. Copies, exclusions and all live proof states are rechecked. */
internal class JournalReuse9474 {
    private var previous = emptyList<Trade>()
    private var accepted = BooleanArray(0)
    private var pct = LongArray(0)
    private var ceiling = 0L
    @Volatile var reused = 0
        private set

    fun validate(rows: List<Trade>, limit: Double?, check: (Trade) -> Trade?): List<Trade> {
        val out = ArrayList<Trade>(rows.size)
        val valid = BooleanArray(rows.size)
        val bits = LongArray(rows.size)
        val eligible = limit != null && limit.isFinite() && limit > 0.0
        val same = eligible && limit?.toRawBits() == ceiling
        // A bounded FIFO can advance at either end. This offset is only a lookup hint.
        val offset = if (same && rows.isNotEmpty()) previous.indexOfFirst { it === rows[0] }.coerceAtLeast(0) else 0
        var hits = 0
        for (i in rows.indices.reversed()) {
            val row = rows[i]
            val j = i + offset
            val before = row.pnlPct.toRawBits()
            val result = if (same && j < previous.size && accepted[j] && row === previous[j] && before == pct[j]) {
                hits++
                row
            } else check(row)
            if (result != null) out.add(result)
            if (eligible && result === row && row.mode.equals("paper", true) && row.pnlPct.toRawBits() == before) {
                valid[i] = true
                bits[i] = before
            }
        }
        previous = rows
        accepted = valid
        pct = bits
        ceiling = limit?.toRawBits() ?: 0L
        reused = hits
        return out
    }
}
