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

    const val UNIT = "SOL_PER_TOKEN"
    const val MAX_GAP_REJECT_MS = 120_000L
    const val MIN_PRINTS_FOR_RESTAMP = 10

    /** A delta is only comparable when it is SOL per token, has a tape, and no silent stretch above two minutes. */
    fun acceptsDelta(tapeState: String, denomination: String, maxGapMs: Long): Boolean =
        tapeState != "NO_TAPE" && denomination == UNIT && maxGapMs in 0L..MAX_GAP_REJECT_MS

    /** USD marks are divided by the SOL/USD rate; an unknown/non-positive rate or unit leaves no usable mark. */
    fun toSolPerToken(points: List<Pair<Long, Double>>, denomination: String, solUsd: Double): List<Pair<Long, Double>>? = when (denomination) {
        UNIT -> points
        "USD_PER_TOKEN" -> points.map { it.first to EconomicUnitInvariant7061.usdToSol(it.second, solUsd) }.takeIf { m -> m.all { it.second.isFinite() } }
        else -> null
    }

    /**
     * Chain times that collapsed to one millisecond (maxGap 0) on a launch-hour row of >= 10 prints may be replaced by the
     * phone's own receipt times from CURVE_TAPE / PUMP_PORTAL_WS, only when they pair one-to-one, stay ordered and vary.
     */
    fun restampFromReceipts(prints: List<Pair<Long, Double>>, receiptMs: List<Long>): List<Pair<Long, Double>>? {
        if (prints.size < MIN_PRINTS_FOR_RESTAMP || receiptMs.size != prints.size) return null
        if (prints.map { it.first }.distinct().size != 1) return null
        if (receiptMs.any { it <= 0L } || receiptMs.zipWithNext().any { (a, b) -> b < a } || receiptMs.distinct().size < 2) return null
        return prints.indices.map { receiptMs[it] to prints[it].second }
    }
}
