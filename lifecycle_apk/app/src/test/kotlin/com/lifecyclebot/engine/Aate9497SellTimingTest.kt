package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SellTiming9497
import org.junit.Assert.*
import org.junit.Test

class Aate9497SellTimingTest {
    @Test fun longRetryCannotBeMistakenForTimeOnChain() {
        val t = 1800000000000L
        val span = SellTiming9497.from(true,t,t+317650,t+397147,t+401624,t+449416)!!
        assertEquals(SellTiming9497.Span(317650,79497,4477,47792),span)
        assertEquals(449416L,span.total)
        val resend = SellTiming9497.from(true,t,t+54,t+54,t+19799,t+21633)!!
        assertEquals(SellTiming9497.Span(54,0,19745,1834),resend)
        val brief = SellTiming9497.summary(listOf(span,resend),1,2,3)
        assertTrue(brief.contains("exact=2 within5s=0 callFallback=1 legacyTriggerUnknown=2 incompleteOrInvalid=3"))
        assertTrue(brief.contains("total=449416"))
    }

    @Test fun fallbackLegacyAndOutOfOrderClocksNeverCountAsFast() {
        for (observed in listOf(null,false)) assertNull(SellTiming9497.from(observed,1,1,1,2,3))
        assertNull(SellTiming9497.from(true,0,1,1,2,3))
        assertNull(SellTiming9497.from(true,2,1,1,2,3))
        assertNull(SellTiming9497.from(true,1,3,2,4,5))
        assertNull(SellTiming9497.from(true,1,1,3,2,4))
        assertNull(SellTiming9497.from(true,1,1,1,4,3))
        assertTrue(SellTiming9497.summary(emptyList(),0,3,0).contains("total=-"))
    }
}
