package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9146 — the generic sweep take-profit does not fully sell a doctrine-lane runner. */
class Aate9146DoctrineNotSweptTest {
    @Test fun doctrine_lanes_are_declined() {
        assertTrue(RunnerDoctrine8584.profitTakingOwned8630("SHITCOIN"))
        assertTrue(RunnerDoctrine8584.profitTakingOwned8630("EXPRESS"))
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val sweep = ex.substringAfter("private fun trySweepTakeProfitExit(").substringBefore("val tpPct = when {")
        // superseded by V5.0.9175 — read on the position's doctrine lane (ExitStyle9175); was entryLane8630(ts)
        assertTrue(sweep.contains("RunnerDoctrine8584.profitTakingOwned8630(RunnerDoctrine8584.doctrineLane9175(ts))"))
        assertTrue(sweep.contains("SWEEP_TP_DEFERRED_TO_DOCTRINE_9146"))
    }
}
