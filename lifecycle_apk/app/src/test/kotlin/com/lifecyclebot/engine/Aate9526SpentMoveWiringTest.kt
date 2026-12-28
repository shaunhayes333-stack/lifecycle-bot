package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FormingRunProof9302
import com.lifecyclebot.engine.truth.LiveEdgeGate7877
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import com.lifecyclebot.engine.truth.SpentMove9526
import com.lifecyclebot.engine.truth.StrategyMove8153
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Wiring for 5.0.9526: the mandate-minus-run cut is a graded door, and R13's trial fills on a live phone. */
class Aate9526SpentMoveWiringTest {
    private fun src(path: String) = File("src/main/kotlin/com/lifecyclebot/$path").readText()
    private val at = 1_800_000_000_000L
    private val due = at + FormingRunProof9302.DUE_MS
    private val lane = "MOONSHOT"

    @Before fun reset() = PerCoinTruth9256.resetForTest9256()
    @After fun cleanup() = PerCoinTruth9256.resetForTest9256()

    private fun mint(i: Int): String {
        val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        var n = i
        var suffix = ""
        while (n > 0) { suffix = alphabet[n % 58] + suffix; n /= 58 }
        return "1".repeat(31) + suffix
    }

    private fun path(start: Long, exit: Double) = listOf(
        start + 5_000L to 1.0, start + 20_000L to exit, start + 30 * 60_000L + 5_000L to exit)

    @Test
    fun one_read_carries_the_move_after_the_cut_and_the_move_before_it() {
        // a launch with thin history: lane mandate 30 %, already +70 % off its low and at its high
        val cut = StrategyMove8153.expected8153(30.0, null, false, null, 0, Double.NaN, Double.NaN, 6.2, freshLaunch = true,
            inLaunchWindow8418 = true, runupFromHourLowPct8529 = 70.0, roomToHourHighPct8529 = 0.0)
        assertEquals("MANDATE", cut.basis); assertEquals(0.0, cut.expectedGrossPct, 1e-9)
        assertEquals(30.0, cut.uncutGrossPct, 1e-9)
        // a first-block base (run under the documented bar) was never cut: both numbers agree
        val base = StrategyMove8153.expected8153(30.0, null, false, null, 0, Double.NaN, Double.NaN, 6.2, freshLaunch = true,
            inLaunchWindow8418 = true, runupFromHourLowPct8529 = 5.0, roomToHourHighPct8529 = 1.0)
        assertEquals(30.0, base.expectedGrossPct, 1e-9); assertEquals(base.expectedGrossPct, base.uncutGrossPct, 1e-9)
        // a read on the coin's own hour keeps its cut and still shows what it was before
        val range = StrategyMove8153.expected8153(45.0, 36.0, true, null, 0, Double.NaN, Double.NaN, 6.0, freshLaunch = false,
            runupFromHourLowPct8529 = 30.0, roomToHourHighPct8529 = 2.0)
        assertEquals("RANGE", range.basis); assertEquals(6.0, range.expectedGrossPct, 1e-9); assertEquals(36.0, range.uncutGrossPct, 1e-9)
        // a move built by hand has nothing cut
        assertEquals(12.0, StrategyMove8153.Move8153(12.0, "STRATEGY", false).uncutGrossPct, 1e-9)
    }

    @Test
    fun the_cut_is_a_record_door_and_the_cost_doors_are_still_never_record_doors() {
        assertEquals(SpentMove9526.DOOR_9526, PerCoinTruth9256.door9256(SpentMove9526.DOOR_9526))
        assertTrue(SpentMove9526.DOOR_9526 in PerCoinTruth9256.RECORD_DOORS_9256)
        assertEquals(null, PerCoinTruth9256.door9256("CANDIDATE_ADMISSION_8136_EXECUTION_ECONOMICS_8136"))
        assertEquals(null, PerCoinTruth9256.door9256("SAFETY_REFUSED_8136"))
        // no app in a test process: the door binds, so every existing test keeps the cut
        assertTrue(PerCoinTruth9256.binds9256(SpentMove9526.DOOR_9526, mint(7), lane, at))
    }

