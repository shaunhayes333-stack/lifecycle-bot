package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9495PairedDisplayTest {
    private val d = RunnerDoctrine8584

    @Test fun cardReadsCannotArmOrSellAndDoNotBorrowAnotherWindow() {
        val key = "9495-single-" + System.nanoTime()
        fun observe(at: Long, pct: Double) = d.trailDue8759(key, "EXPRESS", pct, 40.0, at)
        fun read(at: Long, pct: Double) = d.pairedText9495(key, at, pct, 40.0, 20.0, .55)
        assertNull(read(1000,40.0))
        assertFalse(observe(1000,40.0))
        repeat(8) { assertEquals("trail awaiting pair",read(1000,40.0)) }
        assertFalse(observe(1000,40.0))
        assertFalse(observe(2000,3.0))
        assertFalse(observe(3000,2.0))
        assertEquals("trail awaiting pair",read(3000,2.0))
        assertNull(read(3000,3.0))
        assertNull(read(4000,2.0))
        assertNull(d.pairedText9495("$key-new",3000,2.0,40.0,20.0,.55))
    }

    @Test fun twoHighsConfirmAndOnlyTwoDistinctLowsTrigger() {
        val key = "9495-confirmed-" + System.nanoTime()
        fun mark(at: Long, v: Double) = d.trailDue8759(key,"EXPRESS",v,40.0,at)
        assertFalse(mark(1000,40.0))
        assertFalse(mark(2000,40.0))
        assertEquals("trail +12%",d.pairedText9495(key,2000,40.0,40.0,20.0,.55))
        assertFalse(mark(3000,1.0))
        repeat(3) { assertEquals("trail +12%",d.pairedText9495(key,3000,1.0,40.0,20.0,.55)) }
        assertFalse(mark(3000,1.0))
        assertTrue(mark(4000,0.5))
    }

    @Test fun noFutureOrExpiredPairAndRespectRiderArm() {
        for (rider in listOf(false,true)) {
            val k="9495-window-"+System.nanoTime()
            val arm=if (rider) 100.0 else 25.0
            d.trailDue8759(k,"EXPRESS",40.0,40.0,1000,arm)
            d.trailDue8759(k,"EXPRESS",40.0,40.0,32000,arm)
            assertEquals(if (rider) "trail from +100%" else "trail awaiting pair",
                d.pairedText9495(k,32000,40.0,40.0,20.0,.55))
            assertNull(d.pairedText9495(k,1000,40.0,40.0,20.0,.55))
        }
    }

    @Test fun cardAndPopoutHaveTheSameQuoteAndNoStaticLiveLock() {
        val ui=File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        val pop=File("src/main/kotlin/com/lifecyclebot/ui/MemePositionPopout.kt").readText()
        assertEquals(2,ui.split("doctrineLockText8979(ts, gainPct, kotlin.math.max(pos.peakGainPct, gainPct), view8078)").size-1)
        assertTrue(pop.contains("lockText8979(t, pnlPct, peak, view8078)"))
        assertTrue(ui.contains("if (pos.isPaperPosition && pos.peakGainPct >= 10.0)"))
        assertTrue(ui.contains("livePeak9495(pos.isPaperPosition, pos.peakGainPct)"))
    }
}
