package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FilterLedger9078
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9078 — each native rule is graded against its lane's own passes on the lane's own exit; a rule proven to refuse
 * winners (100+ coins, mean - SE > 0, at or above the passes in both halves) stands down where 8048 lets a rule adapt,
 * and never for safety, the pool or sellability.
 */
class Aate9078FilterLedgerTest {
    private val f = FilterLedger9078
    private val t0 = 1_800_000_000_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun row(i: Int, lane: String, admitted: Boolean, reason: String, net: Double) =
        "{\"t\":${t0 + i * 60_000L},\"horizonMs\":3600000,\"mint\":\"M$i$reason\",\"lane\":\"$lane\",\"admitted\":$admitted,\"reason\":\"$reason\"," +
            "\"net\":$net,\"cost\":3.0,\"laneExit9077\":{\"basis9286\":1,\"pathBasis9308\":\"OBSERVED_COMPLETION_9308_V1\",\"entryMs9308\":${t0 + i * 60_000L},\"deadlineMs9308\":${t0 + i * 60_000L + 1_200_000L},\"quoteMs9308\":${t0 + i * 60_000L + 60_000L},\"witnessMs9308\":${t0 + i * 60_000L + 60_000L},\"net\":$net,\"kind\":\"TP\",\"heldS\":60,\"resS\":30,\"design\":\"tp30/sl8/20m\"}}"

    @Test fun theReadAndTheBar() {
        val rt = (0 until 120).map { t0 + it * 60_000L }
        val win = (0 until 120).map { if (it % 3 == 0) -10.0 else 15.0 }       // mean +6.7
        val pt = (0 until 60).map { t0 + it * 120_000L }
        val pass = (0 until 60).map { if (it % 2 == 0) -12.0 else 10.0 }      // mean -1
        val r = f.read9078(rt, win, pt, pass)
        assertTrue(r.toString(), f.refusesWinners9078(r))
        assertFalse("99 coins is not enough", f.refusesWinners9078(f.read9078(rt.take(99), win.take(99), pt, pass)))
        // the second half turns: no longer both halves
        val turned = win.mapIndexed { i, v -> if (i >= 60) -8.0 else v }
        assertFalse(f.refusesWinners9078(f.read9078(rt, turned, pt, pass)))
        // the passes do better than the refused coins
        assertFalse(f.refusesWinners9078(f.read9078(rt, win, pt, pass.map { it + 20.0 })))
    }

    @Test fun anAdaptableRuleStandsDownASafetyRuleNever() {
        f.resetForTest9078()
        try {
            for (i in 0 until 120) {
                f.learn9078(row(i, "EXPRESS", false, "NATIVE_NO_CONTINUATION", if (i % 3 == 0) -10.0 else 15.0), load = false)
                f.learn9078(row(i, "EXPRESS", false, "NATIVE_RUG_RISK", 20.0), load = false)
                f.learn9078(row(i, "EXPRESS", false, "NATIVE_MCAP_TOO_LOW", 20.0), load = false)
                if (i % 2 == 0) f.learn9078(row(i, "EXPRESS", true, "NATIVE_READY", if (i % 4 == 0) -12.0 else 10.0), load = false)
            }
            assertTrue(f.refusesWinners9078("NATIVE_NO_CONTINUATION", "EXPRESS", t0))
            assertFalse("safety never stands down", f.refusesWinners9078("NATIVE_RUG_RISK", "EXPRESS", t0))
            assertFalse("a lane's cap scope is a re-tune, not a stand-down", f.refusesWinners9078("NATIVE_MCAP_TOO_LOW", "EXPRESS", t0))
            assertFalse("another lane's record is not this lane's", f.refusesWinners9078("NATIVE_NO_CONTINUATION", "SHITCOIN", t0))
            val line = f.statusLine9078()
            assertTrue(line, line.contains("NO_CONTINUATION n120") && line.contains("STANDS_DOWN") && line.contains("RE-TUNE(not adaptable)"))
            val fixes = ArrayList<DiagnosisBrief8438.Fix8438>()
            f.fixes9078(fixes)
            assertTrue(fixes.any { it.text.startsWith("NATIVE_MCAP_TOO_LOW@EXPRESS") && it.text.contains("re-tune") })
            // one decision per coin
            f.learn9078(row(0, "EXPRESS", false, "NATIVE_NO_CONTINUATION", 99.0), load = false)
            assertTrue(f.statusLine9078().contains("NO_CONTINUATION n120"))
        } finally { f.resetForTest9078() }
    }

    @Test fun wired() {
        assertTrue(src("engine/truth/ResearchRows8877.kt").contains("FilterLedger9078.learn9078(stamped9075)"))
        // superseded by V5.0.9110 — both sites ask on the coin's own market
        assertTrue(src("engine/SpecialistBrainBridge7542.kt").contains("com.lifecyclebot.engine.truth.FilterLedger9078.refusesWinners9078(rule, lane, mint9110 = ts.mint)"))
        assertTrue(src("engine/BotService.kt").contains("com.lifecyclebot.engine.truth.FilterLedger9078.refusesWinners9078(rule, l, mint9110 = mint)"))
        assertTrue(src("engine/TradePath9074.kt").contains("FilterLedger9078.fixes9078(fixes)"))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("FilterLedger9078.statusLine9078()"))
    }
}
