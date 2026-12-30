package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.truth.CanonicalEntryFloor7266
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136
import com.lifecyclebot.engine.truth.NativeScoreFloor8528
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AateMemeFdgIsolationTest {
    @Test fun aNewSignedSellerInvalidatesTheBuyerStampEvenAtAnUnchangedMark() {
        val mint = "sameMint"
        BuyerFlow8666.clearForTest()
        try {
            BuyerFlow8666.note(mint, "A".repeat(43), 0.8, true, 100000L, "buy")
            val cached = "verdict" + fdgBuyerStamp(mint)
            BuyerFlow8666.note("other", "B".repeat(43), 1.2, false, 100001L, "sell1")
            BuyerFlow8666.note(mint, "A".repeat(43), 0.8, true, 100000L, "buy")
            assertTrue(cached.endsWith(fdgBuyerStamp(mint)))
            BuyerFlow8666.note(mint, "B".repeat(43), 1.2, false, 100002L, "sell2")
            assertFalse(cached.endsWith(fdgBuyerStamp(mint)))
        } finally { BuyerFlow8666.clearForTest() }
    }

    @Test fun missingV3CanUseTheActualClearedSpecialistScoreOnly() {
        assertTrue(fdgSpecialistClears(31.0, Double.NaN, 30.0))
        assertFalse(fdgSpecialistClears(29.0, Double.NaN, 30.0))
        assertFalse(fdgSpecialistClears(31.0, 32.0, 30.0))
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertTrue(fdgScore(bad).isNaN())
            assertFalse(fdgSpecialistClears(fdgScore(bad), Double.NaN, 30.0))
        }
    }

    @Test fun genericFloorDoesNotFallThroughToALaneAverage() {
        val d = Decision8136(Terminal8136.ADMIT, "NATIVE_QUALIFIED_ADMIT_8259", false, "BREAKOUT",
            12.0, emptyList(), tokenNetAtSizedCost9553 = 2.0)
        assertTrue(fdgOwnSetupClears(d))
        assertFalse(fdgOwnSetupClears(d.copy(chosenSetup = "")))
        assertFalse(fdgOwnSetupClears(d.copy(terminal = Terminal8136.REFUSE)))
        assertFalse(fdgOwnSetupClears(d.copy(terminal = Terminal8136.DEFER_DATA)))
        for (net in listOf(null, -1.0, 0.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFalse(fdgOwnSetupClears(d.copy(tokenNetAtSizedCost9553 = net)))
        }
        val code = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val helper = code.substringAfter("private fun playbookClearsFloor7937(").substringBefore("private fun floorNo9455(")
        assertTrue(helper.contains("if (meme && candidateAdmission == null) return false"))
        assertTrue(helper.contains("if (meme) return fdgOwnSetupClears(candidateAdmission)"))
    }

    @Test fun changedSizedEconomicsRequireANewVerdict() {
        val buy = Decision8136(Terminal8136.ADMIT, "TOKEN", true, "BREAKOUT", 12.0, emptyList(),
            tokenNetAtSizedCost9553 = 2.0)
        assertNotEquals(FinalDecisionGate.fdgEvidenceKey9550(7L, buy),
            FinalDecisionGate.fdgEvidenceKey9550(7L, buy.copy(tokenNetAtSizedCost9553 = -0.2)))
    }

    @Test fun aWinningBandCannotLowerTheNextMintsNativeOrCanonicalBar() {
        val previous = ScoreExpectancyTracker.exportState()
        try {
            for (mode in listOf("PAPER", "LIVE")) LearningEnvironment7835.withMode(mode) {
                val wins = List(20) { 8.0 }
                val bars = mapOf("MOONSHOT" to 30, "SHITCOIN" to 15, "EXPRESS" to 10)
                ScoreExpectancyTracker.importState(bars.keys.flatMap {
                    listOf("$mode|$it:0" to wins, "$mode|NATIVE8528_${it}:0" to wins)
                }.toMap())
                for ((lane, configured) in bars) {
                    assertEquals(20, ScoreExpectancyTracker.bucketSamples(lane, 0))
                    assertEquals(20, ScoreExpectancyTracker.bucketSamples("NATIVE8528_$lane", 0))
                    // Positive control. The legacy alternate desk still reads its historical bar.
                    assertEquals(0, NativeScoreFloor8528.resolve(lane, configured, false))
                }
                for ((name, configured) in bars + ("moon_shot" to 30)) {
                    val r = CanonicalEntryFloor7266.resolve(name)
                    assertNull(r.learnedFloor)
                    assertEquals(r.bootstrap, r.floor, 0.0)
                    assertEquals(r.bootstrap + 10.0, r.waitFloor, 0.0)
                    assertEquals(configured, NativeScoreFloor8528.resolve(name, configured))
                }
            }
        } finally {
            ScoreExpectancyTracker.reset()
            ScoreExpectancyTracker.importState(previous)
        }
    }

    @Test fun sharedScorersIsolateMemeBarsAndAvoidLearnedSizeIncreases() {
        val scoring = File("src/main/kotlin/com/lifecyclebot/v3/scoring")
        val moon = File(scoring, "MoonshotTraderAI.kt").readText()
        val fast = File(scoring, "ShitCoinTraderAI.kt").readText()
        for (source in listOf(moon, fast)) {
            assertTrue(source.contains("val personalityFloorBias = if (memeOnly) 0"))
            assertTrue(source.contains("!memeOnly && com.lifecyclebot.engine.ScoreExpectancyTracker.shouldReject"))
            assertTrue(source.contains("rawSize.coerceIn(0.5, if (memeOnly) 1.0 else 1.5)"))
        }
        assertTrue(moon.contains("val effectiveMinScore = if (memeOnly) minScoreFluid7267"))
        assertTrue(moon.contains("val moonshotAdaptiveBias = if (memeOnly) 0"))
        assertTrue(fast.contains("val gooseEdge = if (memeOnly) null"))
        val semantic = fast.substringAfter("var semanticEntrySizeMult4255 = 1.0").trimStart()
        assertTrue(semantic.startsWith("if (!memeOnly) try"))
        assertTrue(fast.contains("if (!memeOnly && harvardNudge != 0)"))
    }

    @Test fun theLiveEvaluatorChecksThePinnedStampAndDoesNotResizeFromOtherCoins() {
        val code = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val capture = code.indexOf("val pinnedBuyerStamp = fdgBuyerStamp(ts.mint)")
        assertTrue(capture >= 0 && capture < code.indexOf("val candidateAdmission8136 = try"))
        assertTrue(code.contains("candidateAdmission8136) + pinnedBuyerStamp"))
        val lookup = code.substringAfter("private fun cachedFdgVerdict(").substringBefore("return e.verdict")
        assertTrue(lookup.contains("if (!key.endsWith(fdgBuyerStamp(mint))) return null"))
        assertTrue(code.contains("val winMemoryMultiplier = if (memeOnly) 1.0"))
        assertTrue(code.contains("val collectiveAdj = if (memeOnly) 0"))
        assertTrue(code.contains("if (!memeOnly && blockReason == null && useKellySizing"))
        assertTrue(code.contains("val qualityDelta6830 = if (memeOnly) 0.0"))
    }
}
