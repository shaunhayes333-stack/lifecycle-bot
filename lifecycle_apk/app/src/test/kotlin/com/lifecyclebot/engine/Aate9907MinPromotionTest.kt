package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.Promotion9879
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9907 (R935) — 5.0.9902 report, 31 Dec 05:12 Brisbane: 6kB76i (+618 %) and 5cFEkJ (+349 %) were admitted and refused
 * SIZE_NO_EDGE_7877 at their first qualified price, while the lane's one exploration slot was taken. 5.0.9793 promoted a
 * coin the edge gate had just admitted on its own positive evidence; 9879 cut that out.
 */
class Aate9907MinPromotionTest {
    @Test fun anAdmittedCoinOnItsOwnEvidenceIsPromotedWithTheSlotTaken() {
        assertEquals(Promotion9879.CONTINUE, Promotion9879.review(false, 1, 2, true, false, { true }, { false }))
        assertEquals("no evidence of its own and no slot still refuses", Promotion9879.NO_EDGE,
            Promotion9879.review(false, 1, 2, true, false, { false }, { false }))
        assertEquals(Promotion9879.CONTINUE, Promotion9879.review(false, 3, 2, true, false, { false }, { false }))
    }

    @Test fun theSizerAsksTheKnownGoodTest() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/OrderSizeResolver6441.kt").readText()
        assertTrue(src.contains("{ AdmissionEdge8180.admittedNow8198(false, mint, laneName) || (!convictionCollapsed6909 && liveEdgeAllows9907(mint, laneName)) },"))
        val fn = src.substring(src.indexOf("private fun liveEdgeAllows9907("))
        // V5.0.9913: the coin's own run, not the edge gate's flag (set by lane cells, playbooks and tail-hunter cells)
        assertTrue(fn.contains("ChartDirection9607.runNow9840(ts, nowMs)"))
        assertTrue(fn.contains("AdmissionEdge8180.admittedNow8198(false, mint, laneName, nowMs)"))
        assertTrue("R251: no edge-gate read in the sizer", !src.contains("LiveEdgeGate7877."))
        assertTrue("no pooled lane or cohort record promotes", !fn.substring(0, fn.indexOf("catch")).contains("verdictFor"))
        // the minimum is still repriced on its own economics after the promotion
        assertTrue(src.contains("MinPromotion8188"))
    }
}
