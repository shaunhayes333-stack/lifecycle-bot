package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class Aate9865PaperVersionWiringTest {
    @Test fun paperCanonicalMirrorCarriesTheExactSealedCandidateInBothCalls() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val paper = src.substringAfter("val entryLane6485 =").substringBefore("rollbackPaperEntry6485(\"CANONICAL_OPEN_REJECTED\")")
        val attempt = paper.substringAfter("mirrorBuyAttempt(").substringBefore("mirrorBuyFill(")
        val fill = paper.substringAfter("mirrorBuyFill(")
        val exact = "candidateVersion7863 = sealedPaperIntent9545.candidateVersion"
        assertTrue("paper attempt must carry the frozen version", attempt.contains(exact))
        assertTrue("paper fill must carry the frozen version", fill.contains(exact))
    }
}
