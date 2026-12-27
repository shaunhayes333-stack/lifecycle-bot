package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PoolLock8895
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** V5.0.9767 — EcoGPT (93Sspv) waited on "LP proof pending"; a read that failed is asked again soon, once. */
class Aate9767LockRereadTest {
    private val mint = "93SspvC78Lqzud1gmbpbetiGbCxKGMUarKBXsKktKqUF"
    private val pool = "C1Mq35W4DAcJMdhpnNAHm2PJXqWUvsNtKko1AXd78Q4h"
    @Before fun tidy() = PoolLock8895.resetForTest8895()

    @Test fun theFirstFailureIsAskedAgainAfterFiveSecondsAndTheSecondWaitsThirty() {
        val t = 1_798_359_777_133L
        PoolLock8895.unread9767(pool, t)
        assertFalse(PoolLock8895.askableForTest9767(mint, pool, t + 4_999))
        assertTrue(PoolLock8895.askableForTest9767(mint, pool, t + 5_000))
        PoolLock8895.resetForTest8895()
        PoolLock8895.unread9767(pool, t); PoolLock8895.unread9767(pool, t + 6_000)   // the second leaves the ask's own 30 s in force
        assertFalse(PoolLock8895.failedOnceForTest9767(pool))
    }

    @Test fun aFailedReadProvesNothing() {
        val t = 1_798_359_777_133L
        PoolLock8895.unread9767(pool, t)
        assertTrue(PoolLock8895.proof8895(mint, pool, t) == null && PoolLock8895.unlockedRead9408(mint, pool, t) == null)
    }
}
