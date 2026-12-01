package com.lifecyclebot.engine

/** A newer observation can date a frozen price only when it observed that same asset and value. */
internal object ObservedPriceIdentity8871 {
    data class Observation(val assetId: String, val priceUsd: Double, val observedAtMs: Long)

    /**
     * V5.0.9159 — the furthest after the clock an observation keeps its time in [observedAtLiveRead9159]: equal to
     * PriceAge8549.AHEAD_MAX_MS_9019 (pinned by Aate9159), held here because this file compiles standalone in the Cortex
     * JVM regressions (ci/cortex-jvm/run.sh), which do not carry PriceAge8549.
     */
    const val AHEAD_MAX_MS_9159 = 60_000L

    fun observedAt(input: Observation, inputAtMs: Long, corroboration: Observation? = null): Long {
        if (input.assetId.isBlank() || !input.priceUsd.isFinite() || input.priceUsd <= 0.0) return 0L
        val ownAt = input.observedAtMs.takeIf { it > 0L && it <= inputAtMs } ?: 0L
        val matchingAt = corroboration?.takeIf {
            it.assetId == input.assetId && it.priceUsd == input.priceUsd &&
                it.observedAtMs > 0L && it.observedAtMs <= inputAtMs
        }?.observedAtMs ?: 0L
        return maxOf(ownAt, matchingAt)
    }

    /**
     * V5.0.9159 §A_PRICE_READ_AFTER_THE_CLOCK_IS_DATED — owner, 1 Dec 21:17: "its meant to chain ping on stale price to
     * validate". It does: 1 Dec 20:57 (5.0.9157) chainPrice8963 wrote 20,675 chain prices and woke 3,655 stale coins. But the
     * admission builds its candidate from the coin's price as it reads it NOW (ts.lastPrice), judged against the clock its
     * cycle read up to ~7 s earlier, and [observedAt] (a frozen-snapshot rule: "an observation after inputAtMs cannot enter
     * this read") dropped every price observed after that clock to 0 = age unknown = PRICE_STALE. decisionPriceAge8549:
     * every olderOrUnknown decision was unknown (MOONSHOT 262/262, EXPRESS 249/249, SHITCOIN 147/147, CORE 125/125) and
     * seenAfterClock9019 = 0 of 10,413 — 9019's own rule ("seen after the clock was read = 0 s old") never got the time.
     * DATA_INCOMPLETE_DEFER wait{PRICE_STALE=196}; evidenceWait8948 expired{PRICE_STALE=56}; pocket9125 DEFER_DATA 5 of 21.
     *
     * For a read that USES the live price (not a frozen snapshot), the same identity rule holds, and an observation stamped up
     * to [com.lifecyclebot.engine.truth.PriceAge8549.AHEAD_MAX_MS_9019] after the clock keeps its time, so
     * PriceAge8549.ageCounted9019 dates it 0 ms and counts it. Further ahead, unstamped, or another asset / value: unchanged.
     * [observedAt] (the Cortex frozen reads) is unchanged.
     */
    fun observedAtLiveRead9159(input: Observation, inputAtMs: Long, corroboration: Observation? = null): Long {
        if (input.assetId.isBlank() || !input.priceUsd.isFinite() || input.priceUsd <= 0.0) return 0L
        val limit = inputAtMs + AHEAD_MAX_MS_9159
        val ownAt = input.observedAtMs.takeIf { it > 0L && it <= limit } ?: 0L
        val matchingAt = corroboration?.takeIf {
            it.assetId == input.assetId && it.priceUsd == input.priceUsd &&
                it.observedAtMs > 0L && it.observedAtMs <= limit
        }?.observedAtMs ?: 0L
        return maxOf(ownAt, matchingAt)
    }
}