    @Test
    fun sealed_spent_receipt_is_separate_from_signal_learning() {
        val admission = src("engine/truth/RunnerAdmission8180.kt")
        assertTrue(admission.contains(".withSpentInput9529("))
        assertTrue(admission.contains("if (mode != \"LIVE\") null else try {"))
        assertTrue(admission.contains("SpentMove9526.freeze9529(mode, mint, k.substringAfterLast('|'), candidateVersion, d.chosenSetup,"))
        val live = src("engine/AICrossTalk.kt").substringAfter("internal fun bindLanded(")
            .substringBefore("internal fun recordStampedEntryOutcome(")
        assertTrue(live.contains("p.lane == ticket.canonicalLane"))
        assertTrue(live.contains("p.candidateVersion == ticket.candidateVersion && p.atMs <= ticket.createdAt"))
        assertTrue(live.contains("p.expectedGrossPct, p.costPct, p.basis, p.spentInput9529"))
        val record = live.indexOf("SpentMove9526.record9529(")
        assertTrue(record >= 0 && record < live.indexOf("lotCredits.bind("))
    }

    @Test
    fun the_spent_read_retains_negative_proof_but_never_grants_the_target() {
        val net = src("engine/truth/NetEdge8030.kt")
        val body = net.substringAfter("private fun spentCutGraded9526(").substringBefore("private val moves8153")
        assertTrue(body.contains("if (pos == null || !costPct.isFinite()) return read"))
        assertTrue(body.contains("SpentMoveDecision9527.cutDecides9527(read, costPct, margin, positionKnown = true)"))
        assertTrue(body.contains("PerCoinTruth9256.bindingState9527(SpentMove9526.DOOR_9526, ts.mint, l, nowMs, setup)"))
        assertTrue(body.contains("LaneGrade9077.DESIGNS_9077.containsKey(l)"))
        assertTrue(body.contains("SpentMove9526.note9526(ts.mint, ts.symbol, l, pos.first, pos.second, read.uncutGrossPct, read.expectedGrossPct,"))
        assertTrue(body.contains("SpentMoveDecision9527.shadowGross9529(read, proof)"))
        assertTrue(body.contains("shadowGross9529 = shadowGross"))
        assertTrue(body.contains("if (!proof.binds) {"))
        assertFalse(body.contains("read.copy("))
        assertFalse(src("engine/truth/SpentMoveDecision9527.kt").contains("expectedGrossPct = read.uncutGrossPct"))
        assertTrue(body.contains("} catch (_: Throwable) { read }"))
        assertTrue(net.contains("val m = spentCutGraded9526(ts, lane, setup, costPct, read, pos8529, nowMs)"))
        // the read is taken once: no second pass over the coin for the uncut number
        val move = net.substringAfter("fun executableMove8153(").substringBefore("private fun spentCutGraded9526(")
        assertEquals(1, Regex("StrategyMove8153\\.expectedFromToken8153\\(").findAll(move).count())
        assertFalse(move.contains("StrategyMove8153.expected8153("))
        assertFalse(move.contains("LanePlaybook7907.selectedRecord8153("))
        assertTrue(move.indexOf("StrategyMove8153.expectedFromToken8153(") < move.indexOf("spentCutGraded9526("))
        assertTrue(src("engine/truth/StrategyRunner8153.kt").contains("return m.copy(expectedGrossPct = left, uncutGrossPct = m.expectedGrossPct)"))
        assertTrue(src("engine/TradePath9074.kt").contains("com.lifecyclebot.engine.truth.SpentMove9526.line9526()"))
        // both refused-coin rows carry the coin's own facts at the decision, in the decision-census shape
        assertTrue(body.contains("costPct, true, nowMs, PerCoinBind9520.Facts9526(ts.lastPrice, ts.lastLiquidityUsd, ts.lastMcap,"))
        assertTrue(src("engine/BotService.kt").contains("com.lifecyclebot.engine.truth.PerCoinBind9520.Facts9526(ts.lastPrice, ts.lastLiquidityUsd, ts.lastMcap,"))
    }

