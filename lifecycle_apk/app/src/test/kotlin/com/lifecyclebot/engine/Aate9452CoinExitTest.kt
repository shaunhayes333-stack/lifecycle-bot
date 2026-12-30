package com.lifecyclebot.engine

import com.lifecyclebot.engine.CoinExit9452 as C
import com.lifecyclebot.engine.truth.HunterShadow9375 as S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9452 — owner, 12 Dec: "just replace it"; "it needs wins to be double the size of loses". One per-coin exit. */
class Aate9452CoinExitTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    // V5.0.9833 (R289) — every level is the coin's own: no 8 % floor, no 15 % cap, no break-even, no 30 % give-back share.
    @Test fun riskComesFromTheCoinsOwnSwingAndDips() {
        assertEquals(C.R_DEFAULT_PCT_9452, C.risk9832(listOf(1.0, 2.0), Double.NaN), 0.0)       // nothing known yet
        assertEquals("its pre-buy room serves first", 22.0, C.risk9832(listOf(1.0, 2.0), 22.0), 0.0)
        assertNull(C.medianSwing9452(listOf(1.0, 2.0)))
        assertEquals(2.0, C.medianSwing9452(listOf(0.0, 2.0, 0.0, 3.0))!!, 1e-9)    // |d| = 2, 2, 3
        assertEquals("3 x a 1 % swing, no 8 % floor", 3.0, C.risk9832(listOf(0.0, 1.0, 0.0, 1.0, 2.0), Double.NaN), 1e-9)
        // a coin that dipped 25 % from +20 % and climbed back gets that room: 1.2 -> 0.9 -> 1.3
        val dipper = listOf(0.0, 10.0, 20.0, 5.0, -10.0, 5.0, 30.0)
        assertEquals(25.0, C.recoveredDip9832(dipper), 1e-9)
        assertTrue("no 15 % cap", C.risk9832(dipper, Double.NaN) > 25.0)
        assertEquals("never under its own floor", 40.0, C.risk9832(listOf(0.0, 1.0, 0.0, 1.0, 2.0), 40.0), 0.0)
        assertTrue(C.seed9832(listOf(1.0, 0.7, 1.3, 1.2), 1.2) > 30.0)                  // its own minute chart dipped 30 % and recovered
        assertTrue(C.seed9832(listOf(1.0), 1.0).isNaN())
    }

    @Test fun stopThenTheCoinsOwnTrailThenHalfAtTwoR() {
        val r = 10.0
        assertNull(C.decide9832(-9.0, 2.0, r, Double.NaN, false))
        val stop = C.decide9832(-10.0, 2.0, r, Double.NaN, false)!!
        assertTrue(stop.first.startsWith("COINEXIT_9452_HARD_STOP_R10")); assertEquals(1.0, stop.second, 0.0)
        // from +R the line is its peak less R (+12 peak: 1.12 x 0.9 = +0.8 %), not a fixed break-even
        assertNull(C.decide9832(1.0, 12.0, r, Double.NaN, false))
        assertTrue(C.decide9832(0.5, 12.0, r, Double.NaN, false)!!.first.startsWith("COINEXIT_9452_STOP_FLOOR_TRAIL"))
        val take = C.decide9832(20.0, 20.0, r, Double.NaN, false)!!
        assertTrue(take.first.startsWith("COINEXIT_9452_TAKE_PROFIT_LOCK_9915")); assertEquals(0.5, take.second, 0.0)
        assertNull("no second half", C.decide9832(25.0, 25.0, r, Double.NaN, true))
    }

    @Test fun theTrailIsItsOwnSwingLowOrItsPeakLessR() {
        val r = 10.0
        assertNull(C.decide9832(36.0, 50.0, r, Double.NaN, true))                   // 1.5 x 0.9 = +35
        assertTrue(C.decide9832(34.0, 50.0, r, Double.NaN, true)!!.first.startsWith("COINEXIT_9452_STOP_FLOOR_TRAIL"))
        assertTrue("its own last swing low binds first", C.decide9832(39.0, 50.0, r, 40.0, true) != null)
        assertNull(C.decide9832(42.0, 50.0, r, 40.0, true))
        assertEquals(40.0, C.pivotLow9832(listOf(0.0, 30.0, 50.0, 40.0, 55.0), 5.0), 1e-9)
        assertTrue("a dip smaller than its own noise is no swing low", C.pivotLow9832(listOf(0.0, 50.0, 49.0, 55.0), 5.0).isNaN())
    }

    @Test fun theArbiterRanksItsStopsAsHardRiskAndItsTakeAsAProfitSlice() {
        assertEquals(ExitTruthArbiter8144.Rank8144.HARD_LOSS, ExitTruthArbiter8144.rankOf8144(C.decide9832(-12.0, 0.0, 10.0, Double.NaN, false)!!.first))
        assertEquals(ExitTruthArbiter8144.Rank8144.HARD_LOSS, ExitTruthArbiter8144.rankOf8144(C.decide9832(30.0, 50.0, 10.0, Double.NaN, true)!!.first))
        assertEquals(ExitTruthArbiter8144.Rank8144.PROFIT_PARTIAL, ExitTruthArbiter8144.rankOf8144(C.decide9832(21.0, 21.0, 10.0, Double.NaN, false)!!.first))
    }

    @Test fun itHoldsTheOrdinaryLayersAndPassesMoneySafety() {
        for (r in listOf("DEAD_MONEY_CULL_7388", "RAPID_TRAILING_STOP", "THESIS_TIME_STOP_7739_LAUNCH_EARLY_-7PCT", "STRICT_SL_-10",
                "PEAK_CAPTURE_TRAIL_6394_peak9_now2", "CHART_STOP_7950_TOP_MOTIF", "STRUCTURE_STOP_7739_BASE_BREAKOUT_-4PCT",
                com.lifecyclebot.engine.truth.RunnerHunter9230.TRAIL_REASON_9230)) assertFalse(r, C.passes9452(r))
        for (r in listOf("MANUAL", "RUG_DETECTED", "LIQUIDITY_PULL", "HONEYPOT", "RAPID_CATASTROPHE_STOP",
                "LIFECYCLE_STOP_FLOOR_8065_-40PCT", "COINEXIT_9452_HARD_STOP_R10_-10PCT")) assertTrue(r, C.passes9452(r))
    }

    @Test fun halfTakenIsReadFromTheConfirmedSoldShare() {
        assertFalse(C.halfTaken9452(0.0)); assertTrue(C.halfTaken9452(50.0)); assertFalse(C.halfTaken9452(Double.NaN))
    }

    @Test fun theShadowBookGradesItBesideR10() {
        fun bar(t: Int, px: Double) = doubleArrayOf(t * 10.0, px, px, px, px)
        // a run to 2.5x: half at 2R, the rest trails
        val run = listOf(1.0, 1.0, 1.02, 0.99, 1.01, 1.1, 1.25, 1.6, 2.0, 2.5, 2.2, 1.6).mapIndexed { i, x -> bar(i, x) }
        val pc = S.perCoinNet9452(run, 1)
        assertTrue("kept part of the run: $pc", pc > 20.0)
        // a dump: stopped near its own R, never past the 15 % cap by more than one bar's slide
        val dump = listOf(1.0, 1.0, 0.99, 1.0, 0.98, 0.9, 0.85, 0.7, 0.6).mapIndexed { i, x -> bar(i, x) }
        assertTrue(S.perCoinNet9452(dump, 1) > -35.0)
        assertTrue(S.EXITS.last().perCoin && S.EXITS.last().name == "PC9452")
    }

    @Test fun itIsWiredIntoEverySellDoorAndTheRapidMark() {
        val e = src("engine/Executor.kt")
        // The scheduler can own a latched protective stop. Each door must use the
        // current lot's ownership, retain the fallback and still defer ordinary exits.
        fun verifyDoor(method: String, owner: String, prerequisite: String, refusal: String) {
            val start = e.indexOf("private fun $method(")
            assertTrue("missing $method", start >= 0)
            val body = e.substring(start).substringBefore("\n    }")
                .lineSequence().map { it.trim() }.filterNot { it.startsWith("//") }.toList()
            fun line(code: String): Int {
                val at = body.indexOf(code)
                assertTrue("$method missing $code", at >= 0)
                return at
            }
            val owned = line("val $owner = try { CoinExit9452.stopOwned9773(ts, reason) } catch (_: Throwable) { CoinExit9452.ownReason9452(reason) }")
            val guard = line("if (!$owner && (try { CoinExit9452.defer9452(ts, reason) } catch (_: Throwable) { null }) != null) {")
            val lifecycle = line("if (try { LifecycleHold8065.defer8065(ts, reason) } catch (_: Throwable) { null } != null) {")
            val launch = line("if (!$owner && try { LaunchWindow8379.defer8379(ts, reason) } catch (_: Throwable) { null } != null) {")
            assertTrue("$method prerequisite", line(prerequisite) < owned)
            assertEquals("$method ownership immediately before deferral", owned + 1, guard)
            assertTrue("$method hold order", guard < lifecycle && lifecycle < launch)
            assertTrue("$method must return on deferral", refusal in body.subList(guard + 1, lifecycle).takeWhile { it != "}" })
        }
        verifyDoor("requestSellCore7948", "own9452",
            "if (!LiveProfitLock9499.validRequest(ts, reason)) return SellResult.SIGNAL_INVALIDATED",
            """return FullExitRefusal9510.result(ts, SellResult.FAILED_RETRYABLE, "COINEXIT_OWNS_9452")""")
        verifyDoor("doSellCore9510", "own9773", "val checked8521 = freshExitDecision8521(ts, reason)",
            "return SellResult.FAILED_RETRYABLE")
        assertTrue(e.contains("if (try { CoinExit9452.partialHeld9452(ts, reason) } catch (_: Throwable) { false }) {"))
        val core = e.substringAfter("private fun requestSellCore7948(").substringBefore("val bypass7807 = protectiveEmergencyAdmit7807(ts, reason)")
        assertTrue(core.indexOf("CoinExit9452.defer9452(ts, reason)") in 0 until core.indexOf("LifecycleHold8065.defer8065(ts, reason)"))
        val sc = src("engine/SpikeCapture7943.kt")
        assertTrue(sc.indexOf("CoinExit9452.onMark9452(ts, px, nowMs, sell)") in sc.indexOf("LifecycleHold8065.onMark8065(ts, px, nowMs, sell)") until
            sc.indexOf("ScalpExit8351.offer8351(ts, px, nowMs, sell)"))
    }
}
