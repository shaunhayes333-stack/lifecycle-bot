package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CoinGrades9286
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9322 — the three source faults that kept 9321 red: the device report's store identity, and FDG's pinned return text. */
class Aate9322ReleaseGateRepairTest {
    private fun main(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theStoreIdentityClosesItsOwnBracketAsTheDeviceCheckReadsIt() {
        // the device restart check's own pattern, read from the script that enforces it (never copied here)
        val py = File("../../ci/runtime_device_checks_8418.py").readText()
        val pattern = Regex("pattern = r\"([^\"]+)\"").find(py)!!.groupValues[1]
        assertEquals("""coinGradeStore\[identity=([0-9a-f]{32})\]""", pattern)
        val src = main("engine/truth/CoinGrades9286.kt")
        val template = Regex("internal fun storeStatus\\(\\) = \"([^\\n]+)\"\\n").find(src)!!.groupValues[1]
        val rendered = template.replace("\$storeIdentity9320", "0dd60f95b5cb6dcad22a423f2f8ba687")
        assertTrue("a loaded identity satisfies the device pattern: $rendered", Regex(pattern).containsMatchIn(rendered))
        assertTrue("the queue counters are still published", template.contains("\${queue.status()}"))
        // an unloaded store's identity is not 32 hex, so it still cannot pass the device check
        assertTrue(!Regex(pattern).containsMatchIn(template.replace("\$storeIdentity9320", "NOT_LOADED")))
        assertTrue(CoinGrades9286.storeStatus().startsWith("coinGradeStore[identity="))
        assertTrue(CoinGrades9286.storeStatus().contains("] gradeQueue9320{pending="))
    }

    @Test fun the9321HelpersSitOutsideFdgsPinnedReturnText() {
        val fdg = main("engine/FinalDecisionGate.kt")
        val resolve = fdg.indexOf("    private fun resolveExecutableSize7835(")
        val envelope = fdg.indexOf("    internal fun buildAateEnvelope9321(")
        val symbolic = fdg.indexOf("fun recordCandidateSymbolicVerdict9321(")
        assertTrue("both helpers exist once", envelope > 0 && symbolic > 0 &&
            fdg.split("fun buildAateEnvelope9321(").size == 2 && fdg.split("fun recordCandidateSymbolicVerdict9321(").size == 2)
        assertTrue("below the size resolver, so evaluate()'s return block is followed directly by it", envelope > resolve && symbolic > resolve)
        assertTrue("evaluate() still calls both at their original sites",
            fdg.substring(0, resolve).contains("buildAateEnvelope9321(") && fdg.substring(0, resolve).contains("recordCandidateSymbolicVerdict9321("))
    }
}
