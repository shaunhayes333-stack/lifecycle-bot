package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.ReadyPocket9161
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9178 — a coin carrying the measured READY pocket has its LP lock / ownership answered by the pocket's record (bank:
 * LP read 0 % n569 +37.7 %, unread n613 +44.8 %, rugs inside); the admission's probe sees the answered LP verdict (only the
 * LP-state record files it raw); live, a 15-minute label record no longer outranks the model's forecast of a loss.
 */
class Aate9178PocketLpAndForecastLossTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val coin = "4tE4fQb2C4pFRG4H3SrfjKY3kUkEWUqN5GETbrrLmeta"
    private fun r(s: LiquidityOwnership8522.Status, reason: String) = LiquidityOwnership8522.Result(s, reason, "detail")

    @Before fun reset() { ReadyPocket9161.resetForTests9161() }
    @After fun clean() { ReadyPocket9161.resetForTests9161() }

    @Test fun theLockAndTheOwnershipProofAreAnsweredForACarriedCoin() {
        val lock = r(LiquidityOwnership8522.Status.BLOCKED, "LP_LOCK_BELOW_REQUIRED_8522")
        val unlocked = r(LiquidityOwnership8522.Status.BLOCKED, "LP_UNLOCKED_CONFIRMED_8522")
        val pending = r(LiquidityOwnership8522.Status.PENDING, "LP_OWNERSHIP_PROOF_PENDING_8522")
        // superseded by V5.0.9185 — the pocket answers no LP door; was assertTrue(answersLpPure9178(x, true))
        for (x in listOf(lock, unlocked, pending)) {
            assertFalse(ReadyPocket9161.answersLpPure9178(x, true))
            assertFalse("not carried", ReadyPocket9161.answersLpPure9178(x, false))
        }
        assertFalse("an authority is never answered", ReadyPocket9161.answersLpPure9178(r(LiquidityOwnership8522.Status.BLOCKED, "BUY_FINAL_AUTHORITY_ACTIVE_8522"), true))
        assertFalse(ReadyPocket9161.answersLpPure9178(r(LiquidityOwnership8522.Status.PROVEN, "LP_OWNERSHIP_PROVEN_8522"), true))
        val now = System.currentTimeMillis()
        assertSame("not carried: unchanged", lock, ReadyPocket9161.answerLp9178(lock, coin, now, raw = false))
        ReadyPocket9161.carryForTest9177(coin, now)
        ReadyPocket9161.venueForTest9184(coin, 4.0)   // V5.0.9184 — the LP is answered on a venue other than PumpSwap
        assertSame("the LP-state record's own probe files it raw", lock, ReadyPocket9161.answerLp9178(lock, coin, now, raw = true))
        // superseded by V5.0.9185 — was PROVEN / LP_REASON_9178 / LP_PENDING=1
        assertSame("carried: the LP door stands", pending, ReadyPocket9161.answerLp9178(pending, coin, now, raw = false))
        assertFalse(ReadyPocket9161.statusLine9161().contains("LP_PENDING="))
    }

    @Test fun anAdmissionHeldOnlyByTheLpBandIsAnswered() {
        val band = listOf("LP only 0% locked — EXTREME RUG RISK, devs can pull liquidity instantly")
        assertTrue(ReadyPocket9161.lpBandOnly9178(band))
        assertFalse(ReadyPocket9161.lpBandOnly9178(band + "Mint authority active"))
        assertFalse(ReadyPocket9161.lpBandOnly9178(emptyList()))
        val now = System.currentTimeMillis()
        val refusal = "HARD_BLOCK:LP only 0% locked — EXTREME RUG RISK"
        assertEquals("not carried", refusal, ReadyPocket9161.answerLpBand9178(refusal, band, coin, now))
        ReadyPocket9161.carryForTest9177(coin, now)
        ReadyPocket9161.venueForTest9184(coin, 4.0)   // V5.0.9184 — the LP is answered on a venue other than PumpSwap
        assertEquals("superseded by V5.0.9185 — carried: the LP band stands (was assertNull)", refusal, ReadyPocket9161.answerLpBand9178(refusal, band, coin, now))
        assertEquals("another hard reason still refuses", refusal, ReadyPocket9161.answerLpBand9178(refusal, band + "Mint authority active", coin, now))
        assertEquals("TOP_HOLDER_CONCENTRATION", ReadyPocket9161.answerLpBand9178("TOP_HOLDER_CONCENTRATION", band, coin, now))
        assertNull(ReadyPocket9161.answerLpBand9178(null, band, coin, now))
    }

    @Test fun liveSpecificPerTokenProofOutranksAggregateForecast9651() {
        val e = CandidateAdmission8136.Evidence8136(CandidateAdmission8136.KIND_SETUP, "PULLBACK", 60, 9.0, 1.0)
        val trace = mutableListOf<String>()
        assertSame("per-token supported proof outranks aggregate model in LIVE (9651)", e, CandidateAdmission8136.liveSpecificProof9178(true, e, trace))
        assertTrue(trace.single().startsWith("specificProofLiveAllowed9651="))
        assertSame("paper tries it", e, CandidateAdmission8136.liveSpecificProof9178(false, e))
        assertNull(CandidateAdmission8136.liveSpecificProof9178(true, null))
    }

    @Test fun wired() {
        val door = src("engine/PreTradeHardGate.kt")
        assertTrue(door.contains("ReadyPocket9161.answerLp9178(com.lifecyclebot.engine.truth.LpStateRecord8725.answer9163(LiquidityOwnership8522.assess("))
        assertTrue(door.contains("fun probeDoorRaw9178(ts: TokenState): Verdict?"))
        assertTrue(src("engine/BuyRouteSafety8522.kt").contains("ReadyPocket9161.answerLp9178(com.lifecyclebot.engine.truth.LpStateRecord8725.answer9163(LiquidityOwnership8522.assess(report, pool,"))
        assertTrue(src("engine/truth/LpStateRecord8725.kt").contains("val v = PreTradeHardGate.probeDoorRaw9178(ts) ?: return"))
        assertTrue(src("engine/TokenSafetyChecker.kt").contains("} || lpBandPocket9178(mint, lockedPct, penalty, soft)"))
        val adm = src("engine/truth/CandidateAdmission8136.kt")
        assertTrue(adm.contains("val proof = liveSpecificProof9178(c.live, specificProof8843(c, edge), trace)"))
    }
}
