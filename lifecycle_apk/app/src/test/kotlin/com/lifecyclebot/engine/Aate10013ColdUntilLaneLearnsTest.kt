package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.10013 — a lane keeps its cold-start score and liquidity priors until its own entry head has learned.
 *
 * 1 Jan 2027: the 3:21 AM and 6:14 AM reports (5.0.9973, the doubling on 3d2rAL, JDwf31 +84.6%, Ho6Q8Q +14.1%,
 * GSdYrk +4.5%) ran with COLD_START_SCORE_FLOOR_APPLIED_6984 on every cycle ("lane=EXPRESS tuned=25.0
 * coldStart=20.0"). From the 1:57 PM report it is gone: the phone had stored its 30th trade, and every lane moved
 * to the BOOTSTRAP formula floor while its own head was still BOOTSTRAP ("lane=CORE auth=BOOTSTRAP baseFloor=45
 * effective=27", "lane=QUALITY auth=BOOTSTRAP baseFloor=85 effective=67" in the 4:07 PM report).
 */
class Aate10013ColdUntilLaneLearnsTest {

    @Test
    fun aLaneWhoseOwnHeadHasNotLearnedStaysCold() {
        // 30+ stored trades (store no longer cold), lane head still BOOTSTRAP: the 9973 priors hold
        assertTrue(ColdStartPriors.coldFor10013(false, UnifiedPolicyHead.AuthorityTier.BOOTSTRAP))
        assertTrue(ColdStartPriors.coldFor10013(true, UnifiedPolicyHead.AuthorityTier.BOOTSTRAP))
    }

    @Test
    fun aLaneGraduatesOnItsOwnHeadNotOnTheStoreCount() {
        assertFalse(ColdStartPriors.coldFor10013(false, UnifiedPolicyHead.AuthorityTier.ADVISORY))
        assertFalse(ColdStartPriors.coldFor10013(false, UnifiedPolicyHead.AuthorityTier.LEARNED))
        assertFalse(ColdStartPriors.coldFor10013(false, UnifiedPolicyHead.AuthorityTier.AUTHORITATIVE))
        // a young store is still cold for every lane, as before
        assertTrue(ColdStartPriors.coldFor10013(true, UnifiedPolicyHead.AuthorityTier.LEARNED))
    }

    @Test
    fun theFloorsAreThe9973Floors() {
        assertEquals(20, ColdStartPriors.coldStartScoreFloor("EXPRESS"))
        assertEquals(20, ColdStartPriors.coldStartScoreFloor("MOONSHOT"))
        assertEquals(15, ColdStartPriors.coldStartScoreFloor("SHITCOIN"))
        assertEquals(20, ColdStartPriors.coldStartScoreFloor("CORE"))
        assertEquals(30, ColdStartPriors.coldStartScoreFloor("QUALITY"))
    }

    @Test
    fun anUntrainedLaneReadsCold() {
        // no own head and no global training in a fresh JVM: BOOTSTRAP, so cold
        assertTrue(ColdStartPriors.isColdStart("CORE"))
    }

    @Test
    fun theScoreFloorAndTheLiquidityFloorAskPerLane() {
        val root = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).first { it.exists() }
        val bot = File(root, "com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("if (com.lifecyclebot.engine.ColdStartPriors.isColdStart(lane)) {"))
        assertTrue(bot.contains("\"why=\${com.lifecyclebot.engine.ColdStartPriors.coldWhy10013(lane)} \" +"))
        val csp = File(root, "com/lifecyclebot/engine/ColdStartPriors.kt").readText()
        assertTrue(csp.contains("return if (isColdStart(lane)) minOf(learnedFloor, coldStartLiquidityFloor(lane))"))
        assertTrue(csp.contains("storeCold || laneTier == com.lifecyclebot.engine.UnifiedPolicyHead.AuthorityTier.BOOTSTRAP"))
    }
}
