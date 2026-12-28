package com.lifecyclebot.engine
import com.lifecyclebot.engine.truth.RunnerChart9521 as R
import org.junit.Test
import org.junit.Assert.*

class ChartCheck {
    private val start = 1797000000000L
    private fun from(lag: Long): R.Chart {
        fun p(sec: Int, price: Double): R.Print {
            val t = start + sec * 1000L
            return R.Print(t, price, true, 0.2, if (lag < 0) 0L else t + lag)
        }
        return R.fold("MINT", listOf(p(0,1.0), p(5,1.0), p(7,5.0)), 0L, start + 20000L)!!
    }
    @Test fun backfillIsTapeOnly() {
        val c = from(-1)
        assertEquals(5.0, c.runX, 0.0)
        assertTrue(R.row(c).contains("runClock=NO_LIVE_PRINT"))
    }
    @Test fun firstBucketCanStartBeforeFiveSeconds() {
        val c = from(999)
        assertEquals(5, c.runLowSec)
        assertTrue(R.row(c).contains("runClock=OVERLAPS_5S_BOUNDARY"))
    }
    @Test fun noPairIsNotAForwardMove() {
        val tape = listOf(R.Print(start, 1.0, true, 0.2, start))
        val bar = R.Print(start + 6000, 1.0, true, 0.2, start + 6000)
        fun row(t: List<R.Print>) = R.row(R.fold("MINT", t, 0L, start + 20000L)!!)
        assertTrue(row(tape).contains("runClock=NO_BAR"))
        assertTrue(row(tape + bar).contains("runClock=NO_RISE"))
    }
    @Test fun exactBoundaryDoesNotProveExecution() {
        assertTrue(R.row(from(0)).contains("runClock=AFTER_OR_AT_5S"))
    }
}
