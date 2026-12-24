package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.StopFast8288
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
 * V5.0.9724 (R196, R197), coin by coin. 85cQsF and 2akXpu: bought live after an hour inside 1.7 % and 2.1 %; both lost.
 * 5f8DVe: its profit lock was refused because the bank quarter held the sell lock, then waited 3 s and sold at +4.6 %.
 */
class Aate9724FlatHourAndLockRetryTest {
    private val t0 = 1_798_047_600_000L   // on a five-minute boundary
    private val min = 60_000L

    private fun hour(rangePct: Double, minutes: Int = 60, stepMin: Int = 2) = CoinLife9603.Hour9724().also { h ->
        for (m in 0..minutes step stepMin) h.mark(1.0 + (if ((m / stepMin) % 2 == 0) 0.0 else rangePct / 100.0), t0 + m * min)
    }

    @Test fun onlyAReadHourInsideTheBandIsFlat() {
        assertTrue("the boundary the test's slots rely on", t0 % 300_000L == 0L)
        val now = t0 + 60 * min
        assertTrue("85cQsF", CoinLife9603.flat9724(hour(1.7).rangePct(now)))
        assertTrue("2akXpu", CoinLife9603.flat9724(hour(2.1).rangePct(now)))
        assertFalse("a coin that moved 10 % this hour", CoinLife9603.flat9724(hour(10.0).rangePct(now)))
        assertFalse("the band's own edge", CoinLife9603.flat9724(4.0))
        assertFalse("ten minutes of prices is not an hour read", CoinLife9603.flat9724(hour(0.5, minutes = 10).rangePct(t0 + 10 * min)))
        assertFalse("an hour that ended 20 min ago is not now", CoinLife9603.flat9724(hour(0.5).rangePct(now + 20 * min)))
        assertFalse("nothing read refuses nothing", CoinLife9603.flat9724(CoinLife9603.Hour9724().rangePct(now)))
        val stuck = CoinLife9603.Hour9724(); repeat(500) { stuck.mark(1.0, t0) }
        assertFalse("one price repeated by a stuck feed is one slot", CoinLife9603.flat9724(stuck.rangePct(t0 + min)))
    }

    @Test fun theFirstMoveEndsTheWait() {
        val bg = CoinLife9603.background9603; CoinLife9603.background9603 = false
        CoinLife9603.resetForTest9603()
        try {
            var at = t0
            fun see(mint: String, px: Double, t: Long, priceAt: Long = t) {
                CoinLife9603.observe9603(mint, px, t, null, 400.0); CoinLife9603.noteHour9724(mint, px, priceAt, t, null)
            }
            for (m in 0..60 step 2) { at = t0 + m * min; see("flat-9724", if (m % 4 == 0) 1.0 else 1.02, at) }
            assertNotNull(CoinLife9603.flatHour9724("flat-9724", at))
            see("flat-9724", 1.06, at + 5_000L)
            assertNull("it moved, so it is a candidate again", CoinLife9603.flatHour9724("flat-9724", at + 5_000L))
            // a price that is 30 min old seen again on every pass is not a flat half hour
            for (m in 0..60 step 2) see("stale-9724", 1.0, t0 + m * min, priceAt = t0)
            assertNull(CoinLife9603.flatHour9724("stale-9724", t0 + 60 * min))
            assertNull(CoinLife9603.flatHour9724("never-seen-9724", at))
        } finally { CoinLife9603.background9603 = bg; CoinLife9603.resetForTest9603() }
    }

    @Test fun aLiveBuyWaitsOnItAndPaperDoesNot() {
        fun cand(live: Boolean, flat: String?) = CandidateAdmission8136.Candidate8136(
            mint = "flat-9724", lane = "QUALITY", selectedSetup = null, priceAgeMs = 500L, expectedGrossPct = 40.0, costPct = 5.0,
            live = live, stage = "MID_ACCUMULATION", flatHour9724 = flat)
        val live = CandidateAdmission8136.decide8136(cand(true, "range60m=1.7%"))
        assertEquals(CandidateAdmission8136.Terminal8136.REFUSE, live.terminal)
        assertEquals(CoinLife9603.FLAT_REASON_9724, live.reason)
        assertFalse(CandidateAdmission8136.decide8136(cand(false, "range60m=1.7%")).reason == CoinLife9603.FLAT_REASON_9724)
        assertFalse(CandidateAdmission8136.decide8136(cand(true, null)).reason == CoinLife9603.FLAT_REASON_9724)
        assertTrue("every list that honours the life read honours it", CoinLife9603.FLAT_REASON_9724.contains(CoinLife9603.REASON_9603))
    }

