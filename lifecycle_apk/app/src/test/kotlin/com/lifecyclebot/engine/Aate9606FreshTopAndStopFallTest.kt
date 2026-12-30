package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.CoinLife9603
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9606 (R176, R163 addition) — two of the owner's live buys of 17 Dec (23:04 report, 5.0.9605), coin by coin.
 * ON1 (ygUTcDWE): bought at 0.56 of a peak 3.4 minutes old while its own tape was 80 % sells; -27.0 % in 19 s.
 * CIA (HkkuEc): its stop was held for a venue read while a later mark arrived; a -25 % stop realised -42.8 %.
 * Counter-cases kept: 23FGSW at its high with buyers (the right buy), a pullback on a buying tape, a coin with no tape,
 * and BEAT (3yEaii), whose two-point move between marks still waits.
 */
class Aate9606FreshTopAndStopFallTest {
    private val t0 = 1_797_512_000_000L

    @Test fun on1UnderAFreshTopOnASellingTapeWaitsAndTheCounterCasesDoNot() {
        // ON1: share 0.56 of a peak 3.4 min old; 6.83 SOL of buys against 27.16 SOL of sells = 20 % buys
        val on1Buys = 6.83 / (6.83 + 27.16) * 100.0
        assertTrue("ON1", CoinLife9603.fadingFromFreshTop9606(0.56, 3.4, on1Buys, 20.0, 4_000L))
        assertFalse("23FGSW: at its own high is not under a top", CoinLife9603.fadingFromFreshTop9606(1.0, 0.0, 20.0, 40.0, 1_000L))
        assertFalse("a peak printed 10 s ago is still the move", CoinLife9603.fadingFromFreshTop9606(0.85, 10.0 / 60.0, 20.0, 40.0, 1_000L))
        assertFalse("a pullback that is being bought is a candidate", CoinLife9603.fadingFromFreshTop9606(0.70, 3.0, 62.0, 30.0, 1_000L))
        assertFalse("an even tape decides nothing", CoinLife9603.fadingFromFreshTop9606(0.70, 3.0, 45.0, 30.0, 1_000L))
        assertFalse("three prints are not a tape", CoinLife9603.fadingFromFreshTop9606(0.56, 3.4, 20.0, 3.0, 1_000L))
        assertFalse("a tape read a minute ago is not the coin now", CoinLife9603.fadingFromFreshTop9606(0.56, 3.4, 20.0, 20.0, 61_000L))
        assertFalse("an unread tape refuses nothing", CoinLife9603.fadingFromFreshTop9606(0.56, 3.4, Double.NaN, 20.0, 1_000L))
        assertFalse("an unread life refuses nothing", CoinLife9603.fadingFromFreshTop9606(Double.NaN, Double.NaN, 20.0, 20.0, 1_000L))
        assertEquals(0.90, CoinLife9603.FADE_SHARE_9606, 0.0); assertEquals(60.0, CoinLife9603.FADE_SELL_SHARE_PCT_9606, 0.0)
        assertEquals(20.0 / 60.0, CoinLife9603.FADE_PEAK_AGE_MIN_9606, 1e-9)
        assertEquals(6.0, CoinLife9603.FADE_MIN_PRINTS_9606, 0.0); assertEquals(30_000L, CoinLife9603.FADE_FLOW_AGE_MS_9606)
    }

    @Test fun theReadUsesTheCoinsOwnPeakAndItsOwnTape() {
        CoinLife9603.resetForTest9603(); com.lifecyclebot.engine.truth.CoinRecord9909.resetForTest9909()
        val background = CoinLife9603.background9603
        CoinLife9603.background9603 = false
        try {
            // V5.0.9909: the coin's own trades write its record; the stage read only asks where it stands
            fun trade(mint: String, px: Double, at: Long) { com.lifecyclebot.engine.truth.CoinRecord9909.trade9909(mint, px, at); CoinLife9603.observe9603(mint, at) }
            // ON1's tape in the bot's own multiples of its first print: up to x1.50, back to x0.84
            var at = t0
            for (px in listOf(1.0, 1.2, 1.5, 1.5, 1.3, 1.1, 0.95, 0.84)) { trade("on1-9606", px, at); at += 30_000L }
            val now = at - 30_000L
            CoinLife9603.flowSource9606 = { _, n -> CoinLife9603.Flow9606(20.0, 20.0, n - 2_000L) }
            val fade = CoinLife9603.fading9606("on1-9606", now)
            assertNotNull("under its fresh top with sells: $fade", fade)
            assertTrue(fade!!.contains("sells=80%"))
            CoinLife9603.flowSource9606 = { _, n -> CoinLife9603.Flow9606(70.0, 20.0, n - 2_000L) }
            assertNull("the same coin with buyers back is a candidate", CoinLife9603.fading9606("on1-9606", now))
            CoinLife9603.flowSource9606 = { _, _ -> null }
            assertNull("no tape for this coin: unknown, not a refusal", CoinLife9603.fading9606("on1-9606", now))
            CoinLife9603.flowSource9606 = { _, _ -> throw IllegalStateException("tape down") }
            assertNull("a failed read is unknown", CoinLife9603.fading9606("on1-9606", now))
            CoinLife9603.flowSource9606 = { _, n -> CoinLife9603.Flow9606(20.0, 20.0, n - 2_000L) }
            assertNull("a coin the bot has never priced has no life to read", CoinLife9603.fading9606("never-seen-9606", now))
            // a coin still printing its high, same selling minute: not under a top
            var at2 = t0
            for (px in listOf(1.0, 1.4, 2.0, 2.82, 2.82)) { trade("23FGSW-9606", px, at2); at2 += 5_000L }
            assertNull(CoinLife9603.fading9606("23FGSW-9606", at2 - 5_000L))
        } finally { CoinLife9603.background9603 = background; CoinLife9603.resetForTest9603(); com.lifecyclebot.engine.truth.CoinRecord9909.resetForTest9909() }
    }

