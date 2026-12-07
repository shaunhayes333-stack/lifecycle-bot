package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.*
import org.junit.Assert.*
import org.junit.Test

class Aate9136RunnerTargetsTest {
    @Test fun tailStaysOpenPastTenfoldAndKeepsTheStopOrder() {
        val windows = RunnerWindows9098()
        val at = 100_000L
        fun mark(delta: Long, price: Double) = NativeZoneSequence9058.Mark("mint","venue",6,at+delta,at+delta,price,"chain")
        windows.enroll(RunnerWindows9098.Decision("CORE",at,mark(0,1.0),5000,20.0,2.0,doubleArrayOf(1.0)))
        for ((delta, price) in listOf(5000L to 1.0,6000L to 1.28,7000L to 12.0,8000L to 102.0))
            windows.mark(mark(delta,price),at+delta)
        assertTrue(windows.active("mint"))
        windows.mark(mark(9000,0.70),at+9000)
        val labels = windows.drain().single().row.labels
        assertArrayEquals(intArrayOf(1,1,0,1,1,0,1,1,0),labels.copyOfRange(18,27))
        val legacy = "2|100000|105000|20.0|2.0|106000|1|1000|0|106000|0|0|0|0|0|106000|1"
        val restored = RunnerTargetPath9049.unpack(legacy,at,at+5000)!!
        assertEquals(legacy,restored.pack())
        assertEquals(18,restored.labels9098(5000).size)
    }

    @Test fun grossTwentyFiveNeedsCostsCovered() {
        val path = CatchHead9069.Path9069(27.0,-1.0,-1.0,26.0,3.0)
        assertEquals(false,CatchHead9069.caught9069(path,15.0))
        assertEquals(23.0,CatchHead9069.value9069(path,15.0)!!,0.0)
    }

    @Test fun deadlineAndBacklogBothGetService() {
        val clock = HeardClock9075
        val now = 200000L
        clock.resetForTest9075()
        try {
            val older = "A".repeat(32)
            val other = "B".repeat(32)
            val early = "C".repeat(32)
            clock.heard9075(older,now-17000,"PRINT")
            clock.heard9075(other,now-16000,"CREATE")
            clock.heard9075(early,now-4000,"CREATE")
            val events = mutableListOf<String>()
            clock.nudge9079 = { events.add(it.mint); it.finish9321(true) }
            clock.sweep9075(now,force=true)
            assertEquals(listOf(early,older),events)
        } finally { clock.resetForTest9075() }
    }
}
