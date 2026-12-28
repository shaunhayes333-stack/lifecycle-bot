package com.lifecyclebot.network

/** USDC and USDT spent on a token are entry funds. A stable sold back to SOL remains an exit. */
internal object FundingQuote {
    fun stableEntry(input: String, output: String, sol: String): Boolean =
        output != sol && !stable(output) && stable(input)

    private fun stable(mint: String) =
        mint == ChainLaunchFeed8179.USDC_8179 || mint == ChainLaunchFeed8179.USDT_8179

    fun entryBps(requested: Int): Int {
        require(requested >= 0)
        return requested.coerceAtMost(500)
    }

    /** Match the quoted and built minimum proceeds in raw output units, including values above 2^53. */
    fun withinLimit(output: Long, minimum: Long?, requested: Int): Boolean {
        if (minimum == null || minimum <= 0 || minimum > output || requested < 0) return false
        val bps = entryBps(requested)
        val loss = output / 10000 * bps + (output % 10000 * bps) / 10000
        return minimum >= output - loss
    }
}