    @Test fun aLiveBuyWaitsAndPaperDoesNotAndEveryNeverListCoversIt() {
        fun cand(live: Boolean, fade: String?) = CandidateAdmission8136.Candidate8136(
            mint = "on1-9606", lane = "QUALITY", selectedSetup = null, priceAgeMs = 500L, expectedGrossPct = 40.0, costPct = 5.0,
            live = live, stage = "MID_ACCUMULATION", freshTopFading9606 = fade)
        val live = CandidateAdmission8136.decide8136(cand(true, "0.56@3m sells=80% prints=20"))
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, live.terminal)
        assertEquals(CoinLife9603.FADE_REASON_9606, live.reason)
        assertFalse(CandidateAdmission8136.decide8136(cand(false, "0.56@3m sells=80% prints=20")).reason == CoinLife9603.FADE_REASON_9606)
        assertFalse(CandidateAdmission8136.decide8136(cand(true, null)).reason == CoinLife9603.FADE_REASON_9606)
        // the reason carries the life rule's name, so every list that matches the life rule by substring matches it
        assertTrue(CoinLife9603.FADE_REASON_9606.contains(CoinLife9603.REASON_9603))
        val auth = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaneAuthority8577.kt").readText()
        assertTrue(auth.contains("\"LIFE_SPENT_9603\""))
        val adm = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(adm.contains("if (c.live && c.freshTopFading9606 != null) {"))
        assertTrue("DIP_HUNTER buys the fall by design and is exempt, as in 9603",
            adm.contains("freshTopFading9606 = if (live8290 && !lane.equals(\"DIP_HUNTER\", ignoreCase = true))"))
        assertTrue(adm.contains("it.reason.contains(CoinLife9603.REASON_9603)"))
    }

    @Test fun aStopWhoseLaterMarkIsDeeperIsNotAWick() {
        // CIA-shaped: first asked on a mark at -17 %, a later mark at -26 %
        assertTrue(StopMarkConfirm8418.fallsThrough9606(-17.0, t0, -26.0, t0 + 1_300L))
        assertTrue("exactly five points deeper", StopMarkConfirm8418.fallsThrough9606(-15.0, t0, -20.0, t0 + 900L))
        assertFalse("BEAT (3yEaii): -11 to -13 is two points and still waits", StopMarkConfirm8418.fallsThrough9606(-11.0, t0, -13.0, t0 + 2_000L))
        assertFalse("the same mark asked again is one reading", StopMarkConfirm8418.fallsThrough9606(-17.0, t0, -26.0, t0))
        assertFalse("a mark that came back is a wick", StopMarkConfirm8418.fallsThrough9606(-17.0, t0, -9.0, t0 + 1_300L))
        assertFalse("an unread mark decides nothing", StopMarkConfirm8418.fallsThrough9606(Double.NaN, t0, -26.0, t0 + 1_300L))
        assertFalse(StopMarkConfirm8418.fallsThrough9606(-17.0, 0L, -26.0, t0))
        assertEquals(5.0, StopMarkConfirm8418.FALL_THROUGH_PTS_9606, 0.0)
        val src = File("src/main/kotlin/com/lifecyclebot/engine/StopMarkConfirm8418.kt").readText()
        // R163's own line is untouched and the new rule is an addition beside it
        assertTrue(src.contains("markOnVenue && onVenueMarks >= 2 -> true"))
        assertTrue(src.contains("onVenueMarks9580(key, ts, onVenue)) || falling9606"))
        assertTrue("a recovered mark ends the record with the breach", src.contains("breachDepth8759.remove(key); firstBreachMark9606.remove(key)"))
        // the unread hold's own bounds are unchanged
        assertFalse(StopMarkConfirm8418.unreadStopFires8706(t0, t0 + 3_000L, -13.0, markOnVenue = false, onVenueMarks = 2))
        assertTrue(StopMarkConfirm8418.unreadStopFires8706(t0, t0 + StopMarkConfirm8418.MAX_UNREAD_HOLD_MS_8759, -13.0, markOnVenue = false))
    }
}
