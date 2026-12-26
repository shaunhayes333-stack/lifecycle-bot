package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.SetupAuthority8535

/** Entry attribution only. Do not ask a later chart which signal admitted this lot. */
internal object EntrySetupCredit {
    fun live(ticket: ExecutableOpenGate.ExecutionIntent?, attempt: String, mint: String, lane: String): String {
        val proof = ticket?.admissionProof ?: return "NONE"
        if (attempt.isBlank() || ticket.attemptId != attempt || !ticket.fdgAllowed ||
            mint.isBlank() || lane.isBlank() || ticket.mode != "LIVE" || proof.mode != ticket.mode ||
            ticket.mint != mint || proof.mint != mint || ticket.canonicalLane != lane || proof.lane != lane ||
            ticket.candidateVersion <= 0L || proof.candidateVersion != ticket.candidateVersion ||
            proof.atMs <= 0L || proof.atMs > ticket.createdAt) return "NONE"
        val setup = proof.chosenSetup?.trim() ?: return "NONE"
        if (!SetupAuthority8535.namedEvent(setup) || setup.equals("ALLOW", true) ||
            setup.any { it == ';' || it == '=' || it.isISOControl() }) return "NONE"
        return setup
    }
}
