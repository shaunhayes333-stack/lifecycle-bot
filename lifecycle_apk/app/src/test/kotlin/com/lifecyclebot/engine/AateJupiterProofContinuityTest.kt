package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AateJupiterProofContinuityTest {
    private val seal = 1_800_000_000_000L
    private val ticket = ExecutableOpenGate.ExecutionIntent(
        "attempt", "candidate", 7L, "asset", "LIVE", "MOONSHOT", "BUY", true, 1L, 0.04, seal, "TEST",
        finalDecision6613 = ExecutableOpenGate.CanonicalFinalDecision6613.BUY, fdgDecisionId6613 = "decision",
        expiresAtMs6613 = seal + 45_000L, executableMarkTimestampMs6613 = seal - 2_800L,
    )

    @Test fun proofCannotRenewTheDecisionOrCountAYoungerPriceAsANewDecision() {
        val approved = ticket.copy(executableMarkTimestampMs6613 = seal + 500L)
        val start = seal + 29_850L
        assertNull(DecisionWindow9145.timeRefusal9562(seal, start))
        var reads = 0
        fun review(now: Long) = EntryContinuity8418.afterSellProofRefusal("asset", approved, approved, now) { since, at ->
            assertEquals(seal + 500L, since)
            assertEquals(now, at)
            reads++
            null
        }
        assertNull(review(seal + 30_000L))
        assertEquals(EntryContinuity8418.PREFIX + DecisionWindow9145.LATE_9145, review(start + 200L))
        assertEquals(EntryContinuity8418.PREFIX + DecisionWindow9145.LATE_9145, review(seal - 1L))
        assertEquals(1, reads)
    }

    @Test fun lateInBandOrderStillPassesButAnInterveningReversalKeepsItsOwnReason() {
        // Observed in-band check at 12,119 ms. The additional proof interval here is a controlled input.
        assertNull(DecisionWindow9145.refusal9145(seal, seal + 12_119L, 5.385, 5.305))
        val proofAt = seal + 12_319L
        for (reason in listOf(null, "CHART_NOT_GREEN_9607_RED", "ENTRY_ZONE_BUYER_EVIDENCE_UNAVAILABLE")) {
            var read = false
            val refusal = EntryContinuity8418.afterSellProofRefusal("asset", ticket, ticket.copy(), proofAt) { since, at ->
                assertEquals(seal, since)
                assertEquals(proofAt, at)
                read = true
                reason
            }
            assertTrue(read)
            assertEquals(reason, refusal)
        }
    }

    @Test fun missingForeignOrResealedAuthorityCannotBeBorrowed() {
        fun review(mint: String, current: ExecutableOpenGate.ExecutionIntent?) =
            EntryContinuity8418.afterSellProofRefusal(mint, ticket, current, seal + 500L) { _, _ ->
                error("changed authority cannot reach the stage read")
            }
        val prefix = EntryContinuity8418.PREFIX
        assertEquals(prefix + "APPROVAL_GONE", review("asset", null))
        assertEquals(prefix + "MINT", review("other", ticket))
        for (other in listOf(ticket.copy(createdAt = seal + 1), ticket.copy(candidateVersion = 8L),
                ticket.copy(resolvedSize = 0.02), ticket.copy(attemptId = "other"), ticket.copy(fdgAllowed = false))) {
            assertEquals(prefix + "STRATEGY", review("asset", other))
        }
    }

    @Test fun firstLiveLabelOnOtherwiseIdenticalTicketRemainsValid() {
        fun check(current: ExecutableOpenGate.ExecutionIntent) =
            EntryContinuity8418.afterSellProofRefusal("asset", ticket, current, seal + 500L) { _, _ -> null }
        val bound = ticket.copy(approvalClass7525 = "LIVE")
        assertNull(check(bound))
        for (other in listOf(bound.copy(resolvedSize = 0.02), bound.copy(createdAt = seal + 1),
                bound.copy(approvalClass7525 = "BLOCKED"), bound.copy(approvalClass7525 = "PAPER_BENCHMARK"))) {
            assertEquals(EntryContinuity8418.PREFIX + "STRATEGY", check(other))
        }
    }

    @Test fun theProofEndsBeforeTheNewReadAndEverySigningSideEffect() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val send = source.substringAfter("private fun buySend8085(").substringBefore("\n    }\n")
        val guard = send.indexOf("recheck()?.let")
        assertTrue(send.indexOf("requireSellable8736(") in 0 until guard)
        assertTrue(send.indexOf("SELL_PROOF_DONE_9604") in 0 until guard)
        assertTrue(send.indexOf("if (submission8397 != null)") in 0 until guard)
        assertTrue(send.indexOf("DispatchRefused9043(it)", guard) in guard until send.indexOf("SignedTxLedger8085.intend("))
        assertTrue(guard < send.indexOf("BuySubmissionReceipt8397.observe8397("))
        assertTrue(guard < send.indexOf("wallet.signSendAndConfirm("))
        assertTrue(source.contains("EntryContinuity8418.afterSellProofRefusal(ts, sealedIntent7835)"))
    }
}
