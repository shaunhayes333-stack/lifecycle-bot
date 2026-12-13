package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248 as E
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch

class Aate9470GradeTest {
    @Test fun distinctSetupsModesAndModelsCannotConsumeEachOthersClock() {
        E.resetForTest9248()
        try {
            val mint="A".repeat(44)
            val at=1700000000000L
            E.record9248(mint,"CORE",1.0,at,"A","LIVE","v1")
            E.record9248(mint,"CORE",1.0,at+1,"B","LIVE","v1")
            E.record9248(mint,"CORE",1.0,at+2,"A","PAPER","v1")
            E.record9248(mint,"CORE",1.0,at+3,"A","LIVE","v2")
            E.record9248(mint,"CORE",1.0,at+4,"A","LIVE","v1")
            val clocks=mutableListOf<Long>()
            E.gradeDue9248(E.pathEnd9308(at)+10L) { _, from, _ -> clocks.add(from); null }
            assertEquals((at..at+3L).toList(),clocks)
        } finally { E.resetForTest9248() }
    }

    @Test fun sameDecisionConcurrentReceiptsProduceOneOriginalClockPerLane() {
        E.resetForTest9248()
        try {
            val mint = "X".repeat(43)
            val at = 1700000000000L
            val start = CountDownLatch(1)
            val threads = List(8) { Thread {
                start.await()
                repeat(20) { E.record9248(mint, "CORE", 13.0, at) }
            }.apply { start() } }
            start.countDown()
            threads.forEach { it.join() }
            E.record9248(mint,"EXPRESS",12.0,at+1L)
            E.record9248(mint,"CORE",13.0,0L)
            E.record9248(mint,"CORE",13.0,Long.MAX_VALUE)
            val clocks=mutableListOf<Long>()
            E.gradeDue9248(E.pathEnd9308(at)-1L) { _, from, _ -> clocks.add(from); null }
            assertTrue(clocks.isEmpty())
            assertTrue(E.statusLine9248().contains("pending=2 "))
            E.gradeDue9248(E.pathEnd9308(at)+1L) { _, from, _ -> clocks.add(from); null }
            assertEquals(listOf(at,at+1L),clocks.sorted())
            assertTrue(E.statusLine9248().contains("pending=0 "))
        } finally { E.resetForTest9248() }
    }
}
