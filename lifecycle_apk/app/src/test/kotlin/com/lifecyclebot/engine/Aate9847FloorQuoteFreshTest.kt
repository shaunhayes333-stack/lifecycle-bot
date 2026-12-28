package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9847 (R309) — the live floor takes a held sell quote while the quote itself is fresh (20 s), not 5 s. */
class Aate9847FloorQuoteFreshTest {
    @Test fun aJupiterStampedQuoteIsFreshForTheFloor() {
        val at = 1_000_000L
        assertTrue("6 s after it was asked", ProfitFloorBook9499.markFresh9843(at, at + 6_000L))
        assertTrue(ProfitFloorBook9499.markFresh9843(at, at + 20_000L))
        assertFalse(ProfitFloorBook9499.markFresh9843(at, at + 20_001L))
        assertFalse("never a future mark", ProfitFloorBook9499.markFresh9843(at, at - 1L))
        assertFalse("the venue's own reserve reads keep 5 s", ProfitFloorBook9499.fresh(at, at + 6_000L))
        org.junit.Assert.assertEquals(com.lifecyclebot.engine.truth.HeldExitQuote8189.QUOTE_FRESH_MS_8189, ProfitFloorBook9499.QUOTE_MARK_FRESH_MS_9843)
    }

    @Test fun theFloorItsBankAndItsRecheckUseIt() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/engine/$p").readText()
        assertTrue(src("LiveProfitLock9499.kt").contains("!ProfitFloorBook9499.markFresh9843(p.markAtMs, now)) {"))
        assertTrue(src("RunnerBank9499.kt").contains("!ProfitFloorBook9499.markFresh9843(p.markAtMs, now)) return null"))
        assertTrue(src("BankedRunnerFloor.kt").contains("!ProfitFloorBook9499.markFresh9843(p.markAtMs, now)) return null"))
        val pd = src("truth/PositionDisplayTruth8078.kt")
        assertFalse(pd.contains("v.markAgeMs !in 0L..5_000L"))
        assertTrue(pd.contains("v.markAgeMs !in 0L..HeldExitQuote8189.QUOTE_FRESH_MS_8189"))
    }
}
