package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PumpFunCoin9032
import com.lifecyclebot.network.GradTicks8018
import com.lifecyclebot.network.PumpCurveKeys7269
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9363 — a provider market at a coin's canonical PumpSwap pool (only pump.fun's migration can create it, and the
 * migration burns its LP) proves the coin pump.fun-made and graduated; a pool at any other address proves nothing.
 */
class Aate9363CanonicalPoolProvesOriginTest {
    private val mint = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"

    @Test fun onlyTheCanonicalAddressProves() {
        val c = GradTicks8018.canonicalPool8144(mint)
        assertNotNull(c)
        assertFalse(PumpFunCoin9032.canonicalAmong9363(c, listOf("9xQeWvG816bUx9EPjHmaT23yvVM2ZWbrrpZb9PusVFin")))
        assertFalse(PumpFunCoin9032.canonicalAmong9363(null, listOf(c!!)))
        assertFalse("another pool for the same coin proves nothing", PumpFunCoin9032.canonicalMarket9363(mint, listOf("9xQeWvG816bUx9EPjHmaT23yvVM2ZWbrrpZb9PusVFin")))
        assertTrue(PumpFunCoin9032.canonicalMarket9363(mint, listOf("9xQeWvG816bUx9EPjHmaT23yvVM2ZWbrrpZb9PusVFin", c)))
        assertTrue("now known to the program", PumpFunCoin9032.programKnows9032(mint))
        assertTrue("and graduated, so not read as a curve coin", PumpCurveKeys7269.isGraduated7392(mint))
        assertFalse(PreTradeHardGate.onCurve9358(mint))
    }

    @Test fun theSafetyCheckReadsItBeforeTheLpFlag() {
        val t = File("src/main/kotlin/com/lifecyclebot/engine/TokenSafetyChecker.kt").readText()
        val at = t.indexOf("LiquidityOwnership8522.parse(rugcheck, mint).also { canonicalPools9363(mint, it) }")
        assertTrue(at > 0 && at < t.indexOf("LP_UNLOCKED_FLAG_ANSWERED_PUMP_FUN_9032") && at < t.indexOf("LP_LOCK_BAND_NOT_APPLIED_PUMP_FUN_9032"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9363. A graduated coin's canonical pool proves pump.fun made it"))
    }
}
