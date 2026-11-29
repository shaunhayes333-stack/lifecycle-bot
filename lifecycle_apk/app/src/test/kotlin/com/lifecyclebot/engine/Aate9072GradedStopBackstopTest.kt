package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchSniper8748
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9072 — a position held on an entry's graded stop (launch rule 8949, catch head 9069, launch age 9073) keeps
 * backstops no tighter than that stop; every other position keeps RegressionRestore8298's lines.
 */
class Aate9072GradedStopBackstopTest {
    private val d = ExitDoctrine8169

    @Test fun theBackstopsSitAtOrUnderTheGradedStop() {
        assertEquals("not held on a graded stop: unchanged", 9.0, d.gradedBackstop9072(9.0, null, fresh = true), 0.0)
        assertEquals(15.0, d.gradedBackstop9072(15.0, Double.NaN, fresh = false), 0.0)
        assertEquals("the fresh-meme floor sits at the graded stop", 25.0, d.gradedBackstop9072(9.0, 25.0, fresh = true), 0.0)
        assertEquals("the hard floor at the stop plus the margin", 30.0, d.gradedBackstop9072(15.0, 25.0, fresh = false), 0.0)
        assertEquals("never wider than the hard-floor maximum", 30.0, d.gradedBackstop9072(15.0, 30.0, fresh = false), 0.0)
        assertEquals(30.0, d.gradedBackstop9072(9.0, 35.0, fresh = true), 0.0)
        assertEquals("never tightens a wider backstop", 20.0, d.gradedBackstop9072(20.0, 10.0, fresh = false), 0.0)
        assertNull("no admitted graded entry", LaunchSniper8748.ruleStopMag8949("NoSuchMint9072", System.currentTimeMillis()))
    }

    @Test fun allThreeBackstopsReadTheGradedStop() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/ExitDoctrine8169.kt").readText()
        assertTrue(src.contains("val mag = gradedBackstop9072(restored8298(ts, hardFloorMag8169(ord), HARD_FLOOR_BASE_PCT_8169, \"RAPID_HARD_FLOOR\"), gradedStopMag9072(ts), fresh = false)"))
        assertTrue(src.contains("val hard8298 = gradedBackstop9072(restored8298(ts, hardFloorMag8169(ordinaryStopMag(ts)), HARD_FLOOR_BASE_PCT_8169, \"RAPID_CATASTROPHE\"),"))
        assertTrue(src.contains("if (!freshMeme) return gradedBackstop9072(restored8298(ts, hardFloorMag8169(ord), HARD_FLOOR_BASE_PCT_8169, \"RISK_HARD_FLOOR\"), graded9072, fresh = false)"))
        assertTrue(src.contains("com.lifecyclebot.engine.truth.LaunchSniper8748.ruleStopMag8949(ts.mint, ts.position.entryTime)"))
    }
}
