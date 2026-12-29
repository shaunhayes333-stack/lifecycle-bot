package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExitPromotion9636
import com.lifecyclebot.engine.truth.HunterShadow9375
import com.lifecyclebot.engine.truth.SetupStake9636
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9636SelfImproveTest {
    // ── R190: the setup's own live record sizes its stake ──
    @Test fun tooFewClosesHaveNoOpinion() {
        assertEquals(1.0, SetupStake9636.read9636(DoubleArray(9) { 40.0 }).mult, 0.0)
        assertEquals(1.0, SetupStake9636.read9636(null).mult, 0.0)
    }

    @Test fun aProvenWinningSetupGrowsCappedAtThree() {
        val r = SetupStake9636.read9636(DoubleArray(40) { if (it % 4 == 0) -10.0 else 30.0 })
        assertTrue(r.lcb > 0.0)
        assertTrue(r.mult > 1.0 && r.mult <= SetupStake9636.MAX_MULT_9636)
        SetupStake9636.read9636(DoubleArray(400) { 200.0 + (it % 3) }).mult.let { assertTrue(it > 2.9 && it <= 3.0) }
    }

    @Test fun aProvenLosingSetupShrinksNoLowerThanTheFloor() {
        val r = SetupStake9636.read9636(DoubleArray(30) { if (it % 5 == 0) 5.0 else -15.0 })
        assertTrue(r.ucb < 0.0)
        assertTrue(r.mult < 1.0 && r.mult >= SetupStake9636.MIN_MULT_9636)
        SetupStake9636.read9636(DoubleArray(300) { -90.0 - (it % 2) }).mult.let { assertTrue(it >= 0.35 && it < 0.4) }
    }

    @Test fun anUnprovenSetupStaysAtOne() {
        assertEquals(1.0, SetupStake9636.read9636(DoubleArray(30) { if (it % 2 == 0) 25.0 else -24.0 }).mult, 0.0)
    }

    @Test fun theStakeNeverPassesTheRiskSizeNorTheSealedMinimum() {
        assertEquals(0.030, SetupStake9636.applied9636(0.015, 3.0, 0.030, 0.015), 1e-12)   // risk size binds
        assertEquals(0.045, SetupStake9636.applied9636(0.015, 3.0, 0.100, 0.015), 1e-12)
        assertEquals(0.015, SetupStake9636.applied9636(0.020, 0.35, 0.100, 0.015), 1e-12)   // the sealed minimum binds
        assertEquals(0.015, SetupStake9636.applied9636(0.015, 1.0, 0.100, 0.010), 0.0)
    }

    @Test fun theGateSealsWithTheSetupRecordInsideTheRiskSize() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        // superseded by V5.0.9725 (R200, owner: "17% of balance") — the setup's record is kept beside the order; it no longer sizes it.
        assertTrue(s.contains("if (!config.paperMode) com.lifecyclebot.engine.truth.SetupStake9636.seal9636(lane,"))
        assertTrue(s.contains("laneStake9725, riskSized,"))
        val c = File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText()
        assertTrue(c.contains("gradeBook8144.realisedSeriesBySetup9636(lane, mode)"))
    }

    // ── R191: walk-forward winners are diagnostic only as of 9880 ──
    private val ex = HunterShadow9375.EXITS
    private val live = ex.indexOfFirst { it.perCoin }
    private val hold = ex.indexOfFirst { it.name == "HOLD" }
    private val cands = ex.indices.filter { !ex[it].perCoin && ex[it].part == 0.0 && ex[it].moon == 0.0 && ex[it].stop <= 0.20 }
    private fun row(liveV: Double, holdV: Double, other: Double = -5.0) =
        FloatArray(ex.size) { i -> when (i) { live -> liveV.toFloat(); hold -> holdV.toFloat(); else -> other.toFloat() } }

    @Test fun ladderAndWideStopArmsAreNeverCandidates() {
        assertTrue(hold in cands)
        assertFalse(cands.any { ex[it].name.startsWith("LAD") || ex[it].name == "TP100W30" || ex[it].perCoin })
    }

    @Test fun anArmThatBeatsTheLiveExitOnLaterCoinsIsPromoted() {
        val rs = List(600) { i -> row(liveV = if (i % 3 == 0) 12.0 else -6.0, holdV = if (i % 3 == 0) 30.0 else -4.0) }
        val v = ExitPromotion9636.verdict9636(rs, live, cands)
        assertNotNull(v)
        assertEquals(hold, v!!.candidate)
        assertTrue(v.testLcb > 0.0 && v.testMean > 0.0 && v.promote)
    }

    @Test fun aLeadThatOnlyExistedInTrainingIsNotPromoted() {
        val rs = List(600) { i -> if (i < 360) row(-5.0, 20.0) else row(if (i % 2 == 0) 10.0 else -8.0, if (i % 2 == 0) 6.0 else -12.0) }
        assertFalse(ExitPromotion9636.verdict9636(rs, live, cands)!!.promote)
    }

    @Test fun aLeadInLosingTerritoryIsNotPromoted() {
        val rs = List(600) { row(-20.0, -10.0) }   // beats the live exit but still loses after costs
        assertFalse(ExitPromotion9636.verdict9636(rs, live, cands)!!.promote)
        assertNull(ExitPromotion9636.verdict9636(rs.take(100), live, cands))
    }

    @Test fun aPromotedArmIsDemotedOnceItStopsLeading() {
        val good = List(300) { row(-5.0, 10.0) }
        assertTrue(ExitPromotion9636.stillLeads9636(good, hold, live))
        assertFalse(ExitPromotion9636.stillLeads9636(good + List(200) { row(8.0, -3.0) }, hold, live))
    }

    @Test fun thePromotedArmStopsTrailsAndTimesOut() {
        val a = ExitPromotion9636.Arm9636("A50G30", 0.15, 50.0, 0.30, 0)
        assertTrue(ExitPromotion9636.decide9636(a, -15.0, 3.0, 60_000L, "S", "T")!!.first.startsWith("S_PROMOTED9636"))
        assertNull(ExitPromotion9636.decide9636(a, 20.0, 49.0, 60_000L, "S", "T"))
        assertNotNull(ExitPromotion9636.decide9636(a, 4.0, 50.0, 60_000L, "S", "T"))   // 1.04 <= 1.5 x 0.7
        assertNull(ExitPromotion9636.decide9636(a, 10.0, 50.0, 60_000L, "S", "T"))
        assertTrue(ExitPromotion9636.decide9636(a, 10.0, 12.0, 3_600_000L, "S", "T")!!.first.contains("TIME"))
        assertTrue(ExitPromotion9636.decide9636(ExitPromotion9636.Arm9636("T10", 0.15, 1e9, 1.0, 60), 1.0, 2.0, 600_000L, "S", "T")!!.first.contains("TIME"))
    }

    @Test fun theShadowWinnerCannotReplaceTheActualStopOrSuppressTheLadder() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/CoinExit9452.kt").readText()
        assertFalse(s.contains("ExitPromotion9636"))
        assertFalse(s.contains("promotedOwns9636"))
        assertTrue(s.contains("val why = (if (doctrine9456) decideLoss9456(g, st.r) else decide9832(g, st.peak, st.r, pivot9832, taken))"))
        assertTrue(s.contains("if (doctrineExit9456(reason) && ladderRides9456(ts))"))
        val shadow = ExitPromotion9636.Arm9636("HOLD", 0.15, 1e9, 1.0, 0)
        assertNull(ExitPromotion9636.decide9636(shadow, -7.0, 0.0, 8_000, "S", "T"))
        assertEquals(1.0, CoinExit9452.decideLoss9456(-7.0, 0.0016935382699256873)!!.second, 0.0)
        assertTrue(s.contains("return if (runnerHolds9809(ts)) \"COINEXIT_RUNNER_HOLD_9809\" else null"))
        val h = File("src/main/kotlin/com/lifecyclebot/engine/truth/HunterShadow9375.kt").readText()
        assertTrue(h.contains("ExitPromotion9636.record9636(r[0])"))
    }
}
