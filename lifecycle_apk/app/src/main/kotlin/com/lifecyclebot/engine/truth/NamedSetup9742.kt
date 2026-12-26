package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.cortex.SetupAuthority8535
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Candidate8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136

/**
 * V5.0.9742 §NO_SETUP_NO_BUY (R229) — owner, 26 Dec 2026 17:51: "the no set up bullshit needs to be fixed now!". The field manual
 * asks every trade to name a setup before it takes risk. The admission had that check, but the launch door and the early desk
 * admit before it runs. This asks once more, of every LIVE admission whatever door made it: a named setup must have fired on this
 * coin or have been named by its own lane; a coin whose stage reads NO_SETUP needs one that fired or that the lane named. It
 * reads this coin only, never a setup's record, and it names nothing itself.
 */
object NamedSetup9742 {
    const val REASON_9742 = "LIVE_NO_NAMED_SETUP_9742"

    private fun named(s: String?): Boolean = SetupAuthority8535.namedEvent(s) && !s!!.trim().equals("ALLOW", true)

    /** Pure: has this LIVE candidate no named setup? [chosen] is the setup its admission rests on. */
    internal fun missing(c: Candidate8136, chosen: String?): Boolean {
        if (!c.live) return false
        val own = c.firedSetups8528.any(::named) || named(c.nativeSetup8213)
        return if (c.stage.equals("NO_SETUP", true)) !own else !own && !named(chosen) && !named(c.selectedSetup)
    }

    fun require(c: Candidate8136, d: Decision8136): Decision8136 {
        if (!d.admitted || !missing(c, d.chosenSetup)) return d
        try { PipelineHealthCollector.labelInc("${REASON_9742}_${c.lane.uppercase()}") } catch (_: Throwable) {}
        return d.copy(terminal = Terminal8136.REFUSE, reason = REASON_9742, specific = true,
            trace = d.trace + "namedSetup9742=none stage=${c.stage} wouldAdmit=${d.reason}",
            nativePhaseWitness8528 = false, strategyClockWitness8535 = false)
    }
}
