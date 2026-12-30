package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.VerdictLedger9455
import com.lifecyclebot.engine.truth.VerdictLedger9455.Family9455
import com.lifecyclebot.engine.truth.VerdictLedger9455.Metrics9455
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** V5.0.9455 — one verdict per coin, lane and metric; the measured later no holds; young witnessed launches go hot by coin. */
class Aate9455DecideOnceTest {
    private val mint = "M9455decideOncepump"
    private val now = 1_800_000_000_000L

    @Before fun reset() = VerdictLedger9455.resetForTest9455()

    private fun token(price: Double = 0.001, liq: Double = 5_000.0, v3: Int = 10) =
        TokenState(mint = mint, symbol = "T9455").apply { lastPrice = price; lastLiquidityUsd = liq; lastV3Score = v3 }

    private fun candidate(lane: String = "MOONSHOT", live: Boolean = true) =
        CandidateAdmission8136.Candidate8136(mint = mint, lane = lane, selectedSetup = null, live = live)

    private fun admit() = CandidateAdmission8136.Decision8136(CandidateAdmission8136.Terminal8136.ADMIT, "LANE_AUTHORITY_8577",
        false, null, 5.0, emptyList())

    @Test fun bands_compare_only_what_the_family_judged() {
        assertTrue(VerdictLedger9455.same9455(100.0, 104.9, 0.05))
        assertFalse(VerdictLedger9455.same9455(100.0, 105.1, 0.05))
        assertTrue(VerdictLedger9455.same9455(Double.NaN, 0.0, 0.05))   // unread then and now: unchanged
        assertFalse(VerdictLedger9455.same9455(0.0, 5.0, 0.05))         // unread -> read: changed
        assertTrue(VerdictLedger9455.unchanged9455(Family9455.TIMING, Metrics9455(1.0), Metrics9455(1.04)))
        assertFalse(VerdictLedger9455.unchanged9455(Family9455.TIMING, Metrics9455(1.0), Metrics9455(1.06)))
        assertFalse(VerdictLedger9455.unchanged9455(Family9455.TIMING, Metrics9455(0.0), Metrics9455(0.0)))   // a price must be read
        assertTrue(VerdictLedger9455.unchanged9455(Family9455.SCORE, Metrics9455(1.0, 1_000.0, score = 20.0), Metrics9455(9.0, 1_150.0, score = 23.0)))
        assertFalse(VerdictLedger9455.unchanged9455(Family9455.SCORE, Metrics9455(1.0, 1_000.0, score = 20.0), Metrics9455(1.0, 1_000.0, score = 24.0)))
        assertFalse(VerdictLedger9455.unchanged9455(Family9455.SCORE, Metrics9455(1.0, 1_000.0, score = 20.0), Metrics9455(1.0, 1_200.0, score = 20.0)))
        assertTrue(VerdictLedger9455.unchanged9455(Family9455.ECONOMICS, Metrics9455(1.0, 1_000.0), Metrics9455(2.0, 1_100.0)))
        assertFalse(VerdictLedger9455.unchanged9455(Family9455.ECONOMICS, Metrics9455(1.0, 1_000.0, 0.05), Metrics9455(1.0, 1_000.0, 0.10)))
    }

