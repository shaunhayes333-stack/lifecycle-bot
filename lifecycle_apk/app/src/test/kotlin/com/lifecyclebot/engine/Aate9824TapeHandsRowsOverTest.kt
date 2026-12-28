package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerChart9521
import com.lifecyclebot.engine.truth.RunnerChartStore9521
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9824 (R146 changed) — the tape's writer hands each trade row it inserted to the runner chart recorder, which folds them in
 * insert order into the same per-coin counts its rescan built: a coin's run read from handed rows is the run the same prints give
 * one by one, and the rescan reads only the rows that were in the tape when the process began.
 */
class Aate9824TapeHandsRowsOverTest {
    @Test fun handedRowsCountAsTheTapesOwnPrints() {
        val rnd = java.util.Random(9824)
        val t0 = 1_800_000_000_000L
        val mints = listOf("9824A1pump", "9824B2pump")
        val ref = mints.associateWith { RunnerChart9521.Watch(t0) }
        var t = t0
        repeat(5_000) {
            t += rnd.nextInt(800)
            val m = mints[rnd.nextInt(2)]
            val p = 1e-7 * (1.0 + rnd.nextDouble() * 9.0)
            RunnerChartStore9521.onRow9824(m, t, p)
            ref.getValue(m).noteSpan(1, t, t, p, p, p, p)
        }
        RunnerChartStore9521.onRow9824("", t, 1.0); RunnerChartStore9521.onRow9824("9824A1pump", 0L, 1.0)
        RunnerChartStore9521.onRow9824("9824A1pump", t, Double.NaN)   // none of these is a print
        RunnerChartStore9521.drainLive9824()
        for (m in mints) {
            val (n, run) = RunnerChartStore9521.counted9824(m)!!
            assertEquals(ref.getValue(m).n, n)
            assertEquals(ref.getValue(m).run, run, 0.0)
        }
    }

    @Test fun theRescanStopsWhereTheHandedRowsBegin() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerChartStore9521.kt").readText()
        assertTrue(src.contains("val end = if (live >= 0L) minOf(maxRowid, live) else maxRowid"))
        val hour = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchHour8628.kt").readText()
        assertTrue(hour.contains("if (ins9824.executeInsert() > 0L) handed9824.add(w)"))
        // handed only once the batch is committed
        assertTrue(hour.indexOf("for (w in handed9824)") > hour.indexOf("} finally { store.endTransaction() }"))
    }
}
