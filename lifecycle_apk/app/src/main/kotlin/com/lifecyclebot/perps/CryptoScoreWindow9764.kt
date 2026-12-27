package com.lifecyclebot.perps

/**
 * Exact rolling order statistic for one input stream. The trader owns synchronization,
 * warm-up and floor policy. Scores and confidence use independent instances.
 */
internal class CryptoScoreWindow9764 {
    private val entries = IntArray(400)
    private val counts = IntArray(101)
    private var outsideRange = 0
    private var next = 0
    var size = 0
        private set

    fun addLast(value: Int) {
        if (size == entries.size) {
            val oldest = entries[next]
            if (oldest in counts.indices) counts[oldest]-- else outsideRange--
        } else {
            size++
        }
        entries[next] = value
        if (++next == entries.size) next = 0
        if (value in counts.indices) counts[value]++ else outsideRange++
    }

    fun p90(): Int {
        check(size > 0)
        val rank = ((size - 1) * 0.90).toInt()
        // Preserve arbitrary Int inputs exactly if a future caller widens the score range.
        if (outsideRange != 0) {
            val sorted = entries.copyOf(size)
            sorted.sort()
            return sorted[rank]
        }
        var remaining = rank
        for (value in counts.indices) {
            remaining -= counts[value]
            if (remaining < 0) return value
        }
        error("Score window counts disagree with its size")
    }
}
