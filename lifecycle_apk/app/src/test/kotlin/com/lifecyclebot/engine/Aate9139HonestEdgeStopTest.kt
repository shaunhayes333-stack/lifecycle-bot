package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardLabelRecipe9043
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9139 — a meme stop-out is learned at what the path really filled it at, not at exactly -(stop + cost). */
class Aate9139HonestEdgeStopTest {
    @Test fun a_gap_through_the_stop_is_learned_as_the_gap() {
        // CZK6hER6: 15 % stop, path gapped to -69 % (live -70.7 %); learned -17.8 before this build.
        assertEquals(-69.0, ForwardLabelRecipe9043.stoppedAt9139(15.0, -69.0), 1e-9)
        assertEquals("a fill above the stop never grades better than the stop", -15.0, ForwardLabelRecipe9043.stoppedAt9139(15.0, -12.0), 1e-9)
        assertEquals("no recorded path keeps -stop", -15.0, ForwardLabelRecipe9043.stoppedAt9139(15.0, Double.NaN), 1e-9)
        assertEquals(-100.0, ForwardLabelRecipe9043.stoppedAt9139(15.0, -140.0), 1e-9)
    }

    @Test fun the_edge_target_carries_the_fill() {
        val gap = ForwardReturnLabeler7731.edgeTarget8915("EXPRESS", -80.0, -85.0, 2.0, 3.0, -83.0) { -84.0 }
        assertEquals(-87.0, gap, 1e-9)
        val noPath = ForwardReturnLabeler7731.edgeTarget8915("EXPRESS", -80.0, -85.0, 2.0, 3.0, -83.0)
        assertTrue("without a recorded path the old grading stands", noPath > gap)
        val l = File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(l.contains("o.labelRecipe9043) { stop -> edgeStopFill9139(o, stop) }"))
        assertTrue(l.contains("gapStops9139="))
    }
}
