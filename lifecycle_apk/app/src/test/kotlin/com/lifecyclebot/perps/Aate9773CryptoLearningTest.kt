package com.lifecyclebot.perps

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9773CryptoLearningTest {
    private val scorer = PerpsUnifiedScorerBridge
    private val wbtc = "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh"

    @Test fun cryptoIsGradedByItsOwnModeAwareOwnerOnly() {
        assertTrue(scorer.cryptoOwnsOutcome9773("CryptoAlt"))
        assertTrue(scorer.cryptoOwnsOutcome9773("CRYPTOALT"))
        for (s in listOf("MEME", "QUALITY", "STOCK", "PERPS", "METAL", "FOREX")) {
            assertFalse(scorer.cryptoOwnsOutcome9773(s))
        }
        val path = File("src/main/kotlin/com/lifecyclebot/perps")
        val s = path.resolve("PerpsUnifiedScorerBridge.kt").readText().substringAfter("fun recordClose(")
        val guard = s.indexOf("if (cryptoOwnsOutcome9773(snap.traderSource)) return")
        assertTrue(s.indexOf("openEntries.remove(") in 0 until guard)
        assertTrue(guard < s.indexOf("EducationSubLayerAI.recordTradeOutcomeAcrossAllLayers(outcome)"))
        val trader = path.resolve("CryptoAltTrader.kt").readText()
        assertTrue(trader.contains("cryptoOwner9773(position.id, position.isPaper)"))
        assertTrue(trader.contains("entryOwnerKeyA11 = PerpsUnifiedScorerBridge.cryptoOwner9773(pos.id, pos.isPaper)"))
        assertTrue(trader.contains("if (!isScratch) PerpsLearningBridge.learnFromAltTrade("))
        assertTrue(trader.contains("CryptoBrain.onTradeClose("))
    }

    @Test fun wbtcCloseRetiresOnlyItsLotAcrossPrefixAndMode() {
        val before = scorer.openEntryCount()
        val paper = scorer.cryptoOwner9773("fixture-238", true)
        val live = scorer.cryptoOwner9773("fixture-238", false)
        assertNotEquals(live, paper)
        try {
            for (id in listOf(paper, live)) scorer.registerEntry("WBTC", "ALT", "LONG", 50251.04, 100000.0,
                58, "technical", "CryptoAlt", "solana|$wbtc", id)
            assertEquals(before + 2, scorer.openEntryCount())
            repeat(2) {
                scorer.recordClose("WBTC", "ALT", -0.07, canonicalAssetId6493 = wbtc, entryOwnerKeyA11 = paper)
                assertEquals(before + 1, scorer.openEntryCount())
            }
            scorer.discardScopedEntryA11(live)
            assertEquals(before, scorer.openEntryCount())
        } finally {
            scorer.discardScopedEntryA11(paper)
            scorer.discardScopedEntryA11(live)
        }
    }
}
