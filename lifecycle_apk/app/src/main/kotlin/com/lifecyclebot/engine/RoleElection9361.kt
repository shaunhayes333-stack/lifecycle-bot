package com.lifecyclebot.engine

import com.lifecyclebot.engine.ToolkitSignalSheet.DeskHypothesis

/** Only the per-election buffer is mutable. Never sort the sheet or pool voters across mints. */
internal object RoleElection9361 {
    inline fun rank(
        roles: Collection<DeskHypothesis>,
        eligible: (DeskHypothesis) -> Boolean,
        crossinline score: (DeskHypothesis) -> Double,
    ): List<DeskHypothesis> {
        val ranked = ArrayList<DeskHypothesis>(roles.size)
        for (role in roles) {
            if (eligible(role) && role.lane.uppercase() != "CORE") ranked.add(role)
        }
        // Stable sort preserves the sheet's encounter order on ties, including the fallback lane.
        ranked.sortByDescending { score(it) }
        return ranked
    }

    fun hasTwoVoters(ranked: List<DeskHypothesis>): Boolean {
        var first: String? = null
        for (i in ranked.indices) {
            val role = ranked[i]
            if (role.conviction >= 45.0) {
                val lane = role.lane.uppercase()
                if (first == null) first = lane else if (lane != first) return true
            }
        }
        return false
    }
}
