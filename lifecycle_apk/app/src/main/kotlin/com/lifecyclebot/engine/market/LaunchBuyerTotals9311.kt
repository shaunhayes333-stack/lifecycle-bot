package com.lifecyclebot.engine.market

/** The same descending top-three sum without sorting/copying the launch's whole wallet book. */
internal object LaunchBuyerTotals9311 {
    data class Read(val largest: Double, val topThree: Double)

    fun read(amounts: Collection<Double>): Read {
        var first = 0.0
        var second = 0.0
        var third = 0.0
        var count = 0
        for (amount in amounts) {
            // compareTo retains the legacy Double sort's total ordering, including ties,
            // signed zero and nonfinite values. No new validity/safety policy is introduced.
            if (count == 0 || amount.compareTo(first) > 0) {
                third = second
                second = first
                first = amount
            } else if (count == 1 || amount.compareTo(second) > 0) {
                third = second
                second = amount
            } else if (count == 2 || amount.compareTo(third) > 0) {
                third = amount
            }
            count++
        }
        // Preserve Iterable<Double>.sum's original descending addition order exactly.
        var total = 0.0
        if (count > 0) total += first
        if (count > 1) total += second
        if (count > 2) total += third
        return Read(if (count > 0) first else 0.0, total)
    }
}
