package com.lifecyclebot.engine

import com.lifecyclebot.v3.scoring.MoonshotTraderAI
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * V5.0.9944 (R938) — owner 31 Dec: "you don't treat a 2k market cap fresh launch like you treat a coin at 2 million".
 * 5.0.9902: 15 MOONSHOT runners scored 21 = 18 (cap under $10k) + 3 (depth under $3k) at their first look.
 */
class Aate9944MoonshotStageTest {
    private val m = MoonshotTraderAI

    @Test fun capPointsReadWhereTheCoinSitsInItsOwnStage() {
        assertEquals("a $2,000 launch is early in its stage", 25, m.capPoints9944(2_000.0))
        assertEquals(25, m.capPoints9944(80_000.0))
        assertEquals("early in $100k-$500k", 22, m.capPoints9944(150_000.0))
        assertEquals(15, m.capPoints9944(400_000.0))
        assertEquals("early in $500k-$2M (its old $2.5M-$4M band lay outside its stage)", 20, m.capPoints9944(700_000.0))
        assertEquals(12, m.capPoints9944(1_500_000.0))
        assertEquals(25, m.capPoints9944(2_000_000.0))
    }

    @Test fun depthIsReadAgainstTheCoinsOwnCap() {
        assertEquals("FpC2Ng $1,094 / $4,379", 20, m.depthPoints9944(1_094.0, 4_379.0))
        assertEquals("MIL $253 / $1,647", 20, m.depthPoints9944(253.0, 1_647.0))
        assertEquals("HbRcia $173 / $1,983", 14, m.depthPoints9944(173.0, 1_983.0))
        assertEquals("Adobmp $130 / $8,230", 3, m.depthPoints9944(130.0, 8_230.0))
        assertEquals("a $2M coin with $300k is read the same way", 20, m.depthPoints9944(300_000.0, 2_000_000.0))
        assertEquals("unread", 3, m.depthPoints9944(Double.NaN, 4_000.0))
    }
}
