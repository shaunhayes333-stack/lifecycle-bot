package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneAuthority8577
import com.lifecyclebot.engine.truth.PumpFunCoin9032
import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9456 — target behaviour, not the bot's results: on a runner-doctrine lane the per-coin exit is the loss side and the 9060
 * doctrine ladder and trails sell the green side; an exit that is not running owns nothing; an unread stage is not a "no"; a
 * proven Mayhem coin is refused by the fact.
 */
class Aate9456TargetBehaviourTest {
    @Test fun the_per_coin_exit_on_a_doctrine_lane_is_the_loss_side_only() {
        val stop = CoinExit9452.decideLoss9456(-12.0, 12.0)!!
        assertTrue(stop.first.startsWith("COINEXIT_9452_HARD_STOP_R12_"))
        assertEquals(1.0, stop.second, 0.0)
        assertNull(CoinExit9452.decideLoss9456(-11.9, 12.0))
        assertNull(CoinExit9452.decideLoss9456(30.0, 12.0))    // no half at +2R
        assertNull(CoinExit9452.decideLoss9456(0.0, 12.0))     // no break-even
        assertNull(CoinExit9452.decideLoss9456(Double.NaN, 12.0))
        // the other lanes keep 9452's exit unchanged
        assertEquals(0.5, CoinExit9452.decide9832(24.0, 24.0, 12.0, Double.NaN, false)!!.second, 0.0)
    }

    @Test fun the_doctrine_ladder_and_trails_pass_and_ordinary_profit_exits_do_not() {
        assertTrue(CoinExit9452.doctrineExit9456("SPIKE_CAPTURE_7943_T1_105PCT"))
        assertTrue(CoinExit9452.doctrineExit9456(RunnerDoctrine8584.TRAIL_REASON_8630))
        assertTrue(CoinExit9452.doctrineExit9456("RUNNER_DOCTRINE_LAUNCH_TRAIL_9278"))
        assertTrue(CoinExit9452.doctrineExit9456(RunnerHunter9230.TRAIL_REASON_9230))
        assertFalse(CoinExit9452.doctrineExit9456("TICK_PROFIT_LOCK"))
        assertFalse(CoinExit9452.doctrineExit9456("PEAK_CAPTURE_TRAIL"))
        assertFalse(CoinExit9452.doctrineExit9456("COINEXIT_9452_TAKE_PROFIT_2R_R12_24PCT"))
    }

    @Test fun owning_is_running() {
        val now = 1_800_000_000_000L
        assertTrue(CoinExit9452.running9456(now - 1_000L, now))
        assertTrue(CoinExit9452.running9456(now - CoinExit9452.RUNNING_MS_9456, now))
        assertFalse(CoinExit9452.running9456(now - CoinExit9452.RUNNING_MS_9456 - 1L, now))
        assertFalse(CoinExit9452.running9456(null, now))
    }

    @Test fun an_unread_stage_is_not_a_no_and_mayhem_is_a_fact() {
        assertFalse(LaneAuthority8577.binding8577(LaneAuthority8577.LIVE_STAGE_UNREAD_8711))
        assertTrue(LaneAuthority8577.binding8577("MEME_BUYS_THE_HIGH_8582"))
        assertTrue(LaneAuthority8577.binding8577("SAFETY_REFUSED_8136"))
        assertTrue(LaneAuthority8577.binding8577("PUMP_MAYHEM_REFUSED_9456"))
        assertTrue(PumpFunCoin9032.mayhemFact9456(2.0e9))
        assertFalse(PumpFunCoin9032.mayhemFact9456(1.0e9))
        assertFalse(PumpFunCoin9032.mayhemFact9456(0.0))   // unread supply stays a wait
    }

    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun wired() {
        val ce = src("engine/CoinExit9452.kt")
        assertTrue(ce.contains("val why = (if (doctrine9456) decideDoctrine9915(g, st.peak, st.r, taken, level9915, floor9915, part9915)"))   // V5.0.9915 (R504): the doctrine lane's loss side, then the early lock
        assertTrue(ce.contains("if (passes9452(reason)) return null") && ce.contains("if (!ownsRunning9456(ts) && !pausedHolds9786(ts, reason)) return null"))   // 9786: a pause holds time exits (R249)
        // superseded by V5.0.9809 (R270) — the doctrine still sells the green side, except while the coin's own buyers arrive
        assertTrue(ce.contains("return if (runnerHolds9809(ts)) \"COINEXIT_RUNNER_HOLD_9809\" else null"))
        assertTrue(ce.contains("if (doctrineExit9456(reason) && ladderRides9456(ts)) return runnerHolds9809(ts)"))
        assertFalse(ce.contains("promotedOwns9636"))
        val sc = src("engine/SpikeCapture7943.kt")
        val own = sc.indexOf("CoinExit9452.onMark9452(ts, px, nowMs, sell)")
        // superseded by V5.0.9831 (R288) — every lane's rungs are offered beside the owned exit, as on paper
        assertTrue(sc.indexOf("if (rungMarkAuthoritative8331(ts)) try { onMark(ts, px, sell) } catch (_: Throwable) {}") > own)
        assertTrue(src("engine/LiquidityOwnership8522.kt").contains("return Result(Status.BLOCKED, \"PUMP_MAYHEM_REFUSED_9456\""))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9456."))
        assertTrue(File("../../docs/LOCKED_RULES.md").readText().contains("**Amended 9456:**"))
        assertTrue(File("../ci/locked_rules.json").readText().contains("AMENDED 5.0.9456"))
    }
}
