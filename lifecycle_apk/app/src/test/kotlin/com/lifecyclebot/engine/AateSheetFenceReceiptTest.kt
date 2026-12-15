package com.lifecyclebot.engine

import com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent
import com.lifecyclebot.engine.truth.AdmissionEdge8180 as Proof
import com.lifecyclebot.engine.truth.CandidateAdmission8136 as Candidate
import com.lifecyclebot.engine.truth.ExecTrace9087 as Trace
import com.lifecyclebot.engine.truth.SheetFence8323 as Sheet
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AateSheetFenceReceiptTest {
    private val mint = "sheet-receipt-mint"
    private val lane = "EXPRESS"
    private val t = 1_800_000_000_000L

    @After fun clear() {
        Trace.resetForTest9087()
        Proof.resetForTests8180()
    }

    private fun ticket(v: Long, at: Long, sig: String, read: Sheet.Read?): ExecutionIntent {
        val decision = Candidate.Decision8136(Candidate.Terminal8136.ADMIT, "TEST", true, "FINAL_SETUP",
            18.0, emptyList(), costPct = 4.0, costSizeSol = .05, sheetFence8323 = read)
        Proof.note8180("LIVE", mint, lane, v, decision, at - 20)
        val proof = Proof.proof8198("LIVE", mint, lane, v, at)
        return ExecutionIntent(attemptId = sig, candidateId = "$mint:$v", candidateVersion = v,
            mint = mint, mode = "LIVE", canonicalLane = lane, fdgVerdict = "BUY", fdgAllowed = true,
            authorityVersion = v, resolvedSize = .05, createdAt = at, symbol = "SHEET",
            executableMarkPriceUsd6613 = .00002, executableMarkTimestampMs6613 = at - 10,
            admissionProof = proof)
    }

    private fun start(intent: ExecutionIntent) {
        Trace.buyStart9087(mint, "SHEET", lane, .00002, intent.createdAt, intent.createdAt + 30, intent.createdAt, intent9311 = intent)
    }

    private fun settle(intent: ExecutionIntent, signature: String, quote: Double, at: Long): Trace.Leg9087 {
        Trace.noteSealedBuyQuote9190(intent, quote, .00002, at)
        Trace.onTx9087(mint, "BUY", "SUBMIT_ATTEMPTED", "JUPITER", at + 1, signature, intent.attemptId)
        Trace.onTx9087(mint, "BUY", "CONFIRMED", "JUPITER", at + 2, signature, intent.attemptId)
        return requireNotNull(Trace.journalLeg9278(mint, "BUY", signature))
    }

    @Test fun matchedFillKeepsItsOwnAdmissionSheetFenceAndComparatorAfterRestart() {
        Trace.resetForTest9087()
        val older = ticket(7L, t, "attempt-A", Sheet.read("EARLIER_SETUP", Sheet.Use.AVOID_PIVOT))
        start(older)
        val newer = ticket(8L, t + 100, "attempt-B", Sheet.read("FINAL_SETUP", Sheet.Use.CHECKED_NEUTRAL))
        start(newer)

        val a = settle(older, "sig-A", .000021, t + 200)
        val b = settle(newer, "sig-B", .000024, t + 300)
        assertEquals(listOf("EARLIER_SETUP", "AVOID_PIVOT"), Trace.sheetFenceColumns8323(a))
        assertEquals(listOf("FINAL_SETUP", "CHECKED_NEUTRAL"), Trace.sheetFenceColumns8323(b))
        assertEquals(.000021, a.quote9190, 0.0)
        assertEquals(.000024, b.quote9190, 0.0)
        assertEquals(b.quote9190, Trace.readLeg9311(JSONObject(b.json())).quote9190, 0.0)
        assertEquals(Trace.sheetFenceColumns8323(a), Trace.sheetFenceColumns8323(Trace.readLeg9311(JSONObject(a.json()))))
        assertNull(Trace.journalLeg9278(mint, "BUY", "another-signature"))
        assertNull(Trace.journalLeg9278("another-mint", "BUY", "sig-A"))
        val tampered = JSONObject(a.json()).put("confirmedSignature9278", "unknown-send")
        assertEquals(listOf("", ""), Trace.sheetFenceColumns8323(Trace.readLeg9311(tampered)))
        val unknown = JSONObject(a.json()).also { it.remove("sheetFence8323") }
        assertEquals(listOf("", ""), Trace.sheetFenceColumns8323(Trace.readLeg9311(unknown)))
    }

    @Test fun proofFromDifferentVersionAndSuccessfulAdmissionWithoutConsultStayBlank() {
        Trace.resetForTest9087()
        val valid = ticket(12L, t, "d", Sheet.read("FINAL_SETUP", Sheet.Use.AVOID_ADVISORY))
        val mismatched = valid.copy(candidateVersion = 13L)
        start(mismatched)
        assertEquals(listOf("", ""), Trace.sheetFenceColumns8323(settle(mismatched, "wrong", .000024, t + 300)))
        val unread = ticket(14L, t + 400, "no-read", null)
        start(unread)
        assertEquals(listOf("", ""), Trace.sheetFenceColumns8323(settle(unread, "no-read", .000025, t + 700)))
    }
}
