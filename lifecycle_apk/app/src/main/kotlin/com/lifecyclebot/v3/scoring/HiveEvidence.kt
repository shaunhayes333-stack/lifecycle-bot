package com.lifecyclebot.v3.scoring

/** Keep peer reports and pooled estimates separate from the current mint's own measurements. */
object HiveEvidence {
    data class Observation(val mint: String, val at: Long, val capUsd: Double?, val buyersPct: Double?,
                           val peerId: Long?, val peerAt: Long?)
    data class Report(val mint: String, val author: String, val at: Long, val until: Long, val label: String) {
        val direction get() = when (label) {
            "MEGA_WINNER", "HOT_TOKEN", "BUY", "STRONG_BUY", "EXECUTE" -> 1
            "AVOID", "SELL", "STRONG_SELL", "REJECT" -> -1
            else -> 0
        }
    }

    fun current(at: Long, until: Long, now: Long) = at > 0 && at <= now && now < until

    /** Latest report per author and mint. Equal-time contradictions abstain in either input order. */
    fun distinct(rows: List<Report>, now: Long, self: String?): Map<String, List<Report>> {
        val chosen = HashMap<Pair<String, String>, Report>()
        for (r in rows) {
            if (r.mint.isBlank() || r.author.isBlank() || r.author == self || !current(r.at, r.until, now)) continue
            val key = r.mint to r.author
            val prior = chosen[key]
            if (prior == null || r.at > prior.at) chosen[key] = r
            else if (r.at == prior.at) chosen[key] = r.copy(until = minOf(prior.until, r.until),
                label = if (prior.label == r.label) r.label else if (prior.direction == r.direction)
                    when (r.direction) { 1 -> "BUY"; -1 -> "SELL"; else -> "UNKNOWN" } else "DISSENT")
        }
        return chosen.values.groupBy { it.mint }
    }

    /** The network table carries no verified live order, position or proceeds.
     * Only explicitly identified paper observations can enter paper research.
     * A lane name, ack count or unverified LIVE string cannot supply proof. */
    fun paperObservation(mode: String, paperOnly: Boolean, leveraged: Boolean,
                         runtimePaper: Boolean, reportId: Long, at: Long, until: Long, now: Long) =
        mode == "PAPER" && paperOnly && runtimePaper && !leveraged &&
            reportId > 0 && current(at, until, now)

    private val pooled = setOf("HIVE_DEV_MEAN", "TOKEN_WIN_PATTERN_WR", "TRADING_MEMORY_PATTERN_WR",
        "HISTORICAL_CHART_CONF", "HISTORICAL_CHART_EXP_GAIN",
        "FRL_CELL_MEAN", "FRL_CELL_WINRATE", "FRL_CELL_RUNNER_RATE", "FRL_CELL_PROOF_TIER",
        "EXPERT_CELL_LIFT", "LANE_TRUST", "SCORE_EXPECTANCY", "LOSING_PATTERN_MEAN",
        "LOSING_PATTERN_LOSS_RATE", "PATTERN_GOLDEN_GOOSE", "HARVARD_APPROVAL_NUDGE",
        "HARVARD_ACCURACY_COMMITTEE", "HARVARD_SHARPE_COMMITTEE", "HARVARD_BULL_EXPECTANCY",
        "HARVARD_LANE_EXPECTANCY", "TRUSTNET_COMMITTEE", "BOOTSTRAP_COMMITTEE")
    fun researchOnly(family: String, id: String) =
        (family == "COLLECTIVE" && id != "COLLECTIVE_BLACKLIST") || id in pooled
}
