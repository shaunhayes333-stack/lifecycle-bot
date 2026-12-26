package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Venue8144
import com.lifecyclebot.engine.sell.SellRouteVenueProbe8144 as Probe
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Positions
import com.lifecyclebot.engine.truth.HeldExitQuote8189
import org.junit.Assert.*
import org.junit.Test

class Aate9645ProtectionProofTest {
    @Test fun unconfirmedOrStaleVenueDoesNotBecomeAProvenRoute() {
        val mint = "heldProof${System.nanoTime()}"
        val at = 123_456L
        assertTrue(Probe.evidence(mint, at).contains("NO_CACHED_ANSWER"))
        Probe.putForTest8144(mint, Probe.Probe8144(Venue8144.PUMP_CURVE, true, false, null, at))
        assertTrue(Probe.evidence(mint, at).startsWith("FRESH "))
        assertTrue(Probe.evidence(mint, at + 30_001).startsWith("STALE_OR_INCOMPLETE "))
        assertEquals(Venue8144.UNKNOWN, Probe.cached8144(mint, at + 30_001))
    }

    @Test fun freshFullLotQuotesRemainDistinctFromQuarterRefusalsAndPostPartialInventory() {
        val now = System.currentTimeMillis()
        val mint = "held${System.nanoTime()}"
        val ts = TokenState(mint, symbol = "proof", position = Position(qtyToken = 100.0, entryPrice = 1.0,
            costSol = 1.0, entryTime = now - 90_000, tradingMode = "EXPRESS",
            isPaperPosition = false, positionId = "LIVE:$mint", entryLiquidityUsd = 1_000_000.0),
            lastPrice = 1.0, lastPriceUpdate = now, lastLiquidityUsd = 1_000_000.0)
        LiveProfitFixture9465(ts).use { f ->
            f.mark(28.0, 28.0, now - 300)
            val p = Positions.getPosition(ts.position.positionId)!!
            val q = HeldExitQuote8189.last8189(mint)!!
            assertTrue(PositionProof8189.freshForFloor(p, q, now))
            assertTrue(HeldProtectionEvidence.marks.report().contains("key=$mint|${p.positionId}|"))
            assertFalse(PositionProof8189.freshForFloor(p, q.copy(observedAtMs = now - 5_001), now))
            assertFalse(PositionProof8189.freshForFloor(p, q.copy(observedAtMs = now + 1), now))
            assertFalse(PositionProof8189.freshForFloor(p, q.copy(positionId8521 = ""), now))
            assertFalse(PositionProof8189.freshForFloor(p, q.copy(positionId8521 = "reentry"), now))
            assertFalse(PositionProof8189.freshForFloor(p, q.copy(lotId9496 = ""), now))
            val background = HeldExitQuote8189.Quote8189(q.priceUsd, q.observedAtMs, q.rawQty, q.proceedsSol,
                lotId9496 = p.positionId, openedAt9496 = p.openedAtMs, scale9496 = p.quantityScale)
            assertTrue(PositionProof8189.freshForFloor(p, background, now))
            assertFalse(PositionProof8189.freshForFloor(p, background.copy(positionId8521 = p.positionId), now))
            assertFalse(PositionProof8189.freshForFloor(p, q.copy(proceedsSol = Double.NaN), now))
            assertFalse(PositionProof8189.freshForFloor(p, q.copy(rawQty = q.rawQty.shiftRight(2)), now))
            val reason = "COINEXIT_9452_RUNNER_BANK_TAKE_PROFIT_9499_123_1"
            RunnerBankRefusals.record(ts, reason, 0.25, .29, .25, exitPct = 9.0)
            val row = RunnerBankRefusals.report().lines().last()
            assertTrue(row.contains("pid=${p.positionId}"))
            assertTrue(row.contains("sliceRaw=25000000"))
            assertTrue(row.contains("gate=MODELED_NET"))
            assertTrue(row.contains("quarterEstimateSol=null routeQuote=UNOBSERVED"))
            RunnerBankRefusals.record(ts, reason, 0.25, .29, .25, fixed = .04)
            assertTrue(RunnerBankRefusals.report().lines().last().contains("gate=FIXED_SHARE"))
            f.confirmQuarter9499()
            assertFalse(PositionProof8189.freshForFloor(Positions.getPosition(p.positionId)!!, q, now))
            val before = RunnerBankRefusals.report()
            RunnerBankRefusals.record(ts, reason, 0.25, .29, .25, fixed = .04)
            assertEquals(before, RunnerBankRefusals.report())
        }
    }
}
