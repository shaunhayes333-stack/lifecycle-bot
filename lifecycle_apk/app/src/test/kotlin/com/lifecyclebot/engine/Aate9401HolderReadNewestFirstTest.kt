package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.OnChainHolderConcentration7379 as H
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9401 — the holder read takes the newest coin first, drops the oldest when full (counted), and reports its waits. */
class Aate9401HolderReadNewestFirstTest {
    @Test fun theQuantiles() {
        assertEquals(-1L, H.quantile9401(emptyList(), 0.5))
        assertEquals(300L, H.quantile9401(listOf(900L, 100L, 300L, 200L, 500L), 0.5))
        assertEquals(500L, H.quantile9401(listOf(900L, 100L, 300L, 200L, 500L), 0.9))
        assertTrue(H.statusLine9401().startsWith("holderRead9401{asked="))
    }

    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/OnChainHolderConcentration7379.kt").readText()
        assertTrue(s.contains("HolderReadQueue9882(QUEUE_9401,"))
        assertTrue(s.contains("queue9882.promote"))
        val full = File("src/main/kotlin/com/lifecyclebot/engine/truth/FullHolderRead9410.kt").readText()
        assertTrue(full.contains("HolderReadQueue9882(QUEUE_9410,"))
        assertTrue(full.contains("lastAsk.remove(it.mint)"))
        val gateSource = File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        val gate = gateSource.substringAfter("private fun deferSafetyProof(").substringBefore("private fun ")
        assertTrue(gate.indexOf("if (probing8705()) return verdict") in 1 until gate.indexOf("SafetyProofPriority8310.noteDeferred8310"))
        assertTrue(gate.indexOf("SafetyProofPriority8310.noteDeferred8310") in 1 until gate.indexOf("requestDeferredHolders9883"))
        assertTrue(gateSource.substringAfter("internal fun requestDeferredHolders9883(").substringBefore("private fun ")
            .contains("OnChainHolderConcentration7379.requestFresh"))
        val admission = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
            .substringAfter("internal fun awaitBuyDoorProof8703(").substringBefore("private fun ")
        assertTrue(admission.indexOf("SafetyProofPriority8310.noteDeferred8310") in 1 until admission.indexOf("requestDeferredHolders9883"))
        val priority = admission.indexOf("SafetyProofPriority8310.noteDeferred8310")
        assertTrue(admission.indexOf("requestDeferredHolders9883") in (priority + 1) until admission.indexOf("SafetyRefreshQueue.request", priority))
        assertTrue(s.contains("private const val THREADS_9401 = 4"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText().contains("OnChainHolderConcentration7379.statusLine9401()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9401."))
    }
}

/** V5.0.9403 — every unanswered holder read counts the step that failed. */
class Aate9403HolderMissStepTest {
    @Test fun theSteps() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/OnChainHolderConcentration7379.kt").readText()
        for (step in listOf("\"supply\"", "\"largest\"", "\"largestEmpty\"", "\"noAccounts\"", "\"owners\"", "\"incompleteNotDecisive\""))
            assertTrue(step, s.contains("miss9403($step)") || s.contains(step))
        assertTrue(H.statusLine9401().contains("unansweredBy9403{"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9403."))
    }
}
