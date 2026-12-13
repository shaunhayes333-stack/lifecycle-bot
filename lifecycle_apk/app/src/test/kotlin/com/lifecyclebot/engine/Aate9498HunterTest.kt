package com.lifecyclebot.engine

import com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent
import com.lifecyclebot.engine.truth.ExecTrace9087 as X
import com.lifecyclebot.engine.truth.HunterTrace9498 as H
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9498HunterTest {
    private val mint = "specific-full-mint"
    private val t = 1800000000000L
    private val ticket = ExecutionIntent(attemptId = "attempt1", candidateId = "candidate", candidateVersion = 17L,
        mint = mint, mode = "LIVE", canonicalLane = "MOONSHOT", fdgVerdict = "ALLOW", fdgAllowed = true,
        authorityVersion = 17L, resolvedSize = .0517, createdAt = t, symbol = "REF")
    private val read = H.Read(mint, t - 22L, "STRONG", 56.0, 11000.0, "MCAP_SUB_25K,DEV_SELLING")

    @Before fun start() { X.resetForTest9087() }
    @After fun clean() { X.resetForTest9087() }

    private fun call(intent: ExecutionIntent?) = X.buyStart9087(mint, "REF", "MOONSHOT", 1.0,
        t + 100L, t + 120L, ticketAtMs9114 = t, intent9311 = intent)
    private fun finish(): X.Leg9087 {
        X.onTx9087(mint, "BUY", "SUBMIT_ATTEMPTED", "JUPITER", t + 300L, "signed")
        X.onTx9087(mint, "BUY", "CONFIRMED", "JUPITER", t + 900L, "signed")
        return requireNotNull(X.journalLeg9278(mint, "BUY", "signed"))
    }

    @Test fun bindExactAttemptIncludingPenaltiesAndPreserveAcrossRestart() {
        H.stage(ticket, ticket.attemptId, read)
        call(ticket)
        call(ticket)
        val leg = finish()
        assertEquals(read, leg.hunter9498)
        assertEquals(read, X.readLeg9311(JSONObject(leg.json())).hunter9498)
        assertNull(X.readLeg9311(JSONObject(leg.json()).put("mint", "other")).hunter9498)
        assertNull(X.readLeg9311(JSONObject(leg.json()).put("confirmedSignature9278", "other")).hunter9498)
        assertNull(X.readLeg9311(JSONObject(leg.json()).put("candidateVersion9311", 19L)).hunter9498)
        assertNull(H.take(ticket))
    }

    @Test fun sameMillisecondDifferentAttemptStartsANewLeg() {
        H.stage(ticket, ticket.attemptId, read)
        call(ticket)
        val next = ticket.copy(attemptId = "attempt2")
        call(next)
        val leg = finish()
        assertEquals(next.attemptId, leg.attemptId9311)
        assertNull(leg.hunter9498)
    }

    @Test fun unboundRetryMustNotInheritSignals() {
        H.stage(ticket, ticket.attemptId, read)
        call(ticket)
        call(null)
        assertNull(finish().hunter9498)
    }

    @Test fun missingOrInexactReferencesNeverTrainByProxy() {
        for (other in listOf(ticket.copy(canonicalLane = "CORE"), ticket.copy(mode = "PAPER"),
            ticket.copy(fdgAllowed = false), ticket.copy(candidateVersion = 0L), ticket.copy(mint = "other"),
            ticket.copy(attemptId = ""), ticket.copy(createdAt = read.scoredMs - 1))) {
            H.stage(other, other.attemptId, read)
            assertNull(H.take(other))
        }
        H.stage(ticket, "foreign", read)
        H.stage(ticket, ticket.attemptId, null)
        H.stage(ticket, ticket.attemptId, read.copy(signals = ""))
        assertNull(H.take(ticket))
        H.stage(ticket, ticket.attemptId, read)
        assertNull(H.take(ticket.copy(candidateVersion = 18L)))
        assertNull(H.take(ticket.copy(createdAt = t + 1)))
        H.stage(ticket, ticket.attemptId, read.copy(score = 57.0))
        H.stage(ticket, ticket.attemptId, read)
        assertNull(H.take(ticket))
    }

    @Test fun evictionLeavesAGapAndNeverUsesTheNearestMintRead() {
        repeat(65) {
            val k = ticket.copy(attemptId = "k$it")
            H.stage(k, k.attemptId, read)
        }
        assertNull(H.take(ticket.copy(attemptId = "k0")))
        assertEquals(read, H.take(ticket.copy(attemptId = "k1")))
    }
}
