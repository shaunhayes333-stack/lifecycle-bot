package com.lifecyclebot.engine

import com.lifecyclebot.data.CandidateDecision
import com.lifecyclebot.engine.truth.CandidateAdmission8136

/**
 * V5.0.9727 — a lane that has qualified a coin asks the coin's OWN admission before a generic WAIT may drop it.
 *
 * 5.0.9724, live: 1,855 lane buys were dropped because the LANE was on a losing streak (DEFENSIVE_WAIT_SHADOW_ONLY_6487) and
 * 1,705 more became dust probes that never trade, because the generic scorer read WAIT. None of them reached the final gate,
 * whose rule (8203) is that a coin's own specific ADMIT supersedes a generic WAIT. That rule is now asked here as well.
 * It grants no order: every check of the final gate still runs. A hard block, a SELL, or a measured present condition
 * (dead tape, distribution, sellers in control) still stands.
 */
internal object OwnAdmissionFirst9727 {
    // A producer may emit a WAIT over its original SELL or attach a stale
    // generic label to a current negative. Check both signals before normalising.
    fun opposingSignal(base: CandidateDecision): String? {
        val reason = base.blockReason.trim()
        fun stop(s: String) = s.equals("SELL", true) || s.equals("HARD_NO_BUY", true)
        if (stop(base.signal) || stop(base.finalSignal) || reason.startsWith("HARD", true) ||
            reason.startsWith("Signal is SELL,", true) || reason.startsWith("Signal is HARD_NO_BUY,", true) ||
            reason.contains("EMERGENCY_BRAKE", true)) return reason.ifBlank { "OPPOSING_SIGNAL_9885" }
        if (reason.startsWith("Edge veto:", true) &&
            EdgeOptimizer.legacyVetoClass8207(reason.substringAfter(':').trim()) == EdgeOptimizer.LegacyVetoClass8207.CURRENT_NEGATIVE)
            return reason
        return null
    }

    fun supersedesWait9727(base: CandidateDecision, admission: CandidateAdmission8136.Decision8136?): Boolean {
        if (admission == null || !admission.admitted || !admission.specific || admission.basis.isBlank()) return false
        if (opposingSignal(base) != null) return false
        val block = base.blockReason.trim()
        if (block.startsWith("HARD", true)) return false
        if (base.edgeVeto || block.startsWith("Edge veto", true)) {
            if (EdgeOptimizer.legacyVetoClass8207(block.substringAfter(":", "").trim()) != EdgeOptimizer.LegacyVetoClass8207.GENERIC_PRIOR) return false
        }
        return true
    }
}
