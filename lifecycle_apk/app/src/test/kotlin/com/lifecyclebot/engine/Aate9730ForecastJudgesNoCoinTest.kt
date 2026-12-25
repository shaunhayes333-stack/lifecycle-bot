package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.OracleEdgeProof7263
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9730 (R194) — a forecast built from other coins' results ends no coin's trade, even once it is right on average. */
class Aate9730ForecastJudgesNoCoinTest {
    private fun prove(value: OracleEdgeProof7263.Tier) {
        for (name in listOf("tier", "liveTier7807")) {
            val f = OracleEdgeProof7263::class.java.getDeclaredField(name); f.isAccessible = true
            f.set(OracleEdgeProof7263, value)
        }
    }

    @Test fun `a proven forecast files its no and refuses nothing`() {
        val before = PerCoinTruth9256.pooledRecordOnly9708
        try {
            prove(OracleEdgeProof7263.Tier.PROVEN)
            PerCoinTruth9256.pooledRecordOnly9708 = true
            assertEquals(OracleEdgeProof7263.Tier.PROVEN, OracleEdgeProof7263.tier())
            assertFalse(OracleEdgeProof7263.mayRefuse9730())
            PerCoinTruth9256.pooledRecordOnly9708 = false
            assertTrue("the retained mechanism still works when the owner's switch is off", OracleEdgeProof7263.mayRefuse9730())
        } finally {
            PerCoinTruth9256.pooledRecordOnly9708 = before
            prove(OracleEdgeProof7263.Tier.ADVISORY)
        }
    }

    @Test fun `every caller that lets the forecast refuse asks that question`() {
        fun src(p: String) = java.io.File("src/main/kotlin/com/lifecyclebot/engine/$p").readText()
        assertTrue(src("truth/CanonicalAssetEntryContract6551.kt").contains("evidencedRefuse7391 && OracleEdgeProof7263.mayRefuse9730() && (refuseCohortRet7391"))
        assertTrue(src("truth/LearnedAdmissionAuthority6846.kt").contains("if (!OracleEdgeProof7263.mayRefuse9730()) Double.NaN"))
        assertEquals(2, src("FinalDecisionGate.kt").split("OracleEdgeProof7263.mayRefuse9730()").size - 1)
        assertEquals(1, src("BotService.kt").split("OracleEdgeProof7263.mayRefuse9730()").size - 1)
    }
}
