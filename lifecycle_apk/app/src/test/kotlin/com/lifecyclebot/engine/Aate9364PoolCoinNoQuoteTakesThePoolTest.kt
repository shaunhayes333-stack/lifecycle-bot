package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9364 — a graduated pump.fun coin Jupiter cannot quote takes its PumpSwap pool, built locally, in the same attempt. */
class Aate9364PoolCoinNoQuoteTakesThePoolTest {
    @Test fun theNoQuoteFallbackMatchesTheRouteChoice() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val helper = ex.substringAfter("private fun pumpAfterNoQuote9031(").substringBefore("\n    }\n")
        assertTrue(helper.contains("if (!onActivePumpCurve8693(ts.mint) && !localPumpPool9118(ts.mint)) return null"))
        assertTrue("the route choice gives a pump pool the same eligibility",
            ex.contains("(onActivePumpCurve8693(ts.mint) || localPumpPool9118(ts.mint))"))
        assertTrue("the economics check still runs before the send",
            helper.indexOf("EntryEconomics8329.markRefusal8329(ts, intent8198, plan.solAmount) != null") < helper.indexOf("tryPumpPortalBuy("))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9364. A graduated pump.fun coin Jupiter cannot quote takes its pool"))
    }
}
