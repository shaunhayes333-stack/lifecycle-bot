package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607 as Chart
import com.lifecyclebot.engine.truth.ChartDirection9607.Read9607
import com.lifecyclebot.engine.truth.ChartDirection9607.State9607
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Owner, 23 Dec 22:26: a live buy also waits on a red or stalled chart read from polled prices or two trades. His own buys, by coin. */
class Aate9705SteadyChartTest {
    private fun polled(state: State9607, s: Double, l: Double, n: Int) = Read9607(state, s, l, 60_000L, n)
    private fun tape(state: State9607, s: Double, l: Double, n: Int, ageMs: Long = 5_000L) = Read9607(state, s, l, 60_000L, n, Chart.TAPE_SOURCE_9609, ageMs)
    private fun wait(r: Read9607, high: Double, old: Boolean) = Chart.wait9607(r, high, -1L, old)

    @Test fun theFiveLosersWait() {
        assertEquals("BOND", Chart.RED_REASON_9607, wait(polled(State9607.RED, -13.2, -13.2, 8), 0.82, true))
        assertEquals("Hatchroom", Chart.HIGH_REASON_9607, wait(polled(State9607.MIXED, 0.0, 2.9, 8), 1.00, true))
        assertEquals("ELON", Chart.HIGH_REASON_9607, wait(polled(State9607.MIXED, -16.4, 0.2, 7), 1.00, true))
        assertEquals("SON", Chart.HIGH_REASON_9607, wait(polled(State9607.MIXED, 0.0, 8.3, 5), 1.00, true))
        assertEquals("Monkey", Chart.HIGH_REASON_9607, wait(tape(State9607.MIXED, 0.0, 0.0, 2), 1.04, true))
    }

    @Test fun theBuysThatPaidAreStillBought() {
        assertNull("QBOBO +53.9 %", wait(tape(State9607.GREEN, 35.6, 35.6, 143), 1.12, false))
        assertNull("flatcoin +14.8 %", wait(tape(State9607.MIXED, -2.4, 17.3, 297), 0.92, false))
        assertNull("OIAIAIIAI +2.4 %", wait(tape(State9607.GREEN, 4.8, 4.8, 2), 1.00, true))
        assertNull("ZEPE +3.0 %, 25 minutes old", wait(polled(State9607.RED, -7.1, -15.4, 18), 0.82, false))
    }

    @Test fun aLaunchAndAThinOrStaleReadStillNeverWait() {
        assertNull("a launch's polled marks", wait(polled(State9607.MIXED, 0.0, 0.0, 12), 1.0, false))
        assertNull("a launch's two prints", wait(tape(State9607.RED, -30.0, -30.0, 2), 0.5, false))
        assertNull("four polled prices", wait(polled(State9607.RED, -9.0, -9.0, 4), 0.5, true))
        assertNull("a quiet tape", wait(tape(State9607.RED, -9.0, -9.0, 2, 61_000L), 0.5, true))
        assertNull("no chart", wait(polled(State9607.UNREAD, Double.NaN, Double.NaN, 9), 1.0, true))
        assertNull("the second look seconds after it cleared", Chart.wait9607(polled(State9607.MIXED, 0.0, 2.0, 8), 1.0, 4_000L, true))
    }

    @Test fun theAdmissionAsksForAProvenAge() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText().substringAfter("fun liveWait9607(")
        assertTrue(src.contains("AdmissionBirth8144.provenMinAgeMs8144(ts, nowMs)"))
        assertTrue(src.contains("wait9607(read, share, clearedAgo, old)"))
    }
}
