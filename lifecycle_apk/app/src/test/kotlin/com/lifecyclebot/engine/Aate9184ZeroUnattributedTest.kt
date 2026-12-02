package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.ReadyPocket9161
import com.lifecyclebot.engine.truth.ZeroUnattributed9184
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger

/**
 * V5.0.9184 — Warren (5.0.9181, 0.045928 SOL) was proven gone from the wallet with no sale of ours and the 7736 path
 * quarantined it without a terminal: its -100 % never reached the money lines (UNRECONCILED -0.0465 SOL). The loss is now
 * booked as a close at proceeds 0; no sale is invented and the learners' consumers are excluded.
 */
class Aate9184ZeroUnattributedTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun pos(mode: String = "LIVE", remaining: Long = 702_941_273_487L, cost: Double = 0.045928, soldBasis: Double = 0.0,
                    realised: Double = 0.0) = CanonicalPositionAuthority6441.Position(
        positionId = "LIVE:7Ex6FtFM14NJ5BF7U3UdssR1FPbTf7VGRG1zdTRK48C:74144:2", mode = mode,
        mint = "7Ex6FtFM14NJ5BF7U3UdssR1FPbTf7VGRG1zdTRK48C", symbol = "Warren", lane = "MOONSHOT", runId = "r",
        openedAtMs = 1_000L, entryCostSol = cost, remainingQtyRaw = BigInteger.valueOf(remaining),
        originalQtyRaw = BigInteger.valueOf(702_941_273_487L), soldCostBasisSol = soldBasis, realizedPnlSol = realised,
        realizedProceedsSol = 0.0, feesSol = 0.0, tokenDecimals = 6,
        lifecycle = CanonicalPositionAuthority6441.Lifecycle.OPEN, lastMutationMs = 1_000L, quarantineReason = "")

    @Test fun theGoneHoldingIsALossAtProceedsZero() {
        assertEquals(-0.045928, ZeroUnattributed9184.realisedSol9184(0.045928, 0.0, 0.0), 1e-12)
        assertEquals("half sold at +0.01 earlier, the rest gone", 0.01 - 0.02, ZeroUnattributed9184.realisedSol9184(0.04, 0.02, 0.01), 1e-12)
        assertTrue(ZeroUnattributed9184.realisedSol9184(0.0, 0.0, 0.0).isNaN())
        val env = ZeroUnattributed9184.envelope9184(pos(), 61_000L)!!
        assertEquals(-0.045928, env.realizedPnlSol, 1e-12)
        assertEquals(-100.0, env.realizedReturnPct, 1e-9)
        assertEquals("ZERO9184:" + pos().positionId, env.tradeId)
        assertEquals(pos().positionId, env.positionId)
        assertEquals(ZeroUnattributed9184.PROOF_9184, env.proofState)
        assertEquals("CLOSED_BALANCE_ZERO_UNATTRIBUTED", env.exitReason)
        assertEquals(60_000L, env.holdingTimeMs)
        assertTrue(env.terminal)
        assertFalse(env.learningEligible)
        assertNull("paper is never booked here", ZeroUnattributed9184.envelope9184(pos(mode = "PAPER"), 61_000L))
        assertNull("nothing held", ZeroUnattributed9184.envelope9184(pos(remaining = 0L), 61_000L))
    }

    @Test fun thePocketAnswersTheLpOnlyOffPumpSwap() {
        assertFalse("PumpSwap", ReadyPocket9161.lpVenueAnswered9184(1.0))
        assertFalse("venue unread", ReadyPocket9161.lpVenueAnswered9184(Double.NaN))
        assertTrue("Meteora", ReadyPocket9161.lpVenueAnswered9184(4.0))
        assertTrue("Raydium", ReadyPocket9161.lpVenueAnswered9184(3.0))
        ReadyPocket9161.resetForTests9161()
        try {
            val coin = "Nu4Q4wsxPsGpz5shrg3LJgJtTcbBvUgZ7AwXKZ1iMDN"
            val now = System.currentTimeMillis()
            val pending = LiquidityOwnership8522.Result(LiquidityOwnership8522.Status.PENDING, "LP_OWNERSHIP_PROOF_PENDING_8522", "d")
            ReadyPocket9161.carryForTest9177(coin, now)
            ReadyPocket9161.venueForTest9184(coin, 1.0)
            assertEquals("a carried PumpSwap coin meets the LP door", LiquidityOwnership8522.Status.PENDING,
                ReadyPocket9161.answerLp9178(pending, coin, now, raw = false).status)
            val band = listOf("LP only 0% locked — EXTREME RUG RISK")
            assertEquals("HARD_BLOCK:LP only 0%", ReadyPocket9161.answerLpBand9178("HARD_BLOCK:LP only 0%", band, coin, now))
            // superseded by V5.0.9185 — no venue answers the LP door now; was lpVenueRefused9184=2 and Meteora -> PROVEN
            ReadyPocket9161.venueForTest9184(coin, 4.0)
            assertEquals(LiquidityOwnership8522.Status.PENDING, ReadyPocket9161.answerLp9178(pending, coin, now, raw = false).status)
        } finally { ReadyPocket9161.resetForTests9161() }
    }

    @Test fun wired() {
        val svc = src("engine/BotService.kt")
        val q = svc.indexOf("quarantine(it.positionId, \"CONFIRMED_ZERO_NO_TRACKER_ROW_7736\")")
        val b = svc.indexOf("ZeroUnattributed9184.book9184(canon, symbol)")
        assertTrue(q > 0 && b > q)
        val z = src("engine/truth/ZeroUnattributed9184.kt")
        assertTrue("excluded from the learners before it is published",
            z.indexOf("excludeForAllCanonicalConsumers7097(env.tradeId, EXCLUDED_9184)") < z.indexOf("CanonicalFinalizedTradeBus6464.publish(env)"))
        assertTrue(src("engine/truth/ExecTrace9087.kt").contains("ZeroUnattributed9184.line9184()"))
    }
}
