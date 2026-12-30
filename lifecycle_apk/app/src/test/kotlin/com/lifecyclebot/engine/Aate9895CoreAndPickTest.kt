package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * V5.0.9895 — the owner's three answers of 30 Dec 2026 ("1 yes 2 it should wait 3 yes own score"):
 *  R942 CORE takes a green pump.fun coin under $69k on its own eligible read, and stops yielding to a lane the gate refused;
 *  R20 / R281 a sniper-heavy launch waits for its snipers' exit (the code since 9823; R20's words follow it);
 *  R943 a hunter pick earns its passes on its own score (Aate9727BaseAndPickTest).
 */
class Aate9895CoreAndPickTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun coreOwnsAGreenCurveCoinOnlyOnItsOwnEligibleRead() {
        val lec = src("engine/LaneEntryContract6342.kt")
        assertTrue(lec.contains("if (onCurve && !(lane == \"CORE\" && coreGreenOnCurve9895(ts))) return false"))
        val green = lec.substringAfter("internal fun coreGreenOnCurve9895(").substringBefore("/** MINT_ROUTE placeholder")
        assertTrue(green.contains("if (core == null || !core.authoritative || !core.eligible) return false"))
        assertTrue(green.contains("ChartDirection9607.readOf9608(ts, nowMs).green"))
        // QUALITY stays off curve coins (7388).
        assertTrue(lec.contains("if (lane == \"QUALITY\" || lane == \"CORE\") {"))
    }

    @Test fun coreStopsYieldingToALaneTheGateRefusedOnItsOwnJudgement() {
        val bridge = src("engine/SpecialistBrainBridge7542.kt")
        assertTrue(bridge.contains("if (o.authoritative && o.eligible && !refusedOnOwnJudgement9895(ts.mint, o.lane, now)) s.add(o)"))
        assertTrue(bridge.contains("return !SpecialistOwnership7951.refusalIsJudgement8136(why, fdg = true)"))
        // A lane-strategy refusal is not a token verdict: CORE no longer yields to it. A token verdict or a wall still binds.
        val o = SpecialistOwnership7951
        assertFalse(o.refusalIsJudgement8136("CANDIDATE_ADMISSION_8136_LIVE_NO_NAMED_SETUP_9742", fdg = true))
        assertTrue(o.refusalIsJudgement8136("CANDIDATE_ADMISSION_8136_SAFETY_REFUSED_8136", fdg = true))
        assertTrue(o.refusalIsJudgement8136("LIQUIDITY_TOO_THIN", fdg = true))
        // The rescue note says what CORE does now.
        assertFalse(src("engine/SpecialistElection8136.kt").contains("CORE and CYCLIC have no per-token buy block"))
    }

    @Test fun aSniperHeavyLaunchWaitsAndTheRuleLineSaysSo() {
        val edge = src("engine/truth/LaunchEdge9275.kt")
        assertTrue(edge.contains("terminal = CandidateAdmission8136.Terminal8136.DEFER_DATA, reason = REASON_SNIPERS_WAIT_9820"))
        assertTrue(edge.contains("it waits for their exit and buys when buyers win with the price held"))
        assertFalse(edge.contains("\"snipers hold under \${MAX_SNIPER_PCT_9275.toInt()}%"))
    }

    @Test fun aHunterPickEarnsOnItsOwnScoreNotThePooledBook() {
        val hunter = src("engine/truth/RunnerHunter9230.kt")
        val earned = hunter.substringAfter("fun earnedFire9727(").substringBefore("private fun activePick9311(")
        assertTrue(earned.contains("return pick.shadow9377 == null && ownScore9561(pick.score)"))
        assertFalse(earned.contains("pairedProves9231"))
    }
}