    @Test fun money_safety_and_not_yet_are_never_a_family() {
        for (r in listOf("SAFETY_REFUSED_8136", "HARD_BLOCK_TOP_HOLDER", "LP_LOCK_BELOW_REQUIRED", "LP_UNREADABLE",
                "DATA_INCOMPLETE_DEFER_8136", "ENTRY_FLOW_UNOBSERVED_8506", "ENTRY_STAGE_UNRESOLVED_8506", "ENTRY_RUG_PRONE_8506",
                "PUMP_MAYHEM_CURVE", "LIVE_STAGE_UNREAD_8711")) assertNull(r, VerdictLedger9455.familyOf9455(r))
        assertEquals(Family9455.TIMING, VerdictLedger9455.familyOf9455("CHASING_SPIKE_8065"))
        assertEquals(Family9455.TIMING, VerdictLedger9455.familyOf9455("ENTRY_NO_RECLAIM_8506"))
        assertEquals(Family9455.TIMING, VerdictLedger9455.familyOf9455("MEME_BUYS_THE_HIGH_8582"))
        assertEquals(Family9455.SCORE, VerdictLedger9455.familyOf9455("GENERIC_SCORE_FLOOR_8136"))
        assertEquals(Family9455.ECONOMICS, VerdictLedger9455.familyOf9455("EXECUTION_ECONOMICS_8136"))
        assertEquals(Family9455.ECONOMICS, VerdictLedger9455.familyOf9455("NET_EDGE_BELOW_2X_COST_8030"))
        assertTrue(VerdictLedger9455.waitIsVerdict9455("NO_RECLAIM"))
        assertTrue(VerdictLedger9455.waitIsVerdict9455("DUMPING"))
        assertFalse(VerdictLedger9455.waitIsVerdict9455("FLOW_UNOBSERVED"))
        assertFalse(VerdictLedger9455.waitIsVerdict9455("STAGE_UNRESOLVED"))
        assertFalse(VerdictLedger9455.waitIsVerdict9455("RUG_PRONE"))
        assertFalse(VerdictLedger9455.waitIsVerdict9455(null))
        val ts = token()
        VerdictLedger9455.noteAdmission9455(mint, "MOONSHOT", "REFUSE", "DATA_INCOMPLETE_DEFER_8136", VerdictLedger9455.metricsOf9455(ts), now)
        VerdictLedger9455.noteAdmission9455(mint, "MOONSHOT", "REFUSE", "SAFETY_REFUSED_8136", VerdictLedger9455.metricsOf9455(ts), now)
        VerdictLedger9455.noteAdmission9455(mint, "MOONSHOT", "DEFER_DATA", "DATA_INCOMPLETE_DEFER_8136", VerdictLedger9455.metricsOf9455(ts), now)
        for (f in Family9455.values()) assertNull(VerdictLedger9455.held9455(mint, "MOONSHOT", f, now))
    }

