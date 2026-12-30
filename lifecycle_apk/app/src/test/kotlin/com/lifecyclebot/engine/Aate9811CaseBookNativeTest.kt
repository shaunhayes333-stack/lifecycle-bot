package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CaseBook9794
import com.lifecyclebot.engine.truth.NativeCore9765
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9811 (R272) — the case book's nearest named coins, in Rust, are the Kotlin reference's to the coin, off the loop. */
class Aate9811CaseBookNativeTest {
    private fun case(i: Int, f: CaseBook9794.Facts, closedAt: Long, setup: String = "BASE") =
        CaseBook9794.Case("MINT$i", "MOONSHOT", setup, closedAt - 60_000L, f, "P$i", closedAt, (i % 40).toDouble(), (i % 17 - 8).toDouble())

    @Test fun rustAnswersTheSameCoinsAsTheReference() {
        assertTrue(NativeCore9765.loadFileForTest(File("src/main/jniLibs/x86_64/libaate_core.so").absolutePath))
        val rnd = java.util.Random(9811)
        fun v(scale: Double) = if (rnd.nextInt(7) == 0) Double.NaN else if (rnd.nextInt(9) == 0) 0.0 else (rnd.nextDouble() - 0.2) * scale
        val cases = (0 until 600).map { i ->
            val f = if (i % 50 == 0) CaseBook9794.Facts(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN)
                else if (i % 7 == 0) CaseBook9794.Facts(5.0, 3.0, 0.4, 60.0, 4.0)   // ties: the newer close first
                else CaseBook9794.Facts(v(600.0), v(40.0), v(5.0), v(100.0), v(10.0))
            case(i, f, 1_000_000L + (i * 7919L) % 50_000L, if (i % 3 == 0) "OTHER" else "BASE")
        }
        for (setup in listOf("BASE", "OTHER")) {
            val pack = CaseBook9794.pack9811(cases, setup)
            for (q in 0 until 400) {
                val f = if (q % 25 == 0) CaseBook9794.Facts(5.0, 3.0, 0.4, 60.0, 4.0) else CaseBook9794.Facts(v(600.0), v(40.0), v(5.0), v(100.0), v(10.0))
                val now = 1_000_000L + rnd.nextInt(60_000)
                assertEquals("query $q", CaseBook9794.nearest9794(cases, setup, f, now), CaseBook9794.nearestNative9811(pack, f, now))
            }
        }
    }

    @Test fun theBuyDecisionDoesNoUpkeep() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/CaseBook9794.kt").readText()
        assertTrue(src.contains("ensureLoaded(); upkeepBehind9811(nowMs)   // V5.0.9811 (R272) — off the loop; was refresh(nowMs) here"))
        assertTrue(src.contains("val near = nearestNow9811(s, facts, nowMs)"))
    }

    @Test fun cortexSizesNothingFromPooledRecords() {
        val bridge = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TraderSizingBridge6444.kt").readText()
        org.junit.Assert.assertFalse(bridge.contains("Cortex7885.convictionMult("))   // V5.0.9923 (R609)
    }
}
