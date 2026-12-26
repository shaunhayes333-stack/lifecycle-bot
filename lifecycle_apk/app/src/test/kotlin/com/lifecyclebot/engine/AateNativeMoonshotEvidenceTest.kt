package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415 as H
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AateNativeMoonshotEvidenceTest {
    private fun native(cap: Double = 5000.0, sources: Int = 3, buys: Int = 10, sells: Int = 2,
                       breadth: Int = 8, used: Boolean = true, danger: Boolean = false) =
        H.scoreCandidate("mint", "DOG", cap, 7000.0, 9000.0, sources, buys, sells, true,
            distinctBuyers60s = breadth, devSelling = danger, emitTelemetry = false, nativeLane = true,
            pressureAlreadyCounted = used, volumeAlreadyCounted = used)

    @Test fun overlappingReadsDoNotCreateASecondLift() {
        val a = native()
        assertEquals(setOf("INDEPENDENT_BUYER_BREADTH_STRONG", "RUG_SAFETY_PROOF"), a.signalsFired)
        assertEquals(31.0, a.composite, 0.0)
        assertEquals(H.Tier.NORMAL, a.tier)
        assertEquals(a.composite, native(12000.0, 1).composite, 0.0)
        assertEquals(51.0, native(used = false).composite, 0.0)
    }

    @Test fun missingOrContradictoryCountsAreNotPositiveEvidence() {
        for ((b,s) in listOf(-1 to 1, 9 to -1, 3 to 0, 3 to 2))
            assertFalse("LOW_SELL_PRESSURE" in native(buys=b,sells=s,used=false).signalsFired)
        assertFalse("LOW_SELL_PRESSURE" in native(buys=4,sells=0,breadth=8,used=false).signalsFired)
        assertTrue("LOW_SELL_PRESSURE" in native(buys=4,sells=0,breadth=4,used=false).signalsFired)
        assertEquals(6.0, native(danger=true).composite, 0.0)
        assertEquals(0.5, H.diagnosticWeight(H.Signal("DEV_SELLING",-25.0),2.0), 0.0)
    }

    @Test fun genuineIndependentEvidenceStillFires() {
        val a=H.scoreCandidate("mint","TEST",8000.0,3000.0,5000.0,1,15,2,true,
            holderCount=110,holderGrowthPct=11.0,smartMoneyBuys60s=3,distinctBuyers60s=11,
            topHolderPct=11.0,emitTelemetry=false,nativeLane=true,volumeAlreadyCounted=true,pressureAlreadyCounted=true)
        assertEquals(H.Tier.ELITE,a.tier)
        assertTrue("SMART_MONEY_CONVERGENCE" in a.signalsFired)
        assertTrue("HOLDER_GROWTH_VIRAL" in a.signalsFired)
    }

    @Test fun authorityIsSeparatedFromResearchAndRescoring() {
        fun main(p:String)=File("src/main/kotlin/com/lifecyclebot/$p.kt").readText()
        val hunter=main("engine/truth/EarlyMoonshotHunter6415").substringAfter("fun scoreCandidate(").substringBefore("fun registerHoldProfile(")
        assertFalse(hunter.contains("signalWeight("))
        val lane=main("v3/scoring/MoonshotTraderAI").substringAfter("fun scoreToken(").substringBefore("fun shouldPromoteToMoonshot(")
        for (x in listOf("approvalBoostFor(", "recordEntryScores(", "PatternGoldenGoose.edge(", "getClusterMultiplier(",
            "CultMomentumAI.bonusFor(", "edgeCard4326.scoreBias", "ts.peakHolderCount", "lastBuyPressurePct/pr", "score += v3Score"))
            assertFalse(x,lane.contains(x))
        assertTrue(lane.contains("nativeLane=true"))
        assertTrue(lane.contains("buyTxKnown8136"))
        assertTrue(lane.contains("rugcheckRefusal8418(rugcheckScore)"))
        assertTrue(lane.contains("score -= saturation8535"))
        val service=main("engine/BotService").substringAfter("var moonshotScore = laneDoor8105").substringBefore("val moonshotFdgDecision")
        assertTrue(service.contains("moonshotScore.eligible"))
        assertFalse(service.contains("bridgeAdvisoryAgrees"))
        assertFalse(service.contains("moonshotEdge.scoreNudge"))
        assertFalse(service.contains("moonshotEdge.confidenceNudge"))
    }
}
