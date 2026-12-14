package com.lifecyclebot.v3.scoring

/**
 * The approval scorer reads every record's current count and expectancy. Only the
 * immutable signature text is compared without rebuilding a list for each record.
 * No vote, outcome, record or selected pattern is retained between calls.
 */
internal object ApprovalPatternMatch9507 {
    fun <T : Any> select9507(
        signature: String,
        patterns: Map<String, T>,
        count: (T) -> Int,
        expectancy: (T) -> Double,
    ): Pair<T, String>? {
        val exact = patterns[signature]?.takeIf { count(it) >= 5 }
        if (exact != null) return exact to signature

        // The old set's encounter order and cardinality, including empty parts.
        val bullish = signature.split("+").distinct()
        var best: T? = null
        var bestSig = ""
        var bestParts = 0
        for ((sig, record) in patterns) {
            if (count(record) < 5) continue
            val parts = subsetParts9507(sig, bullish)
            if (parts == 0) continue
            val better = best == null || parts > bestParts ||
                (parts == bestParts && expectancy(record) > (best?.let(expectancy) ?: -1e9))
            if (better) { best = record; bestSig = sig; bestParts = parts }
        }
        return best?.let { it to bestSig }
    }

    /** Literal String.split("+") membership/count semantics without per-pattern substrings. */
    internal fun subsetParts9507(signature: String, bullish: List<String>): Int {
        var start = 0
        var parts = 0
        while (true) {
            val plus = signature.indexOf('+', start)
            val end = if (plus < 0) signature.length else plus
            if (++parts > bullish.size) return 0
            val length = end - start
            var found = false
            var i = 0
            while (i < bullish.size) {
                val name = bullish[i++]
                if (name.length == length && signature.regionMatches(start, name, 0, length)) {
                    found = true
                    break
                }
            }
            if (!found) return 0
            if (plus < 0) return parts
            start = end + 1
        }
    }
}
