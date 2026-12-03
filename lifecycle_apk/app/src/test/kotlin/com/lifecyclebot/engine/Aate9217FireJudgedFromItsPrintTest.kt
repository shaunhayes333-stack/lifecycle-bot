package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FirePrice9217
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9217 — 3 Dec 10:11, 19 armed launch fires, none landed: 8 had no watch row, 6 ended RETURNED_BEFORE_LANES
 * (the report's pre-lane returns: NO_PAIR=270, HARD_RUG=50). A coin with no pair and no price cannot build its stand-in
 * pair; the tape holds the print the fire fired on.
 */
class Aate9217FireJudgedFromItsPrintTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aFreshTapePrintPricesTheCoinAndAStaleOneDoesNot() {
        val now = 1_800_000_000_000L
        assertEquals(6.0e-8 * 150.0, FirePrice9217.usd9217(6.0e-8, 150.0, now - 2_000L, now)!!, 1e-18)
        assertEquals(6.0e-8 * 150.0, FirePrice9217.usd9217(6.0e-8, 150.0, now - FirePrice9217.MAX_AGE_MS_9217, now)!!, 1e-18)
        assertNull("older than the live window", FirePrice9217.usd9217(6.0e-8, 150.0, now - FirePrice9217.MAX_AGE_MS_9217 - 1, now))
        assertNull("a print from the future", FirePrice9217.usd9217(6.0e-8, 150.0, now + 5_001L, now))
        assertNull(FirePrice9217.usd9217(0.0, 150.0, now, now)); assertNull(FirePrice9217.usd9217(Double.NaN, 150.0, now, now))
        assertNull("no SOL price", FirePrice9217.usd9217(6.0e-8, 0.0, now, now))
    }

    @Test fun theFastLaneSeedsBeforeItsPassAndOnlyACoinWithNoPrice() {
        val bot = src("engine/BotService.kt")
        val lane = bot.substringAfter("private fun fastLaneEvaluate7277(").substringBefore("\n    }\n")
        val seed = lane.indexOf("seedPriceFromTape9217(mint)")
        assertTrue(seed in 0 until lane.indexOf("processTokenCycleTraced8869(mint, cycleCfg8779(cfg), wallet, System.currentTimeMillis())"))
        val fn = bot.substringAfter("private fun seedPriceFromTape9217(mint: String) {").substringBefore("\n    }\n")
        assertTrue(fn.contains("if (ts.lastPrice > 0.0 || !com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) ||"))
        assertTrue("a coin quoted in another asset is not priced in SOL here", fn.contains("com.lifecyclebot.network.QuoteTruth8952.nonSol8952(mint)) return"))
        assertTrue(fn.contains("TokenFacts.writePrice(ts, usd, \"TAPE_PRINT_SEED_9217\", TokenFacts.Rank.CHAIN, last.second)"))
    }

    @Test fun thePreLaneReturnsNameThemselvesAndACreateAsksForItsSupply() {
        val bot = src("engine/BotService.kt")
        assertEquals(3, Regex("return cycleExit8869\\(\"NO_PAIR_9217\"\\)").findAll(bot).count())
        for (g in listOf("HARD_RUG", "DISTRIBUTION_FADE", "BLACKLIST")) {
            val at = bot.indexOf("return cycleExit8869(\"${g}_9217\")")
            assertTrue(g, at > 0)
            assertTrue("$g keeps its stamp", bot.substring(at - 220, at).contains("PreV3ReturnTelemetry6525.stamp(ts, \"$g\")"))
        }
        val birth = src("engine/truth/AdmissionBirth8144.kt").substringAfter("fun noteCreateFrame8144(").substringBefore("\n    }\n")
        val ask = birth.indexOf("MintSupply8418.wholeOrRequest8418(mint.trim())")
        assertTrue("asked before the create is recorded, so once per mint", ask in 0 until birth.indexOf("putEarliest8144(createFrames, mint, atMs)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 323. A fire is judged from its own print (9217)"))
    }
}
