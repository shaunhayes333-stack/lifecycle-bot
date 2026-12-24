package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** R214 — what other coins did never parks, scores down or sizes down a coin. */
class Aate9728OwnMeritsTest {
    private val root = File("src/main/kotlin/com/lifecyclebot")
    private fun src(rel: String) = File(root, rel).readText()

    @Test fun noEntryPathAsksWhatCoinsOfTheSameGroupDid() {
        val gone = listOf("getPatternPenalty(", "getTokenRiskScore(", "getFeatureBucketRisk(", "brainAdjustedLaneScore(")
        root.walk().filter { it.extension == "kt" }.forEach { f ->
            val t = f.readText()
            gone.forEach { assertFalse("${f.name} $it", t.contains(it)) }
        }
        val scanner = src("engine/SolanaMarketScanner.kt")
        assertFalse(scanner.contains("ScannerLearning.getDiscoveryBonus("))
        assertFalse(scanner.contains("intakeMultiplier("))
    }

    @Test fun aCoinIsAdmittedToTheListOnItsOwnTrading() {
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("val ownEvidence9728 = multiSourceConfirmed || liquidityUsd >= 10_000.0 || volumeH1 > 0.0"))
        assertEquals("both parks ask it", 2, Regex("probationOnly && !ownEvidence9728|ownEvidence9728 = ").findAll(bot).count())
    }

    @Test fun aCoinsOwnThreeLossesStillStopIt() {
        assertTrue("its own record is its own merit", src("engine/LifecycleStrategy.kt").contains("TradingMemory."))
        assertTrue(src("engine/truth/LaunchEdge9275.kt").contains("REPEAT_CREATOR"))
        assertTrue("holder safety stands", src("engine/PreTradeHardGate.kt").contains("LAUNCH_SINGLE_HOLDER_FATAL_PCT_9219 = 10.0"))
    }
}
