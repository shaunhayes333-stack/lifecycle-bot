package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PoolLock8895
import org.junit.Assert.*
import org.junit.Test

class Aate9094ProofRecoveryTest {
    @Test fun sameMintBurstLeavesTimeForThePoolRead() {
        val mint = "burst-fixture"
        val start = 1_800_000_000_000L
        for (offset in listOf(0L, 900L, 1_000L, 3_000L, 2_000L, 29_999L)) {
            val check = BuyRouteSafety8522.recordPending(mint, start + offset)
            assertFalse(check.exhausted)
            assertEquals(listOf(start), check.next)
        }
        for (offset in listOf(30_000L, 60_000L, 60_001L))
            assertFalse(BuyRouteSafety8522.recordPending(mint, start + offset).exhausted)
        assertTrue(BuyRouteSafety8522.recordPending(mint, start + 90_000L).exhausted)
        assertFalse(BuyRouteSafety8522.recordPending("separate-fixture", start + 90_000L).exhausted)
        assertFalse(BuyRouteSafety8522.recordPending(mint, start + 300_000L).exhausted)
    }

    @Test fun cacheNotificationWithMissingProofKeepsTheSameTicketWaiting() {
        val cause = "SAFETY_PROOF_PENDING_DEFERRED_8270"
        val pending = TicketRetry8327.proofResumeRefusal(cause) {
            PreTradeHardGate.Verdict(false, "DEFER_SAFETY_PROOF", "LP_OWNERSHIP_PROOF_PENDING_8522")
        }
        assertEquals("PROOF_STILL_PENDING", pending)
        assertFalse(TicketRetry8327.refusalIsTerminal8330(pending!!))
        assertEquals(pending, TicketRetry8327.proofResumeRefusal(cause) { null })
        assertNull(TicketRetry8327.proofResumeRefusal(cause) { PreTradeHardGate.Verdict(true, "PROVEN") })
        assertEquals("SAFETY_BLOCKED", TicketRetry8327.proofResumeRefusal(cause) { PreTradeHardGate.Verdict(false, "UNSAFE") })
        assertNull(TicketRetry8327.proofResumeRefusal("MUTEX_BUSY_DEFERRED") { error("unrelated hold") })
    }

    @Test fun absentOrUndecodableAccountCannotPopulateTheUnknownVenueCache() {
        assertFalse(PoolLock8895.readableAccount("", byteArrayOf(1)))
        assertFalse(PoolLock8895.readableAccount("owner", null))
        assertFalse(PoolLock8895.readableAccount("owner", byteArrayOf()))
        assertTrue(PoolLock8895.readableAccount("owner", byteArrayOf(1)))
    }
}
