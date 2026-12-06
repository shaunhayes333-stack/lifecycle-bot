package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9267 — owner, 5 Dec 12:36: "its over blocking again tho". With 50+ graded coins a side a record door refuses while
 * the coins it refused do worse than the admitted ones and stands aside while they do as well or better.
 */
class Aate9267DoorFollowsItsRecordTest {
    private fun side(n: Int, mean: Double, sd: Double) = EdgeTruth9248.Side9248().also { s ->
        repeat(n) { i -> s.add(mean + if (i % 2 == 0) sd else -sd) } }

    @Test fun theMeasuredDoorsOfThe1203Report() {
        val admitted = side(105, -4.2, 20.0)
        assertTrue("PER_TOKEN_RANK_LOW refused -3.5 %", PerCoinTruth9256.standsAsidePure9267(side(131, -3.5, 20.0), admitted))
        assertTrue("LIVE_STAGE_LOSES refused -1.5 %", PerCoinTruth9256.standsAsidePure9267(side(184, -1.5, 20.0), admitted))
        assertTrue("LIVE_SETUP_LOSES refused -2.8 %, n51", PerCoinTruth9256.standsAsidePure9267(side(51, -2.8, 20.0), admitted))
        assertFalse("SETUP_RECORD_LOSING refused -5.7 %: it refuses", PerCoinTruth9256.standsAsidePure9267(side(200, -5.7, 20.0), admitted))
        assertFalse("FALLING_HOUR refused -7.7 %: it refuses", PerCoinTruth9256.standsAsidePure9267(side(65, -7.7, 20.0), admitted))
        assertFalse("PICKED_SETUP n26: under 50, it keeps its authority", PerCoinTruth9256.standsAsidePure9267(side(26, +30.0, 20.0), admitted))
        assertFalse("no record", PerCoinTruth9256.standsAsidePure9267(null, admitted))
        assertTrue("proven wrong at two SE", PerCoinTruth9256.standsAsidePure9267(side(300, 2.0, 5.0), side(300, -4.2, 5.0)))
    }

    @Test fun wired() {
        val t = File("src/main/kotlin/com/lifecyclebot/engine/truth/PerCoinTruth9256.kt").readText()
        assertTrue(t.contains("val binds = context != null && recordReady9310() && recordProof9310.protects(context, nowMs, recordWritten9310)"))
        assertTrue(t.contains("pooledDiagnosticsOnly{authority=false"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 373. A record door follows its own record (9267)"))
    }
}
