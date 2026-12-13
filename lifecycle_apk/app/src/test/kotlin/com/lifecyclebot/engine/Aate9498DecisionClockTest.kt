package com.lifecyclebot.engine

import com.lifecyclebot.engine.DecisionClock9498.Lot
import com.lifecyclebot.engine.DecisionClock9498.Mark
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class Aate9498DecisionClockTest {
    private val c = DecisionClock9498()
    private val t = 1_900_000_000L
    private val lot = Lot(true,"mint-A","position-A",t-900_000,"LIVE|HOLD:COINEXIT_OWNS_9452:PROTECTIVE_EXIT_STOP_LOSS@QUALITY")
    private fun offer(l: Lot = lot, at: Long = t, source: Long = at, px: Double = 100.0, runner: Boolean = false) =
        c.offer(l,at,at,Mark(px,source),true,runner)

    @Test fun staleOrAmbiguousHoldRemainsVisibleAndDoesNotConsumeTheNextValidMark() {
        assertEquals("NO_CAUSAL_MARK",offer(source=t-557_000))
        assertTrue(c.report().contains("latestLabel=NO_CAUSAL_MARK"))
        assertEquals("NO_CAUSAL_MARK",offer(source=t+1))
        assertEquals("NO_CAUSAL_MARK",offer(source=0))
        assertEquals("NO_CAUSAL_MARK",offer(lot.copy(entry=t-10),source=t-11))
        assertEquals("NO_CAUSAL_MARK",offer(px=Double.NaN))
        assertEquals("MISSING_ID",offer(lot.copy(position="")))
        assertEquals("TRACKED",offer())
        assertEquals("DUPLICATE",offer(at=t+50))
        assertEquals(1,c.due(t+900_000).size)
    }

    @Test fun reentriesAndModesDoNotSilenceOneAnotherAndDistinctRulesSurvive() {
        assertEquals("TRACKED",offer())
        assertEquals("TRACKED",offer(lot.copy(live=false)))
        assertEquals("TRACKED",offer(lot.copy(position="position-B")))
        assertEquals("TRACKED",offer(lot.copy(reasonKey="LIVE|HOLD:COINEXIT_OWNS_9452:DEAD_MONEY_CULL@QUALITY")))
        assertEquals("TRACKED",offer(lot.copy(mint="mint-B"),runner=true))
        assertEquals(4,c.due(t+900_000).size)
        assertEquals(1,c.due(t+3_600_000).size)
        assertNull(DecisionClock9498.mode("unknown"))
        assertNull(DecisionClock9498.mode("SHADOW"))
        assertEquals(false,DecisionClock9498.mode("PaPer"))
        assertEquals(true,DecisionClock9498.mode("LIVE"))
    }

    @Test fun closeDeliveryCannotBorrowNewPricesOrMoveTheHorizon() {
        val sale = lot.copy(entry=0,reasonKey="LIVE|SELL:CLOSE:TRAIL@QUALITY")
        fun add(src: Long) = c.offer(sale,t,t+1_000,Mark(1.0,src),false,false)
        assertEquals("NO_CAUSAL_MARK",add(t+100))
        assertEquals("TRACKED",add(t-1))
        assertEquals("DUPLICATE",add(t-1))
        val due = t+900_000
        val e = c.due(due).single()
        assertEquals(due,e.due)
        assertFalse(c.claim(e,Mark(1.2,due-1),due))
        assertFalse(c.claim(e,Mark(1.2,due+1),due))
        assertFalse(c.claim(e,Mark(1.2,due),due+120_000))
        assertTrue(c.claim(e,Mark(1.2,due+10),due+20))
        assertFalse(c.claim(e,Mark(1.2,due+10),due+20))
    }

    @Test fun simultaneousGradesConsumeOneObservation() {
        offer()
        val e = c.due(t+900_000).single()
        val start = CountDownLatch(1)
        val count = AtomicInteger()
        val threads = List(8) { Thread {
            start.await()
            if (c.claim(e,Mark(1.0,e.due),e.due)) count.incrementAndGet()
        }.apply { start() } }
        start.countDown()
        threads.forEach { it.join() }
        assertEquals(1,count.get())
    }

    @Test fun expirationAndCapacityDoNotManufactureFlatGrades() {
        val one = DecisionClock9498(1)
        fun add(l: Lot) = one.offer(l,t,t,Mark(1.0,t),true,false)
        assertEquals("TRACKED",add(lot))
        assertEquals("FULL",add(lot.copy(position="pos-B")))
        assertTrue(one.due(t+1_800_001).isEmpty())
        assertTrue(one.counts().contains("expired=1 paired=0"))
        repeat(64) { offer(lot.copy(position="reentry-$it")) }
        assertEquals(24,c.report().lines().size)
        assertFalse(c.report().contains("pid=reentry-0 "))
    }

    @Test fun suppressedSplitIsNeverReportedAsAnArmedLock() {
        ExitStyle9175.resetForTests9175()
        try {
            ExitStyle9175.standsAsideForTest9352 = true
            ExitStyle9175.noteAdmit9175("mint-A","MOONSHOT",8.0,t)
            ExitStyle9175.lockAtBuy9175("mint-A",t+1)
            assertFalse(ExitStyle9175.slides9175("mint-A"))
            val report = ExitStyle9175.statusLine9175()
            assertTrue(report.contains("FORECAST_SIDELINED"))
            assertFalse(report.contains("give-back lock armed"))
            assertTrue(report.contains("slideReads=0 forecastStoodAside9352=1"))
        } finally {
            ExitStyle9175.resetForTests9175()
            ExitStyle9175.standsAsideForTest9352 = null
        }
    }
}