    private val key = "5f8DVe|lot|10|1|8"
    private fun ProfitFloorBook9499.at(t: Long, net: Double, peak: Double, floor: Double = Double.NaN, now: Long = t) =
        observe(key, t, now, net, peak, floor, 3_000L)

    @Test fun aLockRefusedUnsentAsksAgainWithinHalfASecond() {
        val b = ProfitFloorBook9499()
        assertNull(b.at(1_000, 33.46, 33.46, 13.39))
        assertEquals("the crossing", 23_430L, b.at(23_430, 10.7, 33.46))
        assertNull("as before: nothing for 3 s", b.at(24_000, 9.0, 33.46))
        assertTrue(b.unsent9724(key, 23_430L, 24_010L, 3_000L))
        assertNull("not in the same instant", b.at(24_100, 8.5, 33.46))
        assertEquals("the same crossing, 0.4 s after the refusal", 23_430L, b.at(24_450, 8.0, 33.46))
    }

    @Test fun theFastRetryIsBoundedAndNeverOutlivesItsCrossing() {
        val b = ProfitFloorBook9499()
        b.at(1_000, 30.0, 30.0, 12.0)
        assertFalse("no crossing yet", b.unsent9724(key, 1_000L, 1_001L, 3_000L))
        assertEquals(2_000L, b.at(2_000, 11.0, 30.0))
        assertFalse("another crossing's refusal", b.unsent9724(key, 1_999L, 2_001L, 3_000L))
        repeat(ProfitFloorBook9499.FAST_RETRIES_9724) { assertTrue(b.unsent9724(key, 2_000L, 2_010L, 3_000L)) }
        assertFalse("then the normal gap", b.unsent9724(key, 2_000L, 2_010L, 3_000L))
        assertNull("back over the floor: the crossing is gone", b.at(2_600, 20.0, 30.0))
        assertFalse(b.unsent9724(key, 2_000L, 2_700L, 3_000L))
        assertEquals("a new crossing starts fresh", 2_800L, b.at(2_800, 10.0, 30.0))
        assertTrue(b.unsent9724(key, 2_800L, 2_801L, 3_000L))
    }

    @Test fun onlyAnUnsentLockIsRetriedAndTheLeaseUsesTheShortClock() {
        val lock = "COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_1798047922085_8"
        assertTrue(LiveProfitLock9499.isLock(lock))
        assertFalse("the quarter is not the lock", LiveProfitLock9499.isLock("COINEXIT_9452_RUNNER_BANK_TAKE_PROFIT_9499_1798047920695_8"))
        assertTrue("an unsent attempt under the lease", StopFast8288.preRoute8288(true, "FAILED_RETRYABLE", true, false, false, false))
        assertFalse("a signed one never", StopFast8288.preRoute8288(true, "FAILED_RETRYABLE", true, false, true, false))
        val fast = File("src/main/kotlin/com/lifecyclebot/engine/sell/StopFast8288.kt").readText()
        assertTrue(fast.contains("com.lifecyclebot.engine.LiveProfitLock9499.isLock(reason)"))
        val svc = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(svc.contains("if (!receipt9134.applied && !paper && LiveProfitLock9499.isLock(reason)) LiveProfitLock9499.refused9724("))
        assertTrue("an unknown signature state is treated as signed", svc.contains("unresolvedFor(ts.mint, \"SELL\") != null } catch (_: Throwable) { true })"))
        val lockSrc = File("src/main/kotlin/com/lifecyclebot/engine/LiveProfitLock9499.kt").readText()
        assertTrue(lockSrc.contains("if (!isLock(reason) || signedOpen || authorityResult !in UNSENT_9724) return"))
    }
}
