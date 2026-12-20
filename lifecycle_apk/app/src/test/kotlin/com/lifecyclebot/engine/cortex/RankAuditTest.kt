package com.lifecyclebot.engine.cortex

import org.junit.Assert.*
import org.junit.Test

class RankAuditTest {
    @Test fun orderCannotDecideAnInversion() {
        val x = List(10) { if (it < 5) 0.0 else 1.0 }
        val y = listOf(10.0,9.0,8.0,7.0,-50.0,1.0,2.0,3.0,4.0,5.0)
        for (v in listOf(y, y.take(5).reversed() + y.drop(5).reversed()))
            assertArrayEquals(doubleArrayOf(3.0,-3.2), RankAudit.fifths(x,v),1e-10)
    }
    @Test fun exactCutAndMissingPairs() {
        val x = (0..9).map { it.toDouble() }
        assertArrayEquals(doubleArrayOf(8.5,0.5), RankAudit.fifths(x,x),0.0)
        assertTrue(RankAudit.fifths(x,x.drop(1)).all { it.isNaN() })
        assertTrue(RankAudit.fifths(x,x.drop(1) + Double.NaN).all { it.isNaN() })
        assertArrayEquals(doubleArrayOf(4.5,4.5), RankAudit.fifths(List(10){0.0},x),0.0)
    }
}
