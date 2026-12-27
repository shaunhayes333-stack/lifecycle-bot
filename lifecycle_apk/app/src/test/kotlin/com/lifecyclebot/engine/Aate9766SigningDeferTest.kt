package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** V5.0.9766 — an approved buy whose safety proof is still on its way at signing is held for its retry, not ended. */
class Aate9766SigningDeferTest {
    private val proof = "SAFETY_PROOF_PENDING_DEFERRED_8270"

    /** The reason exactly as the ticket ending builds it from the stop the signing step wrote. */
    private fun ending(stop: String) = TicketCause8330.refine8330("LIVE_BUY_NOT_OPENED_7948", stop, mintHeld = false, ticketLive = true)

    @Test fun aProofPendingAtSigningIsHeldLikeOneAtThePreTradeCheck() {
        assertEquals(proof, TicketRetry8327.transientCause8327(ending("LIVE_BUY_DEFERRED:$proof")))
        assertEquals(proof, TicketRetry8327.transientCause8327(ending(proof)))
    }

    @Test fun theHeldTicketIsNotEndedAndItsProofWakesIt() {
        val id = "signing-defer-9766"
        try {
            assertNull("held: no terminal", TicketRetry8327.retryOrTerminal8327("MOONSHOT", id, ending("LIVE_BUY_DEFERRED:$proof")))
            assertEquals(true, TicketRetry8327.triggerMatches8330(proof, TicketRetry8327.TRIGGER_PROOF_8330))
        } finally { TicketRetry8327.onTerminal8327(id) }
    }

    @Test fun everyOtherStopStillEndsTheTicket() {
        for (stop in listOf("LIVE_BUY_DEFERRED:DEFERRED_DATA_SAFETY_PROOF_8270", "LIVE_BUY_DEFERRED:STARTUP_EXIT_ONLY_LATCH",
            "LIVE_BUY_ABORTED:$proof", "LIVE_BUY_REFUSED:$proof", "LIVE_BUY_DEFERRED", "LIVE_BUY_DEFERRED:")) {
            assertNull(stop, TicketRetry8327.transientCause8327(ending(stop)))
            assertEquals(ending(stop), TicketRetry8327.retryOrTerminal8327("MOONSHOT", "ends-9766", ending(stop)))
        }
    }
}
