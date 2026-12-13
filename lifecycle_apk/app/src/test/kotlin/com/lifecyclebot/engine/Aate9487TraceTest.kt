package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144 as A
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope
import com.lifecyclebot.engine.truth.ExecTrace9087 as X
import com.lifecyclebot.engine.truth.RunnerCapture8017 as R
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.ArrayDeque

class Aate9487TraceTest {
    private fun leg(signature: String, mint: String = "alpha", side: String = "BUY") =
        X.Leg9087(side, mint, "same", "CORE", 1100L, 1.0, 10L, 1000L, 900L).also {
            it.confirmedSignature9278 = signature
            it.confirmMs = 1500L
        }

    @Test fun aFillRecordedBeforeHistoryLoadsIsCountedOnce() {
        val current = ArrayDeque<X.Leg9087>()
        val live = leg("a")
        current.add(live)
        X.mergeHistory9487(listOf(leg("b"), leg("b"), leg("a"), leg("a","beta"),
            leg("a",side="SELL"), leg(""), leg("")),current)
        assertEquals(6,current.size)
        assertSame(live,current.last)
        assertEquals(2,current.count { it.confirmedSignature9278.isBlank() })
        assertEquals(1,current.count { it.confirmedSignature9278 == "b" })
    }

    @Test fun sellReportsBothActionableAndSuccessfulCallTimes() {
        X.resetForTest9087()
        try {
            X.sellTrigger9087("mint","first",1000L)
            X.sellStart9087("mint","Punch","try",1.0,1000L,1100L)
            X.sellStart9087("mint","Punch","retry",1.0,347000L,348000L)
            X.onTx9087("mint","SELL","SUBMIT_ATTEMPTED","PUMP_LOCAL",348700L,"sig")
            X.onTx9087("mint","SELL","CONFIRMED","PUMP_LOCAL",350200L,"sig")
            val s = X.recentLines9087().single()
            assertTrue(s,s.contains("total 349.2s"))
            assertTrue(s,s.contains("firstCall->confirmedCall=346.9s"))
            assertTrue(s,s.contains("confirmedCall->send=0.7s confirmedReason=retry"))
            assertTrue(s,s.contains("mint=mint confirmMs=350200"))
        } finally { X.resetForTest9087() }
    }

    @Test fun aRestartRestoresOnlyAnObservedPeakWithItsOwnBasis() {
        val t = A.fromJson8144(JSONObject().put("mint","m").put("lane","CORE")
            .put("markPx",2.0).put("peakPct",310.0).put("detectedAtMs",1000L))
        assertEquals(0L,R.restorePeak9487(t,2000L))
        val r = R.Run("m","same","CORE",2.0,1000L,"")
        r.peakPct=330.0
        r.peakAtMs=1600L
        val latest = A.fromJson8144(A.toJson8144(R.withObservedPeak9487(t,r)))
        assertEquals(1600L,R.restorePeak9487(latest,2000L))
        assertEquals(330.0,latest.peakPct,0.0)
        assertEquals(0L,R.restorePeak9487(latest,1500L))
        for (other in listOf(t.copy(lane="EXPRESS"),t.copy(mint="n"),t.copy(markPx=1.0),
            t.copy(detectedAtMs=1100L), t.copy(peakPct=400.0)))
            assertSame(other,R.withObservedPeak9487(other,r))
    }

    @Test fun staleTerminalCannotClaimANewRunOnTheSameMint() {
        val r = R.Run("m","same","CORE",2.0,1797164780000L,"")
        val old = Envelope("pid",1795113836693L,-0.01,-14.28,"m","CRYPTO_ALT",mode="LIVE")
        assertFalse(r.closed(old))
        assertFalse(r.held)
        assertTrue(r.closed(old.copy(atMs=1797164778000L,holdingTimeMs=30000L)))
    }
}
