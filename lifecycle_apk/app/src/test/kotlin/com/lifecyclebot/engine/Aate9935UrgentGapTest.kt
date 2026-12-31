package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChainGap9932
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9935 (R613) — a coin whose buy is waiting on its gap is read at once through the trade path's own reads, ahead of the
 * free-node queue, at most six coins an hour; every other coin's gap stays on the free nodes, and a coin is read once.
 */
class Aate9935UrgentGapTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/$rel").readText()

    @Test fun atMostSixCoinsAnHourGoThePaidRoute() {
        val times = java.util.ArrayDeque<Long>()
        val t0 = 1_760_000_000_000L
        repeat(6) { assertTrue(ChainGap9932.urgentAllowed9935(times, t0 + it * 1_000L, 6)) }
        assertFalse(ChainGap9932.urgentAllowed9935(times, t0 + 10_000L, 6))
        assertTrue(ChainGap9932.urgentAllowed9935(times, t0 + 3_600_000L, 6))   // the first one has left the hour
        assertFalse(ChainGap9932.urgentAllowed9935(times, t0 + 3_600_500L, 6))
    }

    @Test fun theBuyGatesWaitAsksForItAndOnlyThatRouteUsesTheTradeReads() {
        val life = src("engine/truth/CoinLife9603.kt").substringAfter("internal fun gapPending9933(").substringBefore("\n    }\n")
        assertTrue(life.contains("ChainGap9932.urgent9935(mint, nowMs)"))
        val gap = src("engine/truth/ChainGap9932.kt")
        assertTrue(gap.contains("if (viaTrade) trade9935(method, params) else keyless9932(method, params)"))
        assertTrue(gap.contains("if (!paid && !started9935.add(mint)) return"))
        assertTrue(gap.contains("private const val URGENT_PER_HOUR_9935 = 6"))
        val keyless = gap.substringAfter("internal fun keyless9932(").substringBefore("\n    }\n")
        assertFalse(keyless.contains("boundedTradeRead9292"))
    }
}
