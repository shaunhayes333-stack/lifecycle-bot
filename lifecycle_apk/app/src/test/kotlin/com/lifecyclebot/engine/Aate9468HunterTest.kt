package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterSelf9462 as S
import com.lifecyclebot.engine.truth.RunnerHunter9230 as H
import com.lifecyclebot.engine.truth.HunterTape9384 as T
import org.junit.Assert.*
import org.junit.Test

class Aate9468HunterTest {
    private fun score(ms: Long) = T.Scored9465(0,0,1.0,true,ms-11000L,decisionMs9465=11000L,observedMs9465=ms)
    private fun bars(vararg times: Int) = times.map { doubleArrayOf(it.toDouble(),1.0,1.0,1.0,1.0) }

    @Test fun observeBeforeEntryEvenWithMissingCandles() {
        val full = bars(0,10,20,30,40,50)
        assertEquals(3,H.entry9468(full,1000L,score(36000L),61000L))
        assertEquals(2,H.entry9468(full,1000L,score(21000L),61000L))
        assertEquals(1,H.entry9468(bars(0,40,50),1000L,score(36000L),61000L))
        assertEquals(-1,H.entry9468(full,1000L,score(51000L),61000L))
        assertEquals(-1,H.entry9468(full,1000L,score(36000L),60999L))
        assertEquals(-1,H.entry9468(full,1000L,score(10999L),61000L))
        assertEquals(-1,H.entry9468(full,1000L,score(36000L).copy(lagMs9461=0L),61000L))
        assertEquals(-1,H.entry9468(bars(0,40,40),1000L,score(36000L),61000L))
    }

    @Test fun oneBigWinCannotBuyAuthorityByLosingCoverageOrHitRate() {
        fun stats(vararg x:Double)=S.stat9462(x.toList())
        val base=stats(-10.0,10.0,25.0,200.0,201.0)
        assertEquals(2,base.won25)
        assertEquals(1,base.won200)
        assertFalse(S.improves9468(stats(25.0,200.0,9900.0),base))
        assertFalse(S.improves9468(stats(-10.0,-5.0,25.0,200.0,9900.0),base))
        assertFalse(S.improves9468(stats(1.0,2.0,3.0,200.0,9900.0),base))
        assertTrue(S.improves9468(stats(1.0,10.0,25.0,200.0,9900.0),base))
    }
}
