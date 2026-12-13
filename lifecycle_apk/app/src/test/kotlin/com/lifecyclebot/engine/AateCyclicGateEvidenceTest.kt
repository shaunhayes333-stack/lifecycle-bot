package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class AateCyclicGateEvidenceTest {
    @Test fun aLiveRefusalCannotReportProceedToFdg() {
        val x = CyclicGateEvidence()
        assertEquals("blocked_unverified",x.action("UNKNOWN",false))
        assertEquals("blocked_missing_provider",x.action("PROVIDER_UNAVAILABLE",false))
        assertEquals("hard_reject",x.action("CONFIRMED_FALSE",false))
        assertEquals("continue_lane_checks",x.action("UNKNOWN",true))
        assertEquals("continue_lane_checks",x.action("CONFIRMED_TRUE",true))
    }

    @Test fun rolesBooksClocksAndGenerationsRemainSeparate() {
        val x = CyclicGateEvidence()
        x.record("Coin", true, "native", 7, 100, 99, "UNKNOWN", false)
        x.record("Coin", false, "native", 7, 101, 99, "UNKNOWN", true)
        x.record("Coin", true, "native", 7, 98, 92, "CONFIRMED_TRUE", true)
        x.record("Coin", true, "probe", 7, 102, 99, "PROVIDER_UNAVAILABLE", false)
        val text = x.report(7)
        assertTrue(text.contains("LIVE role=native at=100 priceAt=99 evidence=UNKNOWN action=blocked_unverified"))
        assertTrue(text.contains("PAPER role=native at=101 priceAt=99 evidence=UNKNOWN action=continue_lane_checks"))
        assertTrue(text.contains("LIVE role=probe at=102"))
        assertFalse(text.contains("at=98"))
        assertFalse(x.report(8).contains("mint="))
    }

    @Test fun historyStaysBoundedAndCannotMergeCaseVariants() {
        val x = CyclicGateEvidence(2)
        for (m in listOf("old","MINT","mint")) x.record(m,true,"native",1,100,0,"UNKNOWN",false)
        assertFalse(x.report(1).contains("mint=old "))
        assertTrue(x.report(1).contains("mint=MINT "))
        assertTrue(x.report(1).contains("mint=mint "))
    }
}
