package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.OpportunityRotation8098
import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9262 — a rotation victim forfeits +4.99 points on average (3,155 true paths) and the successor pays 3 % again: a held
 * position is sold only for a successor whose measured lower bound clears both (today a live runner-hunter pick).
 */
class Aate9262RotationPaysTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun onlyAMeasuredBetterTradePaysForTheSale() {
        val r = OpportunityRotation8098
        assertFalse("an unmeasured successor", r.rotationPays9262(Double.NaN))
        assertFalse("an average lane pick (+2 %)", r.rotationPays9262(2.0))
        assertFalse("forfeit + cost is the bar", r.rotationPays9262(7.99))
        assertTrue("the runner hunter's walk-forward lower bound", r.rotationPays9262(RunnerHunter9230.SHIPPED_MEAN_9230 - 2.0 * 2.85))
    }

    @Test fun theDemandNamesItsSuccessor() {
        val r = OpportunityRotation8098
        val now = System.currentTimeMillis() + 72_000_000L
        assertNull(r.successorOf9262("SUCC9262_LANE", now))
        r.noteCapitalDemand8262("SUCC9262", now)
        assertEquals("SUCC9262", r.successorOf9262(r.BOOK_8103, now + 1_000L))
        assertNull("expired after its TTL", r.successorOf9262(r.BOOK_8103, now + 91_000L))
    }

    @Test fun wired() {
        val ex = src("engine/Executor.kt")
        val rot = ex.substringAfter("private fun opportunityRotation8098(").substringBefore("val all8098: List<TokenState>")
        assertTrue(rot.contains("val succ9262 = com.lifecyclebot.engine.truth.OpportunityRotation8098.successorOf9262(lane, now) ?: return false"))
        assertTrue(rot.contains("if (!com.lifecyclebot.engine.truth.OpportunityRotation8098.rotationPays9262(lower9262)) {"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 367. A rotation pays only for a measured better trade (9262)"))
    }
}
