package com.lifecyclebot.engine

/** A setup and pattern as the candidate was seen at entry, followed by its position's settled cash. */
internal object SettledChart9099 {
    private val name = Regex("[A-Za-z0-9_-]{1,80}")
    private fun known(s: String) = name.matches(s) && s.uppercase() !in setOf("UNKNOWN","NONE","SNAPSHOT_PENDING","UNCLASSIFIED")
    fun key(setup: String, pattern: String): String =
        if (known(setup) && known(pattern)) "${setup.uppercase()}|${pattern.uppercase()}" else ""

    data class Position(val mint: String, val position: String, val netSol: Double)
    data class Evidence(val byMint: Map<String,Double>) {
        val supported get() = byMint.size >= 2
        val profitable get() = byMint.values.count { it > 0.0 } >= 2 && byMint.values.sum() > 0.0
    }
    fun evaluate(rows: Sequence<Position>): Evidence {
        val cash = linkedMapOf<String,Double>()
        val seen = HashSet<String>()
        for (r in rows) {
            if (r.mint.isBlank() || r.position.isBlank() || !r.netSol.isFinite() || !seen.add(r.position)) continue
            cash[r.mint] = (cash[r.mint] ?: 0.0) + r.netSol
        }
        return Evidence(cash)
    }
}
