package com.lifecyclebot.engine
import com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144.GateWitness
import org.junit.Test
import org.junit.Assert.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask

class GateWitnessTest {
    @Test fun staleEvidenceCannotReturnAfterAllowOrSameGateRetry() {
        val w = GateWitness()
        val a = w.begin("REFUSED")
        val b = w.begin("REFUSED")
        w.complete(b, "second")
        w.complete(a, "first")
        assertEquals("second", w.snapshot().evidence)
        w.begin(null)
        w.complete(b, "old")
        assertEquals("", w.snapshot().gate)
        assertEquals("", w.snapshot().evidence)
    }

    @Test fun interruptedLookupNeverReusesAnotherLanesEvidence() {
        val w = GateWitness()
        w.complete(w.begin("A"), "proofA")
        w.begin("B")
        val r = w.snapshot()
        assertEquals("B", r.gate)
        assertEquals("", r.evidence)
    }

    @Test fun concurrentFirstVerdictNeverMixesLaneAndReason() {
        repeat(100) {
            val w = GateWitness()
            val start = CountDownLatch(1)
            val tasks = listOf("A", "B").map { lane ->
                FutureTask<Unit> { start.await(); w.first(lane, false, lane) }.also { Thread(it).start() }
            }
            start.countDown()
            tasks.forEach { it.get() }
            val r = w.snapshot()
            assertTrue(r.lane in setOf("A", "B"))
            assertEquals("REFUSED:" + r.lane, r.verdict)
            w.first("OTHER", true, null)
            assertEquals(r.lane, w.snapshot().lane)
            assertEquals(r.verdict, w.snapshot().verdict)
        }
    }
}
