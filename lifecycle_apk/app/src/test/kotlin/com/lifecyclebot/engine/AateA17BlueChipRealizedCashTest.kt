package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AssetClass
import com.lifecyclebot.engine.truth.BlueChipRealizedCashA17 as Cash
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464 as Bus
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Positions
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class AateA17BlueChipRealizedCashTest {
    private fun lot(id: String, proceeds: Double = .051, mode: String = "live") = Positions.Position(
        id, mode, "$id-mint", "coin", "BLUE_CHIP", "run", 100L, .05, BigInteger.ZERO,
        BigInteger.TEN, .05, proceeds - .05, proceeds, .005, 6, lifecycle = Positions.Lifecycle.CLOSED,
        lastMutationMs = 170L, quarantineReason = "")
    private fun envelope(p: Positions.Position, net: Double, proof: String = "LIVE_FINALIZED") = Bus.Envelope(
        p.positionId, 170L, net, net / .05 * 100, p.mint, "BLUECHIP", p.positionId, p.mode, proof,
        economicEventId = "settled:${p.positionId}")

    @Test fun afterCostSmallLossAndPaperWinDoNotDisappearOrMix() {
        val loss = lot("live-loss")
        val paperWin = lot("paper-win", proceeds = .059, mode = "paper")
        val all = listOf(envelope(loss, -.004), envelope(paperWin, .004, "PAPER_SIMULATED"))
        val book = listOf(loss, paperWin).associateBy { it.positionId }
        val live = Cash.summarize("live", 100, 200, all, book::get)
        val paper = Cash.summarize("paper", 100, 200, all, book::get)
        assertEquals(-4_000_000L, live.netLamports!!)
        assertEquals(1, live.losses)
        assertEquals(4_000_000L, paper.netLamports!!)
        assertEquals(1, paper.wins)
    }

    @Test fun exactZeroIsKnownButMissingAndPartialCashAreNot() {
        val flat = lot("flat", proceeds = .055)
        val receipt = envelope(flat, 0.0)
        assertEquals(1, Cash.summarize("live", 100, 200, listOf(receipt)) { flat }.scratches)
        assertEquals(0L, Cash.summarize("live", 100, 200, listOf(receipt)) { flat }.netLamports!!)
        val partial = flat.copy(lifecycle = Positions.Lifecycle.PARTIALLY_CLOSED, remainingQtyRaw = BigInteger.ONE)
        assertNull(Cash.summarize("live", 100, 200, listOf(receipt)) { partial }.netLamports)
        assertNull(Cash.summarize("live", 100, 200, listOf(receipt.copy(terminal = false))) { flat }.netLamports)
        assertNull(Cash.summarize("live", 100, 200, listOf(receipt)) { null }.netLamports)
        assertTrue(Cash.summarize("live", 100, 200, emptyList()) { flat }.line().contains("netSol=UNAVAILABLE"))
    }

    @Test fun wrongOwnerIdentityCashOrUnprovedFinalityCannotBecomeExactCash() {
        val p = lot("live")
        val r = envelope(p, -.004)
        for (bad in listOf(r.copy(mint = "wrong"), r.copy(realizedPnlSol = .001),
            r.copy(economicEventId = ""), r.copy(proofState = "LIVE_BROADCAST"),
            r.copy(assetClassTag = AssetClass.CRYPTO_ALT.tag), r.copy(learningEligibilityReason = "INFERRED_BASIS:example"))) {
            val report = Cash.summarize("live", 100, 200, listOf(bad)) { p }
            assertNull(report.netLamports)
            assertEquals(1, report.unresolved)
        }
        assertNull(Cash.summarize("live", 100, 200, listOf(r)) { p.copy(lane = "CASHGEN") }.netLamports)
        assertNull(Cash.summarize("live", 100, 200, listOf(r)) { p.copy(positionId = "re-entry") }.netLamports)
        assertNull(Cash.summarize("live", 171, 200, listOf(r)) { p }.netLamports)
        assertEquals("DUPLICATE_LOT_SCOPE", Cash.summarize("live", 100, 200, listOf(r, r)) { p }.status)
        val manual = Cash.summarize("live", 100, 200, listOf(r.copy(exitReason = "MANUAL", learningEligible = false))) { p }
        assertEquals(-4_000_000L, manual.netLamports!!)
    }
}
