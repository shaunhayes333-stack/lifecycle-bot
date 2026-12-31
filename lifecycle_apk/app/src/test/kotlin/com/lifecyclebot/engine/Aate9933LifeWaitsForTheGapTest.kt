package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChainGap9932
import com.lifecyclebot.engine.truth.CoinLife9603
import com.lifecyclebot.engine.truth.CoinRecord9909
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5.0.9933 (R408) — a coin first heard after its birth waits for its gap's trades before its life is judged. 31 Dec 05:12
 * report (5.0.9902): CZ64Zh +5180 % first heard 21.6 h after birth, refused LIFE_LOOKUP_9603 while CORE said yes; 6mP1gz,
 * EoVeHc, 8Z9DXC, prGVMC, 4EFfD8, MOLLOP heard 2.3 h to 21.6 h late.
 */
class Aate9933LifeWaitsForTheGapTest {
    @Test fun aLiveLookWaitsWhileTheGapIsBeingReadAndNotAfter() {
        val now = 1_798_700_000_000L
        val cz = "CZ64ZhBrPsKH5sGc5UwBbwgFUQseAhaTi1aTuopopump9933"
        CoinRecord9909.gap9932(cz, ChainGap9932.GAP_QUEUED_9932, now)
        assertTrue("queued: the peak may sit in the gap", CoinLife9603.pending9603(cz, 1_296.0, now + 1_000L))
        // V5.0.9952 (R408 amended): no longer than 5.0.9793's tape wait, 5 s (CZ64Zh, +5180 %, was held while CORE said yes)
        assertFalse("a minute later the look goes on what is known", CoinLife9603.pending9603(cz, 1_296.0, now + 60_000L))
        assertTrue(CoinLife9603.GAP_WAIT_MS_9933 == CoinLife9603.SEED_WAIT_MS_9603)
        assertTrue(CoinLife9603.gapPending9933(cz, now + CoinLife9603.GAP_WAIT_MS_9933 - 1L))
        assertFalse("the wait is bounded", CoinLife9603.gapPending9933(cz, now + CoinLife9603.GAP_WAIT_MS_9933))
        for (end in listOf(ChainGap9932.GAP_FILLED_9932, ChainGap9932.GAP_PARTIAL_9932, ChainGap9932.GAP_FAILED_9932)) {
            CoinRecord9909.gap9932(cz, end, now + 120_000L)
            assertFalse("state $end ends the wait", CoinLife9603.gapPending9933(cz, now + 121_000L))
        }
        // a coin never asked for (heard from its birth, or not a pump.fun curve) does not wait on a gap
        assertFalse(CoinLife9603.gapPending9933("neverAsked9933", now))
        // a coin under the life read's 10-minute age keeps its own rules
        val young = "young9933pump"
        CoinRecord9909.gap9932(young, ChainGap9932.GAP_QUEUED_9932, now)
        assertFalse(CoinLife9603.pending9603(young, 5.0, now + 1_000L))
    }
}
