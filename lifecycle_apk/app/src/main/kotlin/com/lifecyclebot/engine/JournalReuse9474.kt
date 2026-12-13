package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade

/** Called only while the existing validation build lock is held. One preceding raw frame at most.
 * A revision never inherits totals. Reuse only the exact same accepted paper input with unchanged
 * mutable PnL. On an equity change repeat the full paper inspection against the current
 * ceiling. Copies, exclusions and all live proof states still take the full path. */
internal class JournalReuse9474 {
    private var previous = emptyList<Trade>()
    private var accepted = BooleanArray(0)
    private var pct = LongArray(0)
    private var ceiling = 0L
    @Volatile var reused = 0
        private set

    @Volatile var rechecked9498 = 0
        private set

    fun validate(rows: List<Trade>, limit: Double?, check: (Trade) -> Trade?): List<Trade> {
        val out = ArrayList<Trade>(rows.size)
        val valid = BooleanArray(rows.size)
        val bits = LongArray(rows.size)
        val eligible = limit != null && limit.isFinite() && limit > 0.0
        val same = eligible && limit?.toRawBits() == ceiling
        // A bounded FIFO can advance at either end. This offset is only a lookup hint.
        val offset = if (eligible && rows.isNotEmpty()) previous.indexOfFirst { it === rows[0] }.coerceAtLeast(0) else 0
        var hits = 0
        var reinspected = 0
        for (i in rows.indices.reversed()) {
            val row = rows[i]
            val j = i + offset
            val before = row.pnlPct.toRawBits()
            // inspect8397 is the only rule that reads this ceiling. Check it again even
            // after a tiny change. A new rejection must still emit the normal quarantine.
            val candidate = eligible && j < previous.size && accepted[j] && row === previous[j] && before == pct[j]
            val current = candidate && (same || PaperLearningSanity.inspect8397(row, limit).ok)
            val result = if (current && row.pnlPct.toRawBits() == before) {
                if (!same) reinspected++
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
        rechecked9498 = reinspected
        return out
    }
}
