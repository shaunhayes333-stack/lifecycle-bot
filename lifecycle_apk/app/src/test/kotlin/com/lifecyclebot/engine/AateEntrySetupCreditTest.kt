package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionEdge8180
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AateEntrySetupCreditTest {
    private val proof = AdmissionEdge8180.Proof8198("LIVE", "A", "MOONSHOT", 7L,
        "NATIVE_QUALIFIED_8259:PEAK_RECLAIM_8383", "PEAK_RECLAIM_8383", 90L)
    private val ticket = ExecutableOpenGate.ExecutionIntent("1:a", "candidate", 7L, "A", "LIVE",
        "MOONSHOT", "ALLOW", true, 1L, 0.01, 100L, "X", admissionProof = proof)

    @Test fun creditIsBoundToTheAdmittingTicket() {
        fun credit(t: ExecutableOpenGate.ExecutionIntent?) = EntrySetupCredit.live(t, "1:a", "A", "MOONSHOT")
        assertEquals("PEAK_RECLAIM_8383", credit(ticket))
        assertEquals("NONE", credit(null))
        for (bad in listOf(ticket.copy(attemptId="1:b"), ticket.copy(mint="B"), ticket.copy(mode="PAPER"),
            ticket.copy(canonicalLane="CORE"), ticket.copy(candidateVersion=8L), ticket.copy(fdgAllowed=false),
            ticket.copy(admissionProof=null), ticket.copy(createdAt=89L))) assertEquals("NONE", credit(bad))
        for (bad in listOf(proof.copy(mint="B"), proof.copy(lane="EXPRESS"), proof.copy(mode="PAPER"),
            proof.copy(atMs=0L), proof.copy(candidateVersion=8L))) assertEquals("NONE", credit(ticket.copy(admissionProof=bad)))
        for (s in listOf(null, "UNKNOWN", "NO_SETUP", "ALLOW", "A;setup7427=B", "A=B", "A\nB", "")) {
            assertEquals("NONE", credit(ticket.copy(admissionProof=proof.copy(chosenSetup=s))))
        }
    }

    @Test fun bookingNeverReselectsTheLiveRewardKeyFromTheLaterChart() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val snap = s.substringAfter("private fun buildTradePolicySnapshot(").substringBefore("private fun policyField6568")
        assertTrue(snap.contains("EntrySetupCredit.live(liveTicket, liveAttempt, ts.mint, safeLane)"))
        assertTrue(snap.contains("setup7427=\$creditSetup"))
        assertTrue(snap.contains("else laneSetup8080"))
        assertTrue(s.substringAfter("val livePolicySnapshot = buildTradePolicySnapshot(")
            .substringBefore("ts.lastPolicySnapshot").contains("liveTicket = sealedIntent7835, liveAttempt = attemptId"))
    }
}
