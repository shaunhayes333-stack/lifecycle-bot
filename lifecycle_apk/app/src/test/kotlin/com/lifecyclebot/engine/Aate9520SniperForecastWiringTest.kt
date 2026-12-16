package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source wiring for 5.0.9520: the sniper lane binds the pooled forecast's no the way every other caller does. */
class Aate9520SniperForecastWiringTest {
    private fun src(path: String) = File("src/main/kotlin/com/lifecyclebot/$path").readText()

    @Test
    fun sniper_binds_the_forecast_only_through_the_per_coin_rule() {
        val bot = src("engine/BotService.kt")
        val block = bot.substringAfter("val sniperOracleSaidNo9520 =").substringBefore("val sniperShaping7054")
        assertTrue(block.contains("val sniperOracleRefused7406 = com.lifecyclebot.engine.truth.PerCoinBind9520.forecastBinds9520("))
        assertTrue(block.contains("hardSafety = sniperOracle7406?.hardSafety7287 == true"))
        assertTrue(block.contains("OracleEdgeProof7263.Tier.PROVEN"))
        assertTrue(block.contains("PredictiveEntryOracle6915.isDegenerateNow7120()"))
        assertTrue(block.contains("SNIPER_ORACLE_REFUSE_ADVISORY_9520"))
        // the 7406 terminal behaviour is kept for a no that binds
        assertTrue(bot.contains("sniperOracleRefused7406 -> 0.0"))
        assertTrue(bot.contains("!sniperOracleRefused7406 && sniperSizedSol7054 > 0.0"))
    }

    @Test
    fun the_report_prints_each_coin_on_its_own_row() {
        assertTrue(src("engine/TradePath9074.kt").contains("com.lifecyclebot.engine.truth.PerCoinBind9520.line9520()"))
    }
}
