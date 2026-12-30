package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666 as Buyers
import com.lifecyclebot.engine.truth.CandidateAdmission8136 as Admission
import com.lifecyclebot.engine.truth.ChartTurn9727 as Turn
import com.lifecyclebot.engine.truth.TradeTape8100 as Tape
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AateMemeEvidenceWakeTest {
    private val mint = "B".repeat(39) + "pump"
    private val t = 1_798_570_000_000L
    private val reason = "GENERIC_SCORE_FLOOR_8136"

    @Before @After fun reset() {
        Turn.resetForTest()
        Tape.resetForTest8100()
        Buyers.clearForTest()
    }

    private fun buy(i: Int, at: Long, wallet: String = "ABCDE"[i % 5].toString().repeat(43)) {
        Buyers.note(mint, wallet, 1.0, true, at, "swap$i")
        Tape.note8100(mint, 1.0, 1.0, true, at)
    }

    @Test fun aSecondScoreFailureInsideTheWakeCanWaitAgainButCannotDispatchTwice() {
        repeat(3) { buy(it, t - 3000L + it * 1000L) }
        var count = 0
        var clock = t
        Turn.dispatchGreen = { m, w ->
            assertEquals(mint, m)
            count++
            // This is BotService's order. reevaluation returns before the reservation is spent.
            Turn.admitted(m)
            Turn.requestRecheck(m, "CANONICAL_V3_SCORE_FLOOR_7243", clock + 1)
            assertTrue(w.current())
            assertFalse(Turn.onTrade(m, clock + 2))
            w.taken()
        }
        Turn.requestRecheck(mint, reason, t)
        assertFalse(Turn.onTrade(mint, t + 1))
        repeat(Turn.MAX_WAKES + 1) { i ->
            clock = t + 100 + 800L * i
            buy(i + 3, clock)
            assertEquals(i < Turn.MAX_WAKES, Turn.onTrade(mint, clock))
        }
        assertEquals(Turn.MAX_WAKES, count)
    }

    @Test fun nativePressureAndLaunchBreadthWakeWithoutGreen() {
        var dispatched = 0
        Turn.dispatchGreen = { _, w -> dispatched++; w.taken() }
        Turn.refused(mint, Turn.NATIVE_PRESSURE, t)
        assertFalse(Turn.onTrade(mint, t + 2_000L) { _, _ -> false })
        repeat(6) { i -> buy(i, t + 2_001L + i) }
        assertTrue("actual executed pressure is readable", Turn.pressureAvailable(mint, t + 2_010L))
        assertTrue("wakes the normal evaluation even without green", Turn.onTrade(mint, t + 2_010L) { _, _ -> false })
        assertEquals(1, dispatched)
        Turn.refused(mint, "ENTRY_ZONE_WAIT_FOR_DISTINCT_BUYERS:2", t + 3_000L)
        assertFalse("a single burst cannot prove follow-through", Turn.onTrade(mint, t + 4_000L) { _, _ -> false })
        buy(6, t + 4_001L)
        assertTrue("three distinct signed buyers with actual follow-through, no chart condition",
            Turn.onTrade(mint, t + 5_000L) { _, _ -> false })
        assertEquals(2, dispatched)
    }

    @Test fun incompleteDemandDoesNotConsumeTheReadGap() {
        repeat(2) { buy(it, t - 3000L + it * 1000L) }
        Tape.note8100(mint, 1.0, 3.5, false, t - 50)
        Turn.requestRecheck(mint, reason, t)
        var dispatched = 0
        Turn.dispatchGreen = { _, w -> dispatched++; w.taken() }
        buy(2, t + 20)
        assertFalse(Turn.onTrade(mint, t + 20))
        buy(3, t + 21)
        assertTrue(Turn.onTrade(mint, t + 21))
        assertEquals(1, dispatched)
    }

    @Test fun identifyingAnExistingBuyerReopensOnlyItsOwnDecisionAndNeverAddsVolume() {
        buy(0, t - 2100)
        buy(1, t - 1100)
        buy(2, t + 50, "")
        var dispatched = 0
        Turn.dispatchGreen = { _, w -> dispatched++; w.taken() }
        Turn.requestRecheck(mint, reason, t)
        assertFalse(Turn.onTrade(mint, t + 51))
        val lane = "SHITCOIN"
        val missing = listOf("tape:NO_PRINTS")
        val c = Admission.Candidate8136(mint, lane, null, missingInputs = missing)
        Admission.holdDeferForTest8252(mint, lane, missing, t + 51)
        val prior = Admission.coalescedDefer8144(mint, lane, c, 1L, "LIVE", t + 52)!!
        val key = "LIVE|OUTSIDE|$mint|$lane|1"
        val before = Buyers.revision9302(mint)
        Admission.rememberMemo8870(key, c, prior, t + 52)
        fun repair(id: String) = Buyers.identifySignedBuyer(id, "C".repeat(43), "swap2", true, t + 50, t + 53, t + 53, true)
        assertFalse(repair("other"))
        assertNotNull(Admission.memoDecision8870(key, c, t + 52))
        assertTrue(repair(mint))
        assertFalse(repair(mint))
        assertFalse(Turn.onBuyerIdentified(mint, t + 52))
        assertTrue(Turn.onBuyerIdentified(mint, t + 53))
        assertEquals(1, dispatched)
        assertEquals(3, Buyers.read(mint, t + 53)!!.buyTx15s)
        assertNull(Admission.memoDecision8870(key, c, t + 54))
        assertNull(Admission.coalescedDefer8144(mint, lane, c, 1L, "LIVE", t + 54))
        Admission.rememberMemo8870(key, c, prior, t + 54, buyerStamp = before)
        assertNull(Admission.memoDecision8870(key, c, t + 55))
        Admission.evidenceArrived8252(mint, setOf("tape"), t + 56)
    }

    @Test fun scoreReviewIsNeverAnApprovalOrAnAlternativeToSafety() {
        fun op(cause: String) = SpecialistBrainBridge7542.Opinion("SHITCOIN", false, 10, 10, 0.0, cause, "NONE", "e", "x")
        val score = op(SpecialistExecution7948.thresholdFailReason7948("THRESHOLD_FAIL", 10, 20, 30, 20))
        fun review(vararg items: SpecialistBrainBridge7542.Opinion) = SpecialistBrainBridge7542.nativeScoreReview(items.asList())
        assertTrue(review(score))
        assertTrue(review(score.copy(lane = "MOONSHOT", reason = "score_19_below_30_(base=30)")))
        assertFalse(review(score.copy(gradeable = false)))
        assertFalse(review(score.copy(authoritative = false)))
        assertFalse(review(score, score.copy(eligible = true)))
        assertFalse(review(op("MCAP_TOO_LOW"), op("HARD_SAFETY"), op("LIQ_UNHYDRATED_DEFER")))
        assertFalse(review(op(SpecialistExecution7948.thresholdFailReason7948("THRESHOLD_FAIL", 30, 20, 10, 20))))
    }
}
