package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FloorWatch8856
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Owner, 23 Dec: "if we see a coin at $500 set a multiple relook or probation it". Driven through the live-print entry point. */
class Aate9704ThinPoolLookTest {
    private val mint = "Thin9704".padEnd(40, 'x') + "pump"
    private var solBefore = 0.0
    @Before fun up() { solBefore = WalletManager.lastKnownSolPrice; WalletManager.lastKnownSolPrice = 100.0; FloorWatch8856.resetForTest8856() }
    @After fun down() { WalletManager.lastKnownSolPrice = solBefore; FloorWatch8856.resetForTest8856() }

    /** The curve's price with [realSol] in it: (30 + real)^2 / (30 x 1.073e9). */
    private fun px(realSol: Double) = (30.0 + realSol) * (30.0 + realSol) / (30.0 * 1.073e9)
    private fun print(at: Long, realSol: Double, m: String = mint) = FloorWatch8856.onPrint8856(m, at, at, px(realSol), true, true)
    private fun due(at: Long) = mint in FloorWatch8856.dueCrossers8856(listOf(mint), at)

    @Test fun rungsDoubleFromTheExitSafePool() {
        assertEquals(listOf(0, 0, 1, 1, 2, 3, 4, 4),
            listOf(0.0, 499.0, 500.0, 999.0, 1_000.0, 2_000.0, 4_000.0, 9_000.0).map { FloorWatch8856.rungOf9704(it) })
        assertEquals(0, FloorWatch8856.rungOf9704(Double.NaN))
        assertEquals("a coin that began deep was decided normally", 0, FloorWatch8856.lookRung9704(-1, 3))
        assertEquals(0, FloorWatch8856.lookRung9704(1, 1))
        assertEquals(2, FloorWatch8856.lookRung9704(0, 2))
    }

    @Test fun aThinCoinWithNoWitnessedBirthIsLookedAtAgainOnEachRungAndOncePerRung() {
        val t = System.currentTimeMillis()
        print(t, 0.5)                                   // $50 in the curve: followed, nothing asked
        assertFalse(due(t))
        print(t + 2_000, 6.0)                           // $600: the first look
        assertTrue(due(t + 2_000))
        FloorWatch8856.onDecision8856(mint, false, "NATIVE_SCORE", t + 2_500)
        assertTrue("a pass already running when the look was asked does not spend it", due(t + 2_600))
        FloorWatch8856.onDecision8856(mint, false, "NATIVE_SCORE", t + 5_000)
        assertFalse("the look is spent by its decision", due(t + 5_000))
        print(t + 8_000, 4.0); print(t + 9_000, 6.5)    // back under and over again: the same rung asks once
        assertFalse(due(t + 9_000))
        print(t + 12_000, 10.01)                        // $1,001, still under the $5k cap: looked at again
        assertTrue(due(t + 12_000))
        assertFalse("an unanswered look lapses", due(t + 12_000 + 61_000))
    }

    @Test fun aCoinFirstSeenDeepIsNotAThinCoin() {
        val t = System.currentTimeMillis()
        print(t, 6.0); print(t + 1_000, 12.0)
        assertFalse(due(t + 1_000))
    }
}
