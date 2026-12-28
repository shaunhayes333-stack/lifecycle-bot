package com.lifecyclebot.engine
import com.lifecyclebot.engine.truth.HeardClock9075 as clock
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.After
class MissingArrivalTest {
    private val t = 1798438000000L
    @Before fun start() = clock.resetForTest9075()
    @After fun end() = clock.resetForTest9075()
    @Test fun absentOldAndFutureAreUnknownExactlyOnce() {
        for ((i, watch) in listOf(0L, t-3600001, t+1).withIndex()) {
            val id = "mint$i"
            clock.decided9075(id, t, watch)
            clock.heard9075(id, t+1, "PRINT")
            clock.decided9075(id, t+2, t)
            assertNull(clock.timing9087(id))
        }
        val line = clock.line9075(t+2)
        assertTrue(line, "n=3 within10s=0% passed=0 failed=0" in line && "unknownClock=3" in line)
        assertEquals(3, clock.perCoin9773(t+2).count { "src=NO_ARRIVAL" in it })
        assertEquals(0L, clock.decidedTotal9075())
    }
    @Test fun preserveAgeOnlyAndStrictBoundary() {
        clock.decided9075("fresh", t, t-9999)
        clock.decided9075("late", t, t-10000)
        clock.decidedWithAssetAge9075("desk", t, t-1)
        clock.decided9075("other", t, 0L)
        val line = clock.line9075(t)
        assertTrue(line, "n=4 within10s=25% passed=1 failed=1" in line && "unknownClock=2" in line)
        assertTrue(clock.perCoin9773(t).any { "desk src=ASSET_AGE_ONLY" in it })
    }
}
