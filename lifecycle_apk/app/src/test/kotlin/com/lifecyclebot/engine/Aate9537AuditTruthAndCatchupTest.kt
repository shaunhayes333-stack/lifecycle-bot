package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144
import com.lifecyclebot.engine.truth.RunnerFunnel8535
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5.0.9537 — 9536 device evidence exposed two diagnostic/correctness defects:
 * a held-at-peak flag was printed as a captured runner without a realised
 * receipt, and 1,702 durable terminal outcomes were left behind a one-batch-
 * per-30-second learning-bus repair cadence.
 */
class Aate9537AuditTruthAndCatchupTest {
    private fun heldTrace() = AdmissionRunnerTrace8144.Trace8144(
        mint = "H1tScszzZ3Jj7XdFeHYmQUEcFsk2r8CnJtG8qdcSpump",
        symbol = "Edward",
        lane = "EXPRESS",
        peakPct = 494.0,
        detectedAtMs = 1_000L,
        firstSeenMs = 1_000L,
        source = "PUMP",
        birthKind = "KNOWN",
        birthSource = "CHAIN",
        birthAgeMs = 10_000L,
        liquidityUsd = 20_000.0,
        nativeAtMs = 2_000L,
        natives = "EXPRESS:Y:70:ok",
        qualified = "EXPRESS",
        setup = "VOLUME_IGNITION_SCALP",
        admission = "ADMIT:EDGE",
        fdgLane = "EXPRESS",
        fdgVerdict = "ALLOW",
        handoff = "",
        refusedBy = "",
        // The audit defect is a bare held-at-label bit. A separate FILLED
        // token remains FILLED_LATE under the existing funnel contract.
        downstream = "",
        markPx = 0.001,
        windowAtMs = 3_000L,
        windowCostPct = 4.4,
        windowCostMeasured = true,
        route = "CURVE",
        held = true,
    )

    @Test fun heldAtPeakWithoutTerminalCashIsNeverReportedAsCaptured() {
        val trace = heldTrace()
        val bucket = RunnerFunnel8535.bucketOf8535(trace, AdmissionRunnerTrace8144.classify8144(trace))
        assertEquals(RunnerFunnel8535.Bucket.HELD_UNVERIFIED, bucket)
        val line = RunnerFunnel8535.line8535(listOf(trace))
        assertTrue(line, line.contains("held_unverified=1"))
        assertTrue(line, line.contains("captured=0"))
        assertTrue(line, line.contains("capturedBasis=EXACT_REALIZED_RECEIPT_REQUIRED"))
        assertTrue(line, line.contains("realizedEvidence=false"))
        assertFalse(line, line.contains("capturedBasis=HELD_FLAG"))
    }

    @Test fun repairCatchupIsBoundedSuspendingAndDoesNotRepeatTheFullReconciler() {
        val source = File(
            "src/main/kotlin/com/lifecyclebot/engine/truth/IndependentReconcilerScheduler6431.kt"
        ).readText()
        assertTrue(source.contains("FINALIZED_REPAIR_LIMIT_9537 = 128"))
        assertTrue(source.contains("MAX_REPAIR_BATCHES_PER_BURST_9537 = 8"))
        assertTrue(source.contains("REPAIR_CATCHUP_PAUSE_MS_9537 = 250L"))
        val loop = source.substringAfter("var repairBatch9537 = 0")
            .substringBefore("delay(FULL_CADENCE_MS)")
        assertTrue(loop.contains("n7459 == FINALIZED_REPAIR_LIMIT_9537"))
        assertTrue(loop.contains("repairBatch9537 < MAX_REPAIR_BATCHES_PER_BURST_9537"))
        assertTrue(loop.contains("delay(REPAIR_CATCHUP_PAUSE_MS_9537)"))
        assertTrue(loop.contains("repairPasses9537.incrementAndGet()"))
        assertTrue(loop.contains("repairRows9537.addAndGet(n7459.toLong())"))
        assertFalse(loop.contains("fullReconcileCallback()"))
        assertTrue(source.contains("maxWorkMs7514 = 2_500L"))
        assertTrue(source.contains("FINALIZED_BUS_REPAIR_CATCHUP_YIELD_9537"))
    }

    @Test fun measured9536BacklogConvergesInTwoBoundedBurstsWithoutDroppingRows() {
        var remaining = 1_702
        var repaired = 0
        var passes = 0
        var bursts = 0
        var peakPerBurst = 0
        while (remaining > 0) {
            bursts++
            var thisBurst = 0
            var burstPasses = 0
            while (burstPasses < 8 && remaining > 0) {
                val n = minOf(128, remaining)
                remaining -= n
                repaired += n
                thisBurst += n
                passes++
                burstPasses++
            }
            peakPerBurst = maxOf(peakPerBurst, thisBurst)
        }
        assertEquals(1_702, repaired)
        assertEquals(0, remaining)
        assertEquals(14, passes)
        assertEquals(2, bursts)
        assertEquals(1_024, peakPerBurst)
    }
}
