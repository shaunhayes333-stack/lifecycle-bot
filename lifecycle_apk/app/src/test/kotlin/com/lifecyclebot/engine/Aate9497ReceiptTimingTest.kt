package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExecTrace9087 as Trace
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test

class Aate9497ReceiptTimingTest {
    @Before fun start() = Trace.resetForTest9087()
    @After fun finish() = Trace.resetForTest9087()

    private fun record(mint: String, trigger: Boolean): Trace.Leg9087 {
        val t = 1800000000000L
        if (trigger) Trace.sellTrigger9087(mint, "TRAIL", t)
        Trace.sellStart9087(mint,"T","RUNNER",1.0,t,t+50)
        Trace.onTx9087(mint,"SELL","SUBMIT_ATTEMPTED","JUPITER",t+800,"first")
        Trace.sellStart9087(mint,"T","STOP",1.0,t+20000,t+20000)
        Trace.onTx9087(mint,"SELL","SUBMIT_ATTEMPTED","JUPITER",t+20400,"second")
        Trace.onTx9087(mint,"SELL","CONFIRMED","JUPITER",t+22000,"second")
        return Trace.journalLeg9278(mint,"SELL","second")!!
    }

    @Test fun exactTimelineSurvivesRestartAndTheOlderSignatureDoesNotShortenIt() {
        val leg = record("timing9497",true)
        val image = JSONObject(leg.json())
        val span = Trace.span9497(Trace.readLeg9311(image))!!
        assertEquals(22000L,span.total)
        assertEquals(19950L,span.retry)
        assertEquals(1600L,span.chain)
        image.remove("observedTrigger9497")
        assertNull(Trace.span9497(Trace.readLeg9311(image)))
    }

    @Test fun missingTriggerRemainsUnknownEvenWithAConfirmedSignature() {
        val leg = record("fallback9497",false)
        assertNull(Trace.span9497(Trace.readLeg9311(JSONObject(leg.json()))))
        assertTrue(Trace.recentLines9087().first().contains("origin=CALL_FALLBACK"))
    }
}
