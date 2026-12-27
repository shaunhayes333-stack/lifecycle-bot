package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SurvivorFollow9582
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9595 (R172) — a coin the follow list still follows is not the row a full probation or watchlist drops. */
class Aate9595FollowedStaysInScopeTest {
    private val t0 = 1_797_400_000_000L
    private val min = 60_000L
    private val coin = "63hc4n3M1wjJCie9Ri1t78971Ky51uH3MBkr1dYBpump"

    @Test fun aFollowedCoinIsInScopeWhileItPrintsAndNotOnceItIsDead() {
        assertTrue(SurvivorFollow9582.inScopePure9595(true, 0L))
        assertTrue(SurvivorFollow9582.inScopePure9595(true, 30 * min))
        assertFalse("no print for over 30 min: dead", SurvivorFollow9582.inScopePure9595(true, 30 * min + 1))
        assertFalse("never qualified by a lane", SurvivorFollow9582.inScopePure9595(false, 0L))
        assertFalse("a clock running backwards protects nothing", SurvivorFollow9582.inScopePure9595(true, -1L))
    }

    @Test fun theListAnswersForItsOwnCoinsOnly() {
        SurvivorFollow9582.resetForTest()
        try {
            SurvivorFollow9582.onPublished(coin, "QUALIFIED", t0)
            assertTrue("just qualified, not yet marked", SurvivorFollow9582.inScope9595(coin, t0 + 2 * min))
            assertFalse("adverse control: a coin no lane qualified", SurvivorFollow9582.inScope9595("So11111111111111111111111111111111111111112", t0 + 2 * min))
            SurvivorFollow9582.onMark(coin, 0.000003, t0 + 40 * min, t0 + 40 * min, "pump.curve")
            assertTrue("a print 40 min in keeps it", SurvivorFollow9582.inScope9595(coin, t0 + 65 * min))
            assertFalse("31 min of silence after its last print", SurvivorFollow9582.inScope9595(coin, t0 + 71 * min + 1))
        } finally { SurvivorFollow9582.resetForTest() }
    }

    @Test fun bothFullStoresAskTheFollowListBeforeDroppingARowAndStayBounded() {
        val g = File("src/main/kotlin/com/lifecyclebot/engine/GlobalTradeRegistry.kt").readText()
        assertTrue(g.contains("val oldest = pruneVictim9595(System.currentTimeMillis())"))
        assertTrue(g.contains("if ((free == null || e.addedAt < free.addedAt) && !followKeeps9595(e.mint, nowMs)) free = e"))
        assertTrue("every row followed: the oldest still goes, the store stays bounded", g.contains("return free ?: any"))
        assertTrue(g.contains("if ((free9595 == null || e.addedAt < free9595.addedAt) && !followKeeps9595(e.mint, now9595)) free9595 = e"))
        assertTrue("a held coin is still never dropped", g.contains("if (activePositions.containsKey(e.mint)) continue"))
        // V5.0.9764 (R239) — owner, 27 Dec 2026: "the watchlist needs to be bigger obviously same as probation" (was 500)
        assertTrue("the store stays bounded", g.contains("private const val MAX_PROBATION_SIZE = 1_500"))
    }
}
