package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerModel8861
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9167 — the runner learner fits both targets (doubled before the stop, and what the trade banked) and keeps the one
 * whose validation picks banked more: a coin that doubles then gives it back is not a runner.
 */
class Aate9167RunnerTargetTest {
    private val M = RunnerModel8861

    @Test fun theTargets() {
        val x = DoubleArray(M.FEATURES_8861.size)
        val gaveBack = RunnerModel8861.Row("A", 1L, x, true, -15.0, false)
        val ran = RunnerModel8861.Row("B", 1L, x, true, 2_400.0, false)
        assertEquals(1.0, M.y9167(gaveBack, RunnerModel8861.Target9167.DOUBLED), 0.0)
        assertEquals(-0.15, M.y9167(gaveBack, RunnerModel8861.Target9167.BANKED), 1e-12)
        assertEquals("one 25x coin cannot be the whole fit", 5.0, M.y9167(ran, RunnerModel8861.Target9167.BANKED), 0.0)
        assertEquals(-1.0, M.y9167(RunnerModel8861.Row("C", 1L, x, false, Double.NaN, false), RunnerModel8861.Target9167.BANKED), 0.0)
    }

    @Test fun theDeviceKeepsTheTargetWhosePicksBankedMore() {
        // one feature marks coins that double and keep running (+300 %), another coins that double and give it all back (-15 %)
        val rows = List(600) { i ->
            val x = DoubleArray(M.FEATURES_8861.size)
            when (i % 5) {
                0 -> { x[0] = 3.0; RunnerModel8861.Row("R$i", 1_000_000L + i * 60_000L, x, true, 300.0, false) }
                1 -> { x[1] = 3.0; RunnerModel8861.Row("G$i", 1_000_000L + i * 60_000L, x, true, -15.0, false) }
                else -> RunnerModel8861.Row("L$i", 1_000_000L + i * 60_000L, x, false, -20.0, false)
            }
        }
        val chosen = M.choose9167(rows.subList(0, 400), rows.subList(400, 600), 0L)
        assertNotNull(chosen)
        assertEquals(RunnerModel8861.Target9167.BANKED, chosen!!.second)
    }

    @Test fun theLiveModelAndItsTestUseTheChosenTarget() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerModel8861.kt").readText()
        assertTrue(src.contains("val qt = try { choose9167(train, valid, nowMs) }"))
        assertTrue(src.contains("val mt = fit9167(testTrain, nowMs, target9167)"))
        assertTrue(src.contains("val m = fit9167(rows, nowMs, target9167)"))
    }

    @Test fun armingReadsOnlyTheRecordGradedAtOneLatency() {
        M.resetForTest8861()
        repeat(3) { M.note9167(28_000L, 50.0, true) }
        M.note9167(28_000L, -20.0, false)
        assertTrue(M.forwardLine9167().contains("at 28s picks n3/+50.0"))
        M.note9167(15_000L, -10.0, true)   // a run at another latency starts the record again
        assertTrue(M.forwardLine9167(), M.forwardLine9167().contains("at 15s picks n1/-10.0"))
        val p = RunnerModel8861.Record().also { it.add(12.5); it.add(-3.0) }
        val a = RunnerModel8861.Record().also { it.add(1.0) }
        val back = M.dec9167(M.enc9167(15_000L, p, a))!!
        assertEquals(15_000L, back.first); assertEquals(2, back.second.n); assertEquals(9.5, back.second.sum, 1e-12); assertEquals(1, back.third.n)
        assertEquals(null, M.dec9167("garbage"))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerModel8861.kt").readText()
        assertTrue(src.contains("armed = proves8861(picks9167)   // V5.0.9167"))
        assertTrue(src.contains("note9167(delay, r.net, pk9167)"))
        assertTrue("the evidence carries the one-latency record", src.contains("Triple(picks9167.n, picks9167.exBest, picks9167.se)"))
        M.resetForTest8861()
    }
}
