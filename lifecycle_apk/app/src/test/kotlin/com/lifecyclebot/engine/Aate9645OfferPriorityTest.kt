package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9645OfferPriorityTest {
    private val t = 100000L
    private val o = OfferWake9499.Offer("asset", 6L, 2L, t, t + 5000L)
    private fun queue() = OfferWake9499().also { it.start(2L); it.offer(o) }

    @Test fun ordinaryEvidenceIsNeverDelayedAndAnEarlyReviewStillNeedsAnIdleSlot() {
        val q = queue()
        assertNull(q.due(t+249,2,true))
        assertNull(q.due(t+250,2,false))
        assertNull(q.due(t+250,3,true))
        assertEquals(o,q.due(t+250,2,true))
        assertNull(q.due(t+1250,2,true))
        q.gate(o.mint,o.version,2)
        assertFalse(q.current(o,t+1250))
        val regular = o.copy(mint="first",at=t-500,earlyUntil=0)
        val both = queue()
        both.offer(regular)
        assertNull(both.due(t+250,2,true))
        assertEquals(regular,both.due(t+750,2,true))
        assertNull(both.due(t+1250,2,true))
        assertEquals(o,both.due(t+1750,2,true))
        val stale = OfferWake9499().also { it.start(2);it.offer(o.copy(earlyUntil=t+249)) }
        assertNull(stale.due(t+250,2,true))
        assertNotNull(stale.due(t+1250,2))
    }

    @Test fun bypassingAnInvalidHeadNeitherResetsTheClockNorReopensIt() {
        val q=queue()
        val next=o.copy(mint="next",earlyUntil=0)
        q.offer(next)
        val selected=q.due(t+1250,2)!!
        assertFalse(q.notLaunched(selected.copy()))
        assertTrue(q.notLaunched(selected))
        assertFalse(q.notLaunched(selected))
        assertEquals(next,q.due(t+1250,2))
        q.offer(o)
        assertNull(q.due(t+2250,2))
        q.start(3)
        assertFalse(q.notLaunched(next))
        assertFalse(q.current(next,t+2251))
    }

    @Test fun earlyEvidenceMustStillBeCurrentAfterPermitWait() {
        val original = o.copy(earlyUntil=t+300)
        val q = OfferWake9499().also { it.start(2); it.offer(original) }
        assertSame(original,q.due(t+250,2,true))
        assertTrue(q.readyForWorker(original,t+300,false))
        assertFalse(q.readyForWorker(original,t+301,false))
        assertNull(q.due(t+1249,2,true))
        assertSame(original,q.due(t+1250,2,false))
        assertTrue(q.readyForWorker(original,t+1250,false))
        assertFalse(q.readyForWorker(original,t+5001,false))
        val read=File("src/main/kotlin/com/lifecyclebot/engine/truth/AdmissionRunnerTrace8144.kt").readText()
        for (v in listOf("capFact.value == cap","capFact.observedAtMs in 1L..atMs",
            "depthFact.observedAtMs in 1L..atMs","minOf(depthFact.observedAtMs, capFact.observedAtMs)")) assertTrue(v,read.contains(v))
    }

    @Test fun invalidOrStaleInputsCannotTakePriority() {
        fun expiry(cap:Double=10000.0,liq:Double=10001.0,bp:Double=50.0,change:Double=1.0,
                   px:Long=t,b:Long=t,c:Long=t,l:Long=t) = OfferWake9499.priorityUntil(t,cap,liq,bp,change,px,b,c,l)
        assertEquals(t+5000,expiry())
        assertEquals(t+300,expiry(c=t-29700))
        for (bad in listOf(expiry(cap=9999.0),expiry(cap=500001.0),expiry(liq=10000.0),expiry(bp=100.0),
            expiry(change=30.0),expiry(change=0.0),expiry(bp=Double.NaN),expiry(liq=Double.POSITIVE_INFINITY),
            expiry(px=t+1),expiry(b=t-30001),expiry(c=0L),expiry(l=t+1),expiry(px=t-5001))) assertEquals(0L,bad)
        assertTrue(OfferWake9499.earlyLane("EXPRESS","IGNITION",t,t))
        assertFalse(OfferWake9499.earlyLane("TREASURY","IGNITION",t,t))
        assertFalse(OfferWake9499.earlyLane("CORE","UNKNOWN",t,t))
        assertFalse(OfferWake9499.earlyLane("CORE",null,t,t))
        assertFalse(OfferWake9499.earlyLane("CORE","IGNITION",t-1,t))
    }

    @Test fun dispatchStillRequiresTheOriginalElectionAndFullSafetyChecks() {
        val f=File("src/main/kotlin/com/lifecyclebot/engine")
        val service=File(f,"BotService.kt").readText().substringAfter("private fun currentOffer9499(").substringBefore("private fun dispatchHeardNudge9321(")
        for (v in listOf("row.position.isOpen","row.safety.isBlocked","hardBlockReasons.isNotEmpty()","!BotRuntimeController.isLiveGeneration",
            "openOffer9499(wake.mint, wake.version, now)", "if (currentOffer9499(wake, generation))", "idle = available >= 4",
            "if (!queue.notLaunched(wake)) return","fastLaneEvaluate7277(wake.mint")) assertTrue(v,service.contains(v))
        val bridge=File(f,"SpecialistBrainBridge7542.kt").readText()
        assertTrue(bridge.contains("proof.generation == generation && proof.version == version"))
        assertTrue(bridge.contains("OfferWake9499.earlyLane(o.lane, o.firedSetup8535, o.signalAtMs8535, s.evaluatedAtMs)"))
    }
}
