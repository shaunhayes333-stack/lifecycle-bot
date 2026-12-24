package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.GrowthLadder9578 as L
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9721 — a close from weeks ago, delivered again, is not today's trade and does not move today's balance. */
class Aate9721OldCloseTest {
    private val now = 1_798_057_000_000L
    private val state = L.observe9578(L.State9578(), 0.294, 59.0, now)
    private val sealed = L.seal9578(state, "MintA", "EXPRESS", 0.0103, 0.0103, null, now).first

    @Test fun aReplayedNovemberCloseChangesNothingEvenWithANewSealForTheSameCoin() {
        val november = 1_793_592_853_457L
        assertEquals(sealed, L.closed9578(sealed, "old1", "MintA", -0.0029, november, 0.0007, now + 1, now))
        assertEquals(state, L.closed9578(state, "old2", "MintB", -0.0029, november, 0.0007, now + 1, now))
    }

    @Test fun aSaleAfterTheBalanceReadMovesItAndASaleBeforeItIsCountedWithoutMovingIt() {
        val after = L.closed9578(sealed, "p1", "MintA", -0.0029, now + 60_000L, 0.0007, now + 61_000L, now)
        assertEquals(1, after.closes); assertEquals(0.2911, after.equitySol, 1e-9); assertEquals(1, after.ledger.size)
        val before = L.closed9578(sealed, "p1", "MintA", -0.0029, now + 60_000L, 0.0007, now + 90_000L, now + 80_000L)
        assertEquals(1, before.closes); assertEquals(0.294, before.equitySol, 1e-9)
    }

    @Test fun aLateDeliveryOfTheSealedBuysOwnSaleStillCounts() {
        val day = 24L * 3_600_000L
        val s = L.closed9578(sealed, "p1", "MintA", 0.02, now + 5_000L, 0.0007, now + day, now)
        assertEquals(1, s.closes); assertTrue(s.pending.isEmpty())
    }

    @Test fun theLiveSidePassesTheClockAndTheBalancesReadTime() {
        val live = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/GrowthLadderLive9578.kt").readText()
        assertTrue(live.contains("System.currentTimeMillis(), observedAtMs9721)"))
    }
}
