package com.lifecyclebot.engine.truth

/** Observation clocks for modeled exits. These are never wallet-fill or realized-profit receipts. */
internal object PathCompletion9308 {
    const val BASIS = "OBSERVED_COMPLETION_9308_V1"
    // Same one-minute witness tolerance as these replays' existing entry-price window.
    const val HORIZON_WITNESS_MS = 60_000L

    fun ordered(points: List<Pair<Long, Double>>): Boolean {
        var previous = Long.MIN_VALUE
        for ((at, _) in points) {
            if (at < previous) return false
            previous = at
        }
        return true
    }

    /** The later observation proves the boundary was reached; its future price is not borrowed. */
    fun witnessedHorizon(quoteMs: Long, boundaryMs: Long, deadlineMs: Long): Boolean =
        quoteMs <= deadlineMs && boundaryMs >= deadlineMs &&
            deadlineMs - quoteMs in 0L..HORIZON_WITNESS_MS &&
            boundaryMs - deadlineMs in 0L..HORIZON_WITNESS_MS

    /** Retained pre-repair modeled labels stay readable, but cannot silently enter the corrected learner. */
    fun acceptsLaneExit(row: org.json.JSONObject, exit: org.json.JSONObject, holdMs: Long): Boolean {
        if (exit.optString("pathBasis9308") != BASIS) return false
        val at = row.optLong("t", -1L)
        val entry = exit.optLong("entryMs9308", -1L)
        val end = exit.optLong("deadlineMs9308", -1L)
        val quote = exit.optLong("quoteMs9308", -1L)
        val witness = exit.optLong("witnessMs9308", -1L)
        if (at < 0L || entry < at || entry - at > 60_000L || holdMs <= 0L ||
            entry > Long.MAX_VALUE - holdMs || end != entry + holdMs || quote < entry || witness < quote) return false
        return when (exit.optString("kind")) {
            "TIME" -> witnessedHorizon(quote, witness, end)
            "SL", "TRAIL", "DEAD", "TP" -> quote == witness && quote <= end
            else -> false
        }
    }
}
