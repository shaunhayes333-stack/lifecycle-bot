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
        fun row(mint:String,y:Float,receipt:String="first") = S.Row9462(FloatArray(45),y,1L,
            S.Observation9465(mint,2L,3L,4L,0,receipt,S.FEATURE_RECIPE_9465,S.TARGET_RECIPE_9465,
                "source","PUMP_SOL",true,DoubleArray(45),0.0,y.toDouble()))
        val first=listOf(row("A",25f),row("B",-12f),row("C",-3f),row("D",10f))
        val ship=first.take(2)
        val big=row("C",9900f,"later")
        fun ok(vararg picks:S.Row9462)=S.improvesByMint9470(picks.toList(),first,ship)
        assertFalse(ok(big))
        assertFalse(ok(first[3],big)) // missed A even with a higher winning count
        assertFalse(ok(row("A",24f,"later"),big))
        assertFalse(ok(first[0],big,big))
        assertFalse(ok(first[0],big,row("other",200f)))
        assertFalse(ok(first[0],row("B",Float.NaN),big))
        assertFalse(ok(first[0],row("B",-13f,"later"),big))
        assertTrue(ok(first[0],big))
        assertTrue(ok(first[0],row("B",25f,"later")))
        assertFalse(ok(first[0],row("B",24f,"later")))
    }

    @Test fun theSaleGapAndPostStopRallyAreDifferentFacts() {
        val stopped=bars(0,10,20,30).also {
            it[1][3]=0.74; it[1][4]=0.74
            it[2][3]=0.60; it[2][4]=0.60
            it[3][2]=100.0
        }
        val exit=requireNotNull(H.exit9470(stopped,0))
        assertEquals(-18.0,exit.lineNet,1e-8)
        assertEquals(-43.0,exit.saleNet,1e-8)
        assertEquals(0.0,exit.peak,0.0)
        assertEquals(1,exit.triggerIndex)
        assertEquals(2,exit.saleIndex)
        assertNull(H.exit9470(stopped.take(2),0))
        assertNull(H.exit9470(listOf(stopped[0],stopped[1],stopped[3]),0))
        assertNull(H.exit9470(bars(0,10,20,30),0))
        assertEquals(-3.0,H.exit9470(bars(0,10,3590),0)!!.saleNet,0.0)
    }

    @Test fun anUnorderedHighAndLowCannotManufactureAnExit() {
        val tape=bars(0,10,20)
        tape[1][2]=1.6; tape[1][4]=1.55
        assertNull(H.exit9470(tape,0))
        tape[1][4]=1.2
        assertEquals(33.0,H.exit9470(tape,0)!!.lineNet,1e-8)
    }

    @Test fun quarterHourKeepsOnlyClosedBucketsOnTheTapeClock() {
        val tape=bars(0,10,890,900,1810)
        assertEquals(3,H.window9470(tape,900000L).size)
    }
}
