package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HolderReadQueue9882
import com.lifecyclebot.engine.truth.BuyTradeReads9760
import com.lifecyclebot.engine.truth.BuyTradeReads9760.Turn
import org.junit.Assert.*
import org.junit.Test

class Aate9882ProofQueueAndFlowTest {
    private data class Job(val mint: String) : Runnable { override fun run() {} }

    @Test fun liveProofSurvivesScanFloodAndEarlierScanIsPromoted() {
        val priority = mutableSetOf("live")
        val evicted = mutableListOf<String>()
        val q = HolderReadQueue9882(3, { (it as Job).mint in priority }, { evicted += (it as Job).mint })
        assertTrue(q.offer(Job("scan1"))); assertTrue(q.offer(Job("live"))); assertTrue(q.offer(Job("scan2")))
        repeat(100) { assertTrue(q.offer(Job("flood$it"))) }
        assertEquals("live", (q.poll() as Job).mint)
        assertFalse("live" in evicted)
        priority += "flood99"
        q.promote { (it as Job).mint == "flood99" }
        assertEquals("flood99", (q.poll() as Job).mint)
    }

    @Test fun saturatedQualifiedQueueRejectsInsteadOfDroppingQualifiedWork() {
        val q = HolderReadQueue9882(2, { (it as Job).mint.startsWith("live") }, { fail("qualified proof discarded") })
        assertTrue(q.offer(Job("live1"))); assertTrue(q.offer(Job("live2")))
        assertFalse(q.offer(Job("scan")))
        assertFalse(q.offer(Job("live3")))
        assertEquals(setOf("live1", "live2"), q.map { (it as Job).mint }.toSet())
    }

    @Test fun completedOrdinaryPositiveReadAllowsOneQualifiedEscalationButNotUnboundedRetries() {
        val r = BuyTradeReads9760(perMin = 1, workers = 1, buyingPerMin = 1)
        assertEquals(Turn.START, r.ask("candidate", 1_000L))
        r.finish("candidate", 1_100L, 2)
        assertEquals(Turn.WAITING, r.ask("candidate", 1_200L))
        assertEquals(Turn.START, r.ask("candidate", 1_200L, buying = true))
        r.finish("candidate", 1_300L, 4)
        assertEquals(Turn.WAITING, r.ask("candidate", 1_400L, buying = true))
        assertEquals(Turn.FULL, r.ask("other", 1_400L, buying = true))
    }

    @Test fun quietAndFailedAnswersAreNotFabricatedIntoDemand() {
        val r = BuyTradeReads9760(perMin = 3)
        assertEquals(Turn.START, r.ask("quiet", 1_000L))
        r.finish("quiet", 1_100L, 0)
        assertEquals(Turn.WAITING, r.ask("quiet", 1_200L, buying = true))
        assertEquals(Turn.START, r.ask("failed", 1_000L))
        r.finish("failed", 1_100L, -1)
        assertEquals(Turn.FULL, r.ask("failed", 1_200L, buying = true))
    }
}
