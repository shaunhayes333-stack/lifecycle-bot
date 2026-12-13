package com.lifecyclebot.engine

/** Bounded diagnostics only. The original guard supplies its real result. No caller reads this to trade. */
internal class CyclicGateEvidence(private val limit: Int = 48) {
    private data class Key(val mint: String, val live: Boolean, val role: String, val generation: Long)
    private data class Read(val at: Long, val priceAt: Long, val evidence: String, val action: String)
    private val observations = LinkedHashMap<Key, Read>()

    init { require(limit > 0) }

    fun action(evidence: String, allowed: Boolean): String = when {
        allowed -> "continue_lane_checks"
        evidence == "CONFIRMED_FALSE" -> "hard_reject"
        evidence == "PROVIDER_UNAVAILABLE" -> "blocked_missing_provider"
        else -> "blocked_unverified"
    }

    @Synchronized fun record(mint: String, live: Boolean, role: String, generation: Long, at: Long,
                             priceAt: Long, evidence: String, allowed: Boolean): String {
        val result = action(evidence, allowed)
        if (mint.isBlank() || mint.length > 128 || at <= 0L || mint.any { it.isWhitespace() }) return result
        val key = Key(mint, live, role, generation)
        if ((observations[key]?.at ?: 0L) > at) return result
        observations.remove(key)
        if (observations.size >= limit) observations.remove(observations.keys.first())
        observations[key] = Read(at, priceAt, evidence, result)
        return result
    }

    @Synchronized fun report(generation: Long): String = buildString {
        append("cyclicSellability recent per mint and role, generation=").append(generation)
        for ((key, read) in observations) {
            if (key.generation != generation) continue
            append("\n  mint=").append(key.mint).append(" mode=").append(if (key.live) "LIVE" else "PAPER")
            append(" role=").append(key.role).append(" at=").append(read.at).append(" priceAt=").append(read.priceAt)
            append(" evidence=").append(read.evidence).append(" action=").append(read.action)
        }
    }

    companion object { val recent = CyclicGateEvidence() }
}