    @Test fun a_later_measured_no_is_held_and_answered_at_admission_until_the_metric_moves() {
        val ts = token()
        VerdictLedger9455.noteAdmission9455(mint, "MOONSHOT", "ADMIT", "LANE_AUTHORITY_8577", VerdictLedger9455.metricsOf9455(ts), now)
        for (f in Family9455.values()) assertTrue(VerdictLedger9455.held9455(mint, "MOONSHOT", f, now)!!.pass)
        VerdictLedger9455.laterNo9455(mint, "MOONSHOT", Family9455.TIMING, "CHASING_SPIKE_8065", VerdictLedger9455.metricsOf9455(ts), now + 1_000L)
        val held = VerdictLedger9455.held9455(mint, "MOONSHOT", Family9455.TIMING, now + 1_000L)!!
        assertFalse(held.pass)
        assertEquals("CHASING_SPIKE_8065", held.gate)
        assertTrue(VerdictLedger9455.line9455().contains("admissionYesOverruled{TIMING:CHASING_SPIKE_8065=1}"))

        val out = VerdictLedger9455.bindHeldNo9455(ts, candidate(), admit(), now + 2_000L)
        // superseded by V5.0.9461 — the held no is traced on the admit, never a refusal (was REFUSE "HELD_NO_9455_<gate>")
        assertEquals(CandidateAdmission8136.Terminal8136.ADMIT, out.terminal)
        assertTrue(out.trace.any { it.startsWith("heldNoAdvisory9461 family=TIMING gate=CHASING_SPIKE_8065") })
        assertTrue(VerdictLedger9455.line9455().contains("heldNoAnsweredAtAdmission{TIMING:CHASING_SPIKE_8065=1}"))
        // another lane's verdict is its own; paper holds nothing
        assertEquals(CandidateAdmission8136.Terminal8136.ADMIT, VerdictLedger9455.bindHeldNo9455(ts, candidate("EXPRESS"), admit(), now + 2_000L).terminal)
        assertEquals(CandidateAdmission8136.Terminal8136.ADMIT, VerdictLedger9455.bindHeldNo9455(ts, candidate(live = false), admit(), now + 2_000L).terminal)
        // a refusal is never touched
        val refuse = admit().copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE, reason = "X")
        assertEquals("X", VerdictLedger9455.bindHeldNo9455(ts, candidate(), refuse, now + 2_000L).reason)
        // the metric moved past its band: judged afresh
        assertEquals(CandidateAdmission8136.Terminal8136.ADMIT, VerdictLedger9455.bindHeldNo9455(token(price = 0.00106), candidate(), admit(), now + 3_000L).terminal)
        // a held no expires after 5 minutes at an unchanged price
        assertEquals(CandidateAdmission8136.Terminal8136.ADMIT,
            VerdictLedger9455.bindHeldNo9455(ts, candidate(), admit(), now + 1_000L + VerdictLedger9455.TTL_NO_MS_9455 + 1L).terminal)
    }

    @Test fun one_lane_however_it_is_spelled() {
        val ts = token()
        VerdictLedger9455.laterNo9455(mint, "PROJECT_SNIPER", Family9455.SCORE, "CANONICAL_V3_SCORE_FLOOR_7243", VerdictLedger9455.metricsOf9455(ts), now)
        val out = VerdictLedger9455.bindHeldNo9455(ts, candidate("ProjectSniper"), admit(), now + 1_000L)
        // superseded by V5.0.9461 — advisory (was reason "HELD_NO_9455_CANONICAL_V3_SCORE_FLOOR_7243")
        assertTrue(out.trace.any { it.contains("gate=CANONICAL_V3_SCORE_FLOOR_7243") })
        // the score moved 4 points: judged afresh
        assertEquals(CandidateAdmission8136.Terminal8136.ADMIT, VerdictLedger9455.bindHeldNo9455(token(v3 = 14), candidate("ProjectSniper"), admit(), now + 1_000L).terminal)
    }

    @Test fun the_admissions_first_answer_counts_until_its_metric_changes() {
        val ts = token()
        VerdictLedger9455.noteAdmission9455(mint, "MOONSHOT", "ADMIT", "LANE_AUTHORITY_8577", VerdictLedger9455.metricsOf9455(ts), now)
        VerdictLedger9455.noteAdmission9455(mint, "MOONSHOT", "REFUSE", "MEME_BUYS_THE_HIGH_8582", VerdictLedger9455.metricsOf9455(ts), now + 1_000L)
        assertTrue(VerdictLedger9455.held9455(mint, "MOONSHOT", Family9455.TIMING, now + 1_000L)!!.pass)
        VerdictLedger9455.noteAdmission9455(mint, "MOONSHOT", "REFUSE", "MEME_BUYS_THE_HIGH_8582", VerdictLedger9455.metricsOf9455(token(price = 0.0011)), now + 2_000L)
        assertFalse(VerdictLedger9455.held9455(mint, "MOONSHOT", Family9455.TIMING, now + 2_000L)!!.pass)
        assertTrue(VerdictLedger9455.line9455().contains("rejudgedOnChange=1"))
        // the admission's own no is its memo's to repeat, not re-imposed here
        assertEquals(CandidateAdmission8136.Terminal8136.ADMIT, VerdictLedger9455.bindHeldNo9455(token(price = 0.0011), candidate(), admit(), now + 3_000L).terminal)
    }

    @Test fun young_witnessed_pump_launch_goes_hot_whichever_path_heard_it() {
        assertTrue(FreshLaunchIntake8303.youngWitnessed9455(true, now - 1_000L, now))
        assertTrue(FreshLaunchIntake8303.youngWitnessed9455(true, now - 180_000L, now))
        assertFalse(FreshLaunchIntake8303.youngWitnessed9455(true, now - 180_001L, now))
        assertFalse(FreshLaunchIntake8303.youngWitnessed9455(false, now - 1_000L, now))
        assertFalse(FreshLaunchIntake8303.youngWitnessed9455(true, null, now))
        assertFalse(FreshLaunchIntake8303.youngWitnessed9455(true, 0L, now))
        // the 8303 source-keyed exemption is unchanged
        assertFalse(FreshLaunchIntake8303.freshCreate8303("LAUNCH_HEAT_7921", now - 1_000L, now))
        assertTrue(FreshLaunchIntake8303.statusLine8303().contains("hotByCoin9455="))
    }

    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun wired_where_each_metric_is_judged_and_never_overrides_a_measured_no() {
        val adm = src("engine/truth/CandidateAdmission8136.kt")
        val bind = adm.indexOf(".let { VerdictLedger9455.bindHeldNo9455(ts, candidate, it, nowMs) }")
        assertTrue(bind > adm.indexOf(".let { MicroCapHolders9138.gate9138(ts, candidate, it, nowMs) }   // V5.0.9138"))
        val launch = adm.indexOf(".let { LaunchEdge9275.gate9275(ts, candidate, it, nowMs) }")
        val observation = adm.indexOf("ShortObservation9884.review(ts, nowMs)")
        val publish = adm.indexOf("noteDecision8144(ts.mint, candidate.lane, candidate, it, version")
        assertTrue(launch >= 0 && launch < observation && observation < publish)
        assertTrue(bind in 1 until launch)
        assertTrue(adm.contains("VerdictLedger9455.noteAdmission9455(ts.mint, candidate.lane, it.terminal.name, it.reason, VerdictLedger9455.metricsOf9455(ts, it.costSizeSol), nowMs)"))
        val fdg = src("engine/FinalDecisionGate.kt")
        // V5.0.9916 (R406): the floor's later no is still recorded, on the coin's own setup failing to clear it
        assertTrue(fdg.contains("        return fdgOwnSetupClears(candidateAdmission).also { if (!it) floorNo9455(ts, lane, candidateAdmission) }"))
        assertTrue(fdg.contains("\"CANONICAL_V3_SCORE_FLOOR_7243\", com.lifecyclebot.engine.truth.VerdictLedger9455.metricsOf9455(ts))"))
        val edge = src("engine/truth/LiveEdgeGate7877.kt")
        assertTrue(edge.indexOf("VerdictLedger9455.laterNo9455(ts.mint, lane, VerdictLedger9455.Family9455.TIMING,") < edge.indexOf("chaseRefused8065.incrementAndGet()"))
        assertTrue(edge.contains("if (r.startsWith(\"NET_EDGE_\")) try { VerdictLedger9455.laterNo9455(ts.mint, lane, VerdictLedger9455.Family9455.ECONOMICS, r,"))
        assertTrue(src("engine/TradeAuthorizer.kt").contains("com.lifecyclebot.engine.truth.VerdictLedger9455.waitIsVerdict9455(wait)"))
        assertTrue(src("engine/Executor.kt").contains("com.lifecyclebot.engine.truth.VerdictLedger9455.waitIsVerdict9455(entryEvidence7863.wait8506)"))
        assertTrue(src("engine/TradePath9074.kt").contains("VerdictLedger9455.line9455()"))
        assertTrue(src("engine/FreshLaunchIntake8303.kt").contains("count8303(\"FRESH_CREATE_HOT_BY_COIN_9455\")"))
        // the admission's yes never overrides a later measured no (per-coin backtest: those refusals refuse worse coins)
        File("src/main/kotlin/com/lifecyclebot").walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.forEach {
            assertFalse(it.name, it.readText().contains("standsDown9455"))
        }
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9455."))
        assertTrue(File("../ci/locked_rules.json").readText().contains("\"id\": \"R102_DECIDE_ONCE_9455\""))
    }
}
