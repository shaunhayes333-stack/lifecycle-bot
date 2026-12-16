package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SurvivorFollow9582
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9596 — one mark 20x or more above the coin's previous mark is a different unit or pool, not a doubling. */
class Aate9596PriceJumpTest {
    private val t0 = 1_797_400_000_000L
    private val coin = "13wobjGstjM86V5SbCXZYNZSFXXe4qA5itAh9p7TFgb3"
    private val venue = "E18KhVnmf3D7fm4HZJiwiXn1BeZ31bgdHzodDqypZUEx"

    @Test fun theBoundIsOneStepOfTwentyTimesOrMore() {
        assertTrue(SurvivorFollow9582.unitJump9596(134.4384425, 3.332819693125176E-5))
        assertTrue(SurvivorFollow9582.unitJump9596(20.0, 1.0))
        assertFalse("a real doubling", SurvivorFollow9582.unitJump9596(2.0, 1.0))
        assertFalse("19.9x in one step still counts as a move", SurvivorFollow9582.unitJump9596(19.9, 1.0))
        assertFalse("no previous mark", SurvivorFollow9582.unitJump9596(134.0, 0.0))
        assertFalse("a fall is never a jump", SurvivorFollow9582.unitJump9596(0.01, 1.0))
        assertFalse(SurvivorFollow9582.unitJump9596(Double.NaN, 1.0))
    }

    @Test fun theSeventeenDecemberJumpFiresNoReLookAndOpensNoShadowBuy() {
        SurvivorFollow9582.resetForTest()
        try {
            var fired = 0
            SurvivorFollow9582.onReLook = { _, _ -> fired++ }
            SurvivorFollow9582.onPublished(coin, "QUALIFIED", t0)
            SurvivorFollow9582.onMark(coin, 3.332819693125176E-5, t0 + 1_000, t0 + 1_000, venue)
            assertFalse(SurvivorFollow9582.onMark(coin, 134.4384425, t0 + 5_000, t0 + 5_000, venue))
            assertEquals(0, fired)
            assertEquals("no doubling counted", 0L, SurvivorFollow9582.countsForTest()[2])
            assertTrue(SurvivorFollow9582.line().contains("priceJumps9596=1"))
            assertTrue(SurvivorFollow9582.line().contains("shadowBuys=0"))
            // the jumped price is the new look: a doubling from there is an ordinary re-look
            assertTrue(SurvivorFollow9582.onMark(coin, 270.0, t0 + 9_000, t0 + 9_000, venue))
            assertEquals(1, fired)
        } finally { SurvivorFollow9582.resetForTest() }
    }

    @Test fun anOrdinaryDoublingStillFires() {
        SurvivorFollow9582.resetForTest()
        try {
            var fired = 0
            SurvivorFollow9582.onReLook = { _, _ -> fired++ }
            SurvivorFollow9582.onPublished(coin, "QUALIFIED", t0)
            SurvivorFollow9582.onMark(coin, 0.000004, t0 + 1_000, t0 + 1_000, "pump.curve")
            assertTrue(SurvivorFollow9582.onMark(coin, 0.0000085, t0 + 5_000, t0 + 5_000, "pump.curve"))
            assertEquals(1, fired)
            assertTrue(SurvivorFollow9582.line().contains("priceJumps9596=0"))
        } finally { SurvivorFollow9582.resetForTest() }
    }
}
