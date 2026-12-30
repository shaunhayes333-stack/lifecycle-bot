package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchCohort8173
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9947 (R617) — the trade tape measures a young coin's 5 m and 1 h change from its launch base (the close of its creation
 * second, never below the create frame; LaunchFacts8840.launchBaseSol9946, R940), not from the create frame alone.
 */
class Aate9947YoungChangeBaseTest {
    @Test fun aBundledLaunchReadsFromItsCreationSecondsClose() {
        // DRIPNODE-like: frame 1.0, the create slot closed the curve at 5.28, the coin now trades at 5.5
        val now = 1_760_000_100_000L; val born = now - 60_000L
        val frameBase = LaunchCohort8173.windowBase8173(null, 1.0, born, now, 300_000L)!!
        val closeBase = LaunchCohort8173.windowBase8173(null, 5.28, born, now, 300_000L)!!
        assertEquals(450.0, (5.5 / frameBase - 1.0) * 100.0, 1e-9)
        assertEquals(4.17, (5.5 / closeBase - 1.0) * 100.0, 0.01)
    }

    @Test fun theTapeReadsTheLaunchBaseOnlyWhileAWindowIsYoung() {
        val tape = File("src/main/kotlin/com/lifecyclebot/engine/truth/TradeTape8100.kt").readText()
        val chg = tape.substringAfter("val chg = run {").substringBefore("if (bp != null || chg != null || shape != null)")
        assertTrue(chg.contains("LaunchFacts8840.launchBaseSol9946(mint, nowMs)"))
        assertTrue(chg.contains("if (px5m.isFinite() && px1h.isFinite()) null"))
        assertTrue(!chg.contains("createPriceSol7280"))
    }
}
