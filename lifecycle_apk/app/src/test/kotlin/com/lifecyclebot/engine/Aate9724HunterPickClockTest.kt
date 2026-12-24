package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterSelf9462
import com.lifecyclebot.engine.truth.HunterTape9384
import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * V5.0.9724 (R107): on the phone the pooled result of other coins' picks had set the allowance to 0 s, so none of the hunter's
 * own picks was sent. A pick now answers to its own clock: inside 15 s it goes, at 15 s it does not, whatever other picks did.
 */
class Aate9724HunterPickClockTest {
    @Before fun before() { RunnerHunter9230.resetForTest9230(); RunnerHunter9230.installForTest9230(null); HunterSelf9462.resetForTest9462() }
    @After fun after() { before() }

    /** One coin, born at 1 s, whose first ten-second bar closed at 11 s. */
    private fun coin() = HunterTape9384.Saved("mint", 1_000L, false, 0, false, 0, false, 11_001L, 0L,
        listOf(doubleArrayOf(0.0, 1e-7, 2e-7, 1e-7, 1.5e-7, 3.0, 1.0, 4.0, 1.0)), emptyList())

    private fun losingPool() {
        for (lag in listOf(1_000L, 12_000L, 18_000L, 25_000L, 40_000L, 60_000L)) repeat(60) { RunnerHunter9230.gradeLagForTest9461(lag, -20.0) }
        assertEquals("the phone's state: every bucket closed", 0L, RunnerHunter9230.allowedLag9461())
    }

    @Test fun otherCoinsLossesDoNotSilenceThisCoinsPick() {
        RunnerHunter9230.installForTest9230(RunnerHunter9230.parseModel9230("""{"names":[],"base":20,"cut":10,"trees":[]}"""))
        losingPool()
        assertNotNull("1 s after its own bar", RunnerHunter9230.scoreStateForTest9465(coin(), 12_000L).pick9465)
        assertNotNull("just inside 15 s", RunnerHunter9230.scoreStateForTest9465(coin(), 25_999L).pick9465)
        assertNull("15 s after its own bar", RunnerHunter9230.scoreStateForTest9465(coin(), 26_000L).pick9465)
    }

    @Test fun aWinningPoolDoesNotStretchTheClockEither() {
        for (lag in listOf(18_000L, 25_000L)) repeat(60) { RunnerHunter9230.gradeLagForTest9461(lag, 40.0) }
        assertEquals(30_000L, RunnerHunter9230.allowedLag9461())
        assertFalse(RunnerHunter9230.pickFresh9461(20_000L))
        assertTrue(RunnerHunter9230.pickFresh9461(14_999L))
        assertFalse("a bar from the future is not fresh", RunnerHunter9230.pickFresh9461(-1L))
        assertTrue(RunnerHunter9230.lagLine9460().contains("pickLagLearned9461{allowMs=15000 pooledRecordOnly9724=30000 "))
    }
}
