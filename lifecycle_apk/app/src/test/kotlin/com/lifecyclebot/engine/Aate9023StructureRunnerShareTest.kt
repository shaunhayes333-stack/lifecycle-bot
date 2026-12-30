package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9023 — the structural-risk judgement (stage RUG_PRONE) bound only while its pooled record showed it was not refusing
 * the runners. superseded by V5.0.9896 (R950): no pooled record turns it on or off; the coin's own facts decide it.
 */
class Aate9023StructureRunnerShareTest {
    @Test fun aLosingMeanAloneNoLongerBinds() {
        // superseded by V5.0.9896 (R950): the record test is gone with the record; the coin's own read decides.
        val g = File("src/main/kotlin/com/lifecyclebot/engine/truth/GateOutcome8418.kt").readText()
        assertFalse(g.contains("fun structureBinds9023("))
        assertFalse(g.contains("fun structureBindsByRecord8755("))
    }

    @Test fun theSafetyDoorIsNotThisJudgement() {
        val adm = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue("safety is refused before structure is asked", adm.indexOf("\"SAFETY_REFUSED_8136\", true, c.selectedSetup)") in 0 until adm.indexOf("c.structuralRisk?.let {"))
        val block = adm.substringAfter("c.structuralRisk?.let {").substringBefore("// 2. candidate-specific loss patterns.")
        assertFalse("no pooled record decides it", block.contains("GateOutcome8418."))
        assertTrue(block.contains("c.structureOwnBuyers9896 && \"THIN_LIQ_RUNUP\" in it && \"VALUATION_AIR\" !in it"))
    }
}
