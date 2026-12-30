package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FluidSize9513
import com.lifecyclebot.engine.truth.FluidSize9513.Close9513
import com.lifecyclebot.engine.truth.RunCapture9513
import com.lifecyclebot.engine.truth.RunCapture9513.Run9513
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 14 Dec 22:01 Brisbane (5.0.9511): the route minimum set 73 of 76 live stakes while the growth sizer asked 0, and the
 * owner said "buy size is meant to be fluid not locked". R135 needs a backtest before a binding sizing change, so 9513 runs
 * the fluid rule over the live closes on the phone (STRICT: trade the growth stake or skip; PROBE: the fixed-cost wall when
 * STRICT skips) and prints every run that reached +20 %. SI-01 sold under the green-floor label at -1.6 %; such a sale now
 * carries RED_9513.
 */
class Aate9513FluidSizeTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/$rel").readText()
    private val fixed = 0.000756
    private val solUsd = 57.27

    private fun closes(lane: String, pcts: List<Double>, stake: Double = 0.0515) =
        pcts.mapIndexed { i, p -> Close9513(i.toLong(), lane, stake, stake * p / 100.0, false) }

    @Test fun stakeIsReadBackFromRealisedSolAndPercent() {
        assertEquals(0.05, FluidSize9513.stake9513(-0.005, -10.0), 1e-12)
        assertTrue(FluidSize9513.stake9513(0.0001, 0.2).isNaN())
    }

    @Test fun losingLaneIsSkippedNotPromoted() {
        val ms = closes("MOONSHOT", List(30) { if (it % 5 == 0) 20.0 else -12.0 }).map { FluidSize9513.beforeFixed9513(it, fixed) }
        val s = FluidSize9513.size9513(ms.toDoubleArray(), 0.4365, fixed)
        assertEquals(0.0, s.stakeSol, 0.0)
        assertTrue(s.minSol.isNaN())
    }

    @Test fun provenLaneGetsAStakeAboveItsEconomicMinimum() {
        val ms = closes("QUALITY", List(40) { if (it % 2 == 0) 30.0 else -10.0 }).map { FluidSize9513.beforeFixed9513(it, fixed) }
        val s = FluidSize9513.size9513(ms.toDoubleArray(), 0.4365, fixed)
        assertTrue(s.stakeSol > 0.0)
        assertTrue(s.stakeSol >= s.minSol)
        assertTrue(s.stakeSol <= 0.4365 * 0.30 + 1e-12)
    }

    @Test fun tooLittleHistorySkips() {
        val ms = closes("EXPRESS", List(5) { 40.0 }).map { FluidSize9513.beforeFixed9513(it, fixed) }
        assertEquals(0.0, FluidSize9513.size9513(ms.toDoubleArray(), 0.4365, fixed).stakeSol, 0.0)
    }

    @Test fun replayStrictSkipsALosingRecordAndKeepsTheStart() {
        val rows = closes("MOONSHOT", List(40) { if (it % 5 == 0) 20.0 else -12.0 })
        val r = FluidSize9513.replay9513(rows, fixed, solUsd)!!
        assertEquals(0, r.strictTaken)
        assertEquals(25.0, r.strictEndUsd, 1e-9)
        assertEquals(40, r.probeTaken)
        assertTrue(r.probeEndUsd < 25.0)
        assertTrue(r.probeEndUsd > r.actualEndUsd)   // the small probe loses less than the 0.0515 stake did
    }

    @Test fun replayUsesOnlyEarlierClosesOfTheSameLane() {
        val a = closes("QUALITY", List(20) { if (it % 2 == 0) 30.0 else -10.0 })
        val r = FluidSize9513.replay9513(a, fixed, solUsd)!!
        assertTrue(r.strictTaken in 1..12)   // the first 8 have no history
    }

    @Test fun runsListEveryCloseThatReachedTwentyPercent() {
        val rows = listOf(
            Run9513(3, "MOONSHOT", "AAAAAAAAA", 64.0, 22.0, 0.011, "COINEXIT_9452_RAPID_TRAILING_STOP_123", 600_000, false),
            Run9513(2, "QUALITY", "BBBBBBBBB", 12.0, 8.0, 0.004, "X", 60_000, false),
            Run9513(1, "EXPRESS", "CCCCCCCCC", 140.0, 90.0, 0.046, "MANUAL_SELL", 900_000, true))
        val b = RunCapture9513.block9513(rows)
        assertTrue(b.contains("runs9513 2 closes"))
        assertTrue(b.contains("RAPID_TRAILING_STOP{n=1"))
        assertTrue(b.contains("MANUAL{n=1"))
        assertFalse(b.contains("BBBBBB"))
    }

    @Test fun aRedFloorSaleIsNamedRed() {
        val reason = "COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_1797249328871_42" + RunCapture9513.RED_9513
        assertEquals("PROFIT_LOCK_GREEN_FLOOR_RED", RunCapture9513.family9513(reason))
        assertEquals("PROFIT_LOCK_GREEN_FLOOR", RunCapture9513.family9513(reason.removeSuffix(RunCapture9513.RED_9513)))
    }

    @Test fun wiredIntoTheFloorAndTheMoneyBlock() {
        val lock = src("engine/LiveProfitLock9499.kt")
        assertTrue(lock.contains("key.substringAfterLast('|') + tail9513(afterEntryPct)"))
        assertTrue(lock.contains("honest9513["))
        val money = src("engine/truth/EconomicScorecard9037.kt")
        assertTrue(money.contains("FluidSize9513.block9513("))
        assertTrue(money.contains("RunCapture9513.block9513("))
    }
}
