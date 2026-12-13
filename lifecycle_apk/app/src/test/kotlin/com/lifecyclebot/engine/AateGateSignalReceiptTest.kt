package com.lifecyclebot.engine

import com.lifecyclebot.engine.FinalDecisionGate as Gate
import org.junit.Assert.*
import org.junit.Test

class AateGateSignalReceiptTest {
    private val stamp = EntrySignalCredit.Stamp("Mint", "CORE", "LIVE", 7L, "SMART_MONEY_PUMP", "tape", "fixture", 100L)
    private val effective = Gate.GateCheck("crosstalk_size", true, "size changed", stamp)
    private fun decision() = Gate.FinalDecision(
        shouldTrade=true, mode=Gate.TradeMode.LIVE, approvalClass=Gate.ApprovalClass.LIVE,
        quality="A", confidence=80.0, edge=Gate.EdgeVerdict.STRONG, blockReason=null, blockLevel=null,
        sizeSol=0.01, tags=listOf("size_boosted_crosstalk"), mint="Mint", symbol="TEST", approvalReason="test",
        gateChecks=listOf(effective, Gate.GateCheck("other",true,null)), candidateVersion7835=7L,
        canonicalLane7835="CORE"
    )

    @Test fun onlyTheMatchingLiveWinnerCanCarryAReceipt() {
        val original=decision()
        assertEquals(stamp, original.crossTalkEntry)
        assertNull(original.copy(mint="MINT").crossTalkEntry)
        assertNull(original.copy(candidateVersion7835=8).crossTalkEntry)
        assertNull(original.copy(canonicalLane7835="CYCLIC").crossTalkEntry)
        assertNull(original.copy(mode=Gate.TradeMode.PAPER).crossTalkEntry)
        assertNull(original.copy(shouldTrade=false).crossTalkEntry)
    }

    @Test fun missingFailedAndUnrelatedChecksCannotTakeCredit() {
        val original=decision()
        assertNull(original.copy(gateChecks=emptyList()).crossTalkEntry)
        assertNull(original.copy(gateChecks=listOf(effective.copy(passed=false))).crossTalkEntry)
        assertNull(original.copy(gateChecks=listOf(effective.copy(name="other"))).crossTalkEntry)
        assertNull(original.copy(gateChecks=listOf(Gate.GateCheck("crosstalk_size",true,null))).crossTalkEntry)
    }
}
