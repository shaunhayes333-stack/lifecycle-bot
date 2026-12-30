package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.Cortex7885
import com.lifecyclebot.engine.cortex.CortexVoters7885
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5.0.7915 — Cortex v13 paper choice overrides only soft blocks.
 * V5.0.7916 — Cortex v14 planner and LLM voters are registered.
 * V5.0.7917 — Cortex v15 stops an unskilled size stack shrinking a proven STRONG read.
 */
class Aate7915CortexChoiceTest {
    @Test fun theCortexChoosesNoPaperCoin9923() {
        // V5.0.9923 (R609) — the paper choice read the lane's pooled STRONG record: it is removed with its soft-block list.
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertFalse(fdg.contains("cortexPaperChoice7915") || fdg.contains("cortex_choice_7915"))
        assertFalse(java.io.File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText().contains("fun paperChoice("))
    }

    @Test fun plannerAndLlmVotersRegistered() {
        val ids = CortexVoters7885.IDS
        for (id in listOf("SUPER_PLAN_EXPOSURE", "SUPER_WORLD_TACTICAL_EV", "SUPER_CRITIC_FRAGILITY", "SUPER_ARBITER_META_CONF",
            "LLM_VIRAL_POTENTIAL", "LLM_SCAM_CONFIDENCE", "LLM_RECOMMENDATION", Cortex7885.LEGACY_SIZE_SHAPE)) {
            assertTrue(id, id in ids)
        }
        assertEquals(ids.size, ids.toSet().size)
    }

    /** V5.0.7920 — a persisted decision's edges are rebuilt from voter ids alone. */
    @Test fun edgesRebuiltFromIds() {
        val i = CortexVoters7885.IDS.indexOf("RSI")
        assertTrue(CortexVoters7885.EDGES[i].contentEquals(CortexVoters7885.edgesFor("RSI")!!))
        assertTrue(CortexVoters7885.edgesFor("V3M_SOMETHING") != null)
        val a = CortexVoters7885.edgesFor("RSI")!!.size + 1
        val b = CortexVoters7885.edgesFor("V3_SCORE")!!.size + 1
        assertEquals(a * b - 1, CortexVoters7885.edgesFor("X_RSI__V3_SCORE")!!.size)
        assertEquals(null, CortexVoters7885.edgesFor("NOT_A_VOTER"))
    }

    @Test fun stackShrinkOverruledOnlyWhenBothProven() {
        assertEquals(1.0, Cortex7885.shapeAfterAuthority(0.4, strongProven = true, stackMeasuredNoSkill = true), 1e-9)
        assertEquals(0.4, Cortex7885.shapeAfterAuthority(0.4, strongProven = false, stackMeasuredNoSkill = true), 1e-9)
        assertEquals(0.4, Cortex7885.shapeAfterAuthority(0.4, strongProven = true, stackMeasuredNoSkill = false), 1e-9)
        assertEquals(1.3, Cortex7885.shapeAfterAuthority(1.3, strongProven = true, stackMeasuredNoSkill = true), 1e-9)
    }
}