    @Test
    fun a_live_refused_forming_coin_is_measured_as_a_shadow_member_and_gets_no_pass_itself() {
        repeat(100) { i ->
            assertFalse("the refused coin is not passed", LiveEdgeGate7877.formingRunTrial9302(mint(i + 1), lane, at, paper = false, forming = true))
        }
        // the same coin refused again does not vote twice
        assertFalse(PerCoinTruth9256.noteFormingShadow9526(mint(1), lane, at + 600_000L))
        assertFalse("unfinished horizons cannot establish proof",
            LiveEdgeGate7877.formingRunTrial9302(mint(250), lane, due - 1, paper = false, forming = true))
        PerCoinTruth9256.gradeDue9256(due) { _, a, _ -> path(a, 1.2) }
        assertFalse("a lane's measured record never passes a live coin by itself (R304)",
            LiveEdgeGate7877.formingRunTrial9302(mint(251), lane, due, paper = false, forming = true))
        assertTrue("the coin's own run now passes it",
            LiveEdgeGate7877.formingRunTrial9302(mint(253), lane, due, paper = false, forming = true, coinOwn = true))
        assertFalse("another lane has no trial of its own",
            LiveEdgeGate7877.formingRunTrial9302(mint(252), "CORE", due, paper = false, forming = true))
    }

    @Test
    fun shadow_members_that_lost_on_their_own_prints_never_prove_the_pass() {
        repeat(100) { i -> LiveEdgeGate7877.formingRunTrial9302(mint(i + 1), lane, at, paper = false, forming = true) }
        PerCoinTruth9256.gradeDue9256(due) { _, a, _ -> path(a, 0.8) }
        assertFalse(LiveEdgeGate7877.formingRunTrial9302(mint(251), lane, due, paper = false, forming = true))
    }

    @Test
    fun a_coin_that_is_not_forming_or_not_in_a_listed_lane_is_never_enrolled() {
        assertFalse(LiveEdgeGate7877.formingRunTrial9302(mint(1), lane, at, paper = false, forming = false))
        assertFalse(LiveEdgeGate7877.formingRunTrial9302(mint(1), "SHITCOIN", at, paper = false, forming = true))
        assertTrue("neither call enrolled it", PerCoinTruth9256.noteFormingShadow9526(mint(1), lane, at))
        assertFalse(PerCoinTruth9256.noteFormingShadow9526(mint(2), "SHITCOIN", at))
    }

    @Test
    fun the_R304_amended_pass_rule_uses_only_the_coins_own_run() {
        val gate = src("engine/truth/LiveEdgeGate7877.kt")
        // R304 explicitly superseded pooled proof; retain the negative and positive controls above.
        assertTrue(gate.contains("laneListed && forming && (paper || coinOwn)"))
        assertFalse(gate.contains("laneListed && forming && (paper || proven)"))
        assertTrue(gate.contains("ChartDirection9607.runNow9840(ts, nowMs)"))
        assertTrue(LiveEdgeGate7877.formingRunPasses9257(true, true, true, false))
        assertFalse(LiveEdgeGate7877.formingRunPasses9257(true, true, false, false))
        assertTrue(LiveEdgeGate7877.formingRunPasses9257(true, true, false, true))
        assertFalse(LiveEdgeGate7877.formingRunPasses9257(false, true, false, true))
        assertTrue(gate.contains("if (paper) PerCoinTruth9256.noteFormingPass9302(mint, lane, nowMs, true) else PerCoinTruth9256.noteFormingShadow9526(mint, lane, nowMs)"))
        assertTrue(gate.contains("} else if (!paper) {"))
        assertTrue(gate.contains("PerCoinTruth9256.noteFormingShadow9526(mint, lane, nowMs)"))
    }
}
