package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as C
import com.lifecyclebot.engine.truth.HeldExitQuote8189 as Q
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078 as P
import com.lifecyclebot.engine.truth.ExitReturnBasis9465
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock

/** In-memory canonical/quote fixture. It follows the authority's existing map/revision lock discipline and
 * suppresses asynchronous refresh in this test only. The production projection and peak writer are executed. */
internal class LiveProfitFixture9465(private val ts: TokenState) : AutoCloseable {
    private val p = ts.position
    private val raw = BigDecimal.valueOf(p.qtyToken).movePointRight(6).toBigIntegerExact()
    @Suppress("UNCHECKED_CAST")
    private val rows = C::class.java.getDeclaredField("positions").apply { isAccessible = true }.get(C)
        as MutableMap<String, C.Position>
    private val revision = C::class.java.getDeclaredField("muts").apply { isAccessible = true }.get(C) as AtomicLong
    private val lock = C::class.java.getDeclaredField("lock").apply { isAccessible = true }.get(C) as ReentrantLock
    @Suppress("UNCHECKED_CAST")
    private val attempts = Q::class.java.getDeclaredField("attempts").apply { isAccessible = true }.get(Q) as MutableMap<String, Long>
    @Suppress("UNCHECKED_CAST")
    private val quotes = Q::class.java.getDeclaredField("quotes").apply { isAccessible = true }.get(Q) as MutableMap<String, Q.Quote8189>
    private val oldQuote = quotes[ts.mint]
    private val oldAttempt = attempts[ts.mint]
    private val old: C.Position?
    init {
        require(p.positionId.isNotBlank() && !p.isPaperPosition)
        val canonical = C.Position(positionId = p.positionId, mode = "LIVE", mint = ts.mint, symbol = ts.symbol,
            lane = p.tradingMode, runId = "9465-fixture", openedAtMs = p.entryTime, entryCostSol = p.costSol,
            remainingQtyRaw = raw, originalQtyRaw = raw, soldCostBasisSol = 0.0, realizedPnlSol = 0.0,
            realizedProceedsSol = 0.0, feesSol = 0.0, tokenDecimals = 6, quantityScale = 6,
            lifecycle = C.Lifecycle.OPEN, lastMutationMs = p.entryTime, quarantineReason = "",
            entryPriceUsd = p.entryPrice, entryPriceSource = "CHAIN", entryPoolAddress = "9465-fixture-pool")
        lock.lock()
        old = try { rows.put(p.positionId, canonical).also { revision.incrementAndGet() } } finally { lock.unlock() }
    }
    fun mark(net: Double, rawReturn: Double = net, atMs: Long = System.currentTimeMillis(), quotePositionId: String = p.positionId,
             reservePool9499: String? = null) {
        ts.lastPrice = p.entryPrice * (1.0 + rawReturn / 100.0)
        ts.lastPriceUpdate = atMs
        attempts[ts.mint] = System.currentTimeMillis()
        quotes[ts.mint] = Q.Quote8189(ts.lastPrice, atMs, raw,
            p.costSol * (1.0 + net / 100.0) + CostMeter8151.sellLegFixedSol8151(), positionId8521 = quotePositionId,
            source = if (reservePool9499 == null) Q.SOURCE_8189 else "VENUE_RESERVE_POOL",
            lotId9496 = quotePositionId,
            openedAt9496 = p.entryTime, scale9496 = 6, reservePool9499 = reservePool9499.orEmpty())
        P.ratchetPeak8080(ts, rawReturn, "9465_TEST")
    }
    fun confirmQuarter9499() {
        // Emulate a restored canonical partial with a stale runtime projection.
        lock.lock()
        try {
            val row = rows.getValue(p.positionId)
            rows[p.positionId] = row.copy(lifecycle = C.Lifecycle.PARTIALLY_CLOSED,
                soldCostBasisSol = p.costSol * 0.25, remainingQtyRaw = raw - raw.shiftRight(2))
            revision.incrementAndGet()
        } finally { lock.unlock() }
    }
    fun loseQuote() { quotes.remove(ts.mint); attempts[ts.mint] = System.currentTimeMillis() }
    override fun close() {
        lock.lock()
        try { if (old == null) rows.remove(p.positionId) else rows[p.positionId] = old; revision.incrementAndGet() }
        finally { lock.unlock() }
        if (oldQuote == null) quotes.remove(ts.mint) else quotes[ts.mint] = oldQuote
        if (oldAttempt == null) attempts.remove(ts.mint) else attempts[ts.mint] = oldAttempt
    }
}

class Aate9465ProfitConsumerTest {
    private fun token(tag: String, paper: Boolean = false): TokenState {
        val mint = "Return9465_${tag}_${System.nanoTime()}"
        return TokenState(mint, symbol = "FIXTURE", position = Position(qtyToken = 100.0, entryPrice = 1.0,
            costSol = 1.0, entryTime = System.currentTimeMillis() - 120_000L, tradingMode = "MOONSHOT",
            isPaperPosition = paper, positionId = "${if (paper) "PAPER" else "LIVE"}:$mint",
            entryPolicySnapshot = "style=DIAMOND_HANDS_RUNNER", entryLiquidityUsd = 1_000_000.0),
            lastPrice = 1.0, lastPriceUpdate = System.currentTimeMillis(), lastLiquidityUsd = 1_000_000.0)
    }

    @Test fun stopIdentityAloneCannotRefreshAProfitWindow() {
        val ts = token("lot_binding")
        LiveProfitFixture9465(ts).use { f ->
            val at = System.currentTimeMillis() - 100L
            f.mark(50.0, atMs = at)
            val current = Q.fresh8189(ts.mint, at)!!
            assertEquals(ts.position.positionId, current.lotId9496)
            for (bad in listOf(current.copy(lotId9496 = ""), current.copy(openedAt9496 = ts.position.entryTime - 1L),
                current.copy(positionId8521 = "other"), current.copy(scale9496 = 9))) {
                Q.putForTest8189(ts.mint, bad)
                assertNull(Q.fresh8189(ts.mint, at))
            }
            Q.putForTest8189(ts.mint, current)
            assertSame(current, Q.fresh8189(ts.mint, at))
            f.confirmQuarter9499()
            assertNull(Q.fresh8189(ts.mint, at))
        }
    }

    @Test fun theSameCachedQuoteReusesItsImmutableCheckpointRecord() {
        val ts = token("checkpoint_reuse")
        LiveProfitFixture9465(ts).use { f ->
            val at = System.currentTimeMillis() - 1000L
            f.mark(64.0, 232.55, at)
            val original = ts.position.profitWitness9465!!
            f.mark(64.0, 232.55, at)
            assertSame(original, ts.position.profitWitness9465)
            f.mark(60.0, 224.0, at + 1L)
            assertNotSame(original, ts.position.profitWitness9465)
            assertEquals(64.0, ts.position.profitWitness9465!!.peakPct, 1e-9)
            assertEquals(at + 1L, ts.position.profitWitness9465!!.markAtMs)
        }
    }

    @Test fun remainingProfitabilityAndLifecycleFloorsReadTheActualEconomicPair() {
        val ts = token("remaining_floors")
        val strategy = LifecycleStrategy({ com.lifecyclebot.data.BotConfig() })
        LiveProfitFixture9465(ts).use { f ->
            val at = System.currentTimeMillis() - 1000L
            f.mark(64.0, 250.0, at); f.mark(20.0, 142.0, at + 1)
            assertNotNull(ProfitabilityLayer.checkTrailingStop(ts))
            assertTrue(strategy.liveMilestoneExit9465(ts, 142.0))
            f.mark(60.0, 224.0, at + 2)
            assertNull(ProfitabilityLayer.checkTrailingStop(ts))
            assertFalse(strategy.liveMilestoneExit9465(ts, 224.0))
            f.loseQuote()
            assertNull(ProfitabilityLayer.checkTrailingStop(ts))
            assertFalse(strategy.liveMilestoneExit9465(ts, 224.0))
        }
    }

    @Test fun theClockDoorUsesNetDrawdownAlongsideTheTokensRawTrendEvidence() {
        val ts = token("clock")
        val now = System.currentTimeMillis()
        ts.history.addLast(com.lifecyclebot.data.Candle(now - 3_600_001L, 2.40, 100_000.0, 1000.0, 1000.0))
        ts.history.addLast(com.lifecyclebot.data.Candle(now - 900_001L, 2.40, 100_000.0, 1000.0, 1000.0))
        ts.lastBuyPressurePct = 60.0; ts.buyPressureObservedAtMs8084 = now
        LiveProfitFixture9465(ts).use { f ->
            f.mark(64.0, 250.0, now - 1000); f.mark(20.0, 142.0, now - 999)
            assertFalse(com.lifecyclebot.engine.truth.HoldSupport8964.holdMeme8964(ts, "TIME_EXIT"))
            f.mark(60.0, 224.0, now - 998)
            assertTrue(com.lifecyclebot.engine.truth.HoldSupport8964.holdMeme8964(ts, "TIME_EXIT"))
            assertFalse(com.lifecyclebot.engine.truth.HoldSupport8964.holdMeme8964(ts, "RUG_TIMEOUT"))
            f.loseQuote()
            assertFalse(com.lifecyclebot.engine.truth.HoldSupport8964.holdMeme8964(ts, "TIME_EXIT"))
        }
    }

    @Test fun quoteCorrectionPreservesAnActualRawHighAcrossTypedCheckpointRestart() {
        val ts = token("raw_quote_restore")
        LiveProfitFixture9465(ts).use { f ->
            val at = System.currentTimeMillis() - 1000L
            f.mark(64.0, 250.0, at)
            val checkpoint = com.lifecyclebot.data.PositionProfitWitness9465.fromJson9465(ts.position.profitWitness9465!!.toJson9465())!!
            assertEquals(3.5, checkpoint.rawHighUsd, 0.0)
            P.resetProfitWitnessForTest9465(); ts.position.profitWitness9465 = checkpoint
            ts.lastPrice = 5.0; ts.position.highestPrice = 1.5
            ProfitExitTruth8163.reconcileMark8237(ts, 100_000_000L, 3_000_000_000L, 100.0, at + 1)
            assertEquals(3.0, ts.lastPrice, 0.0)
            assertEquals(3.5, ts.position.highestPrice, 0.0)
            assertEquals(64.0, ts.position.peakGainPct, 1e-9)
        }
    }

    @Test fun checkpointProofRestoresOnlyAfterTheActualFreshCanonicalQuote() {
        val ts = token("restore")
        LiveProfitFixture9465(ts).use { f ->
            val at = System.currentTimeMillis() - 2000L
            f.mark(64.0, 232.55, at)
            val checkpoint = com.lifecyclebot.data.PositionProfitWitness9465.fromJson9465(ts.position.profitWitness9465!!.toJson9465())!!
            P.resetProfitWitnessForTest9465()
            ts.position.profitWitness9465 = checkpoint
            f.loseQuote()
            assertNull(P.profitReturn9465(ts))
            f.mark(20.0, 142.0, at + 1L)
            val restored = P.profitReturn9465(ts)!!
            assertEquals(64.0, restored.peakPct, 1e-9)
            assertEquals(20.0, restored.pnlPct, 1e-9)
            assertEquals(64.0, ts.position.peakGainPct, 1e-9)
            assertEquals(2.42, ts.lastPrice, 1e-9)
        }
    }

    @Test fun aMismatchedCheckpointUnitCannotRearmTheActualHistoricalPeak() {
        val ts = token("restore_corrected")
        LiveProfitFixture9465(ts).use { f ->
            val at = System.currentTimeMillis() - 2000L
            f.mark(64.0, 232.55, at)
            ts.position.profitWitness9465 = ts.position.profitWitness9465!!.copy(denominator = .02)
            P.resetProfitWitnessForTest9465()
            f.mark(20.0, 142.0, at + 1L)
            assertEquals(20.0, P.profitReturn9465(ts)!!.peakPct, 1e-9)
            assertEquals(64.0, ts.position.peakGainPct, 1e-9)
        }
    }

    @Test fun theActualNetFloorDoesNotChargeTheRoundTripTwice() {
        assertTrue(GreenFloor8363.floor8363(8.0, 4.0).isNaN()) // recorded baseline's double-charge counterexample
        val ts = token("cost")
        LiveProfitFixture9465(ts).use { f ->
            val at = System.currentTimeMillis() - 1000L
            f.mark(8.0, 116.0, at)
            assertEquals(0.5, GreenFloor8363.floorFor8363(ts), 1e-9)
            f.mark(2.0, 104.0, at + 1L)
            assertFalse(GreenFloor8363.breachedFor8363(ts, 104.0))
            f.mark(0.4, 100.8, at + 2L)
            assertTrue(GreenFloor8363.breachedFor8363(ts, 100.8))
        }
        assertEquals(4.0, GreenFloor8363.comparableCost9465(ExitReturnBasis9465.PRICE_RETURN, 4.0), 0.0)
        assertEquals(0.0, GreenFloor8363.comparableCost9465(ExitReturnBasis9465.NET_SOL_ON_COST, 4.0), 0.0)
        assertTrue(GreenFloor8363.floor8363(6.0, 0.0).isNaN())
        assertEquals(GreenFloor8363.floor8363(25.0, 4.0), GreenFloor8363.floor8363(25.0, 0.0), 0.0)
    }

    @Test fun ordinarySameBasisRunnerStillHoldsAboveItsFloorAndExitsAtTheObservedCrossing() {
        val ts = token("ordinary")
        LiveProfitFixture9465(ts).use { f ->
            val at = System.currentTimeMillis() - 1000L
            val exits = mutableListOf<String>()
            f.mark(100.0, atMs = at)
            RunnerGrab7967.heldExit7967(ts, ts.lastPrice, at) { _, _, why -> exits += why }
            f.mark(70.0, atMs = at + 1L)
            RunnerGrab7967.heldExit7967(ts, ts.lastPrice, at + 1L) { _, _, why -> exits += why }
            assertTrue(exits.toString(), exits.isEmpty())
            f.mark(64.0, atMs = at + 2L)
            RunnerGrab7967.heldExit7967(ts, ts.lastPrice, at + 2L) { _, _, why -> exits += why }
            assertEquals(1, exits.size)
            assertTrue(exits.single().startsWith("RUNNER_GREEN_FLOOR_8363"))
        }
    }

    @Test fun missingOrWrongLotAuthorityReleasesTheOrdinaryRunnerDoor() {
        val ts = token("missing")
        LiveProfitFixture9465(ts).use { f ->
            f.mark(64.0, 231.0)
            f.loseQuote()
            assertNull(P.profitReturn9465(ts))
            assertNull(RunnerGrab7967.deferSell7967(ts, "RAPID_TRAILING_STOP"))
            f.mark(50.0, 202.0, quotePositionId = "LIVE:other-lot")
            assertNull(P.profitReturn9465(ts))
            assertNull(RunnerGrab7967.deferSell7967(ts, "RAPID_TRAILING_STOP"))
        }
    }

    @Test fun theHoldLayerCarriesItsComparableCurrentAlongWithTheFloor() {
        val ts = token("level")
        LiveProfitFixture9465(ts).use { f ->
            val at = System.currentTimeMillis() - 1000L
            f.mark(64.0, 231.0, at); f.mark(20.0, 142.0, at + 1)
            val level = RunnerTrail8419.holdLayerLevelFor8419(ts, "MOONSHOT", "MOONSHOT", runnerPosition = true)!!
            assertEquals(20.0, level.currentPct9465, 1e-9)
            assertEquals(64.0, level.peakPct9465, 1e-9)
            assertTrue(level.currentPct9465 <= level.levelPct)
            assertTrue("raw price would miss this crossing", 142.0 > level.levelPct)
            f.loseQuote()
            assertNull(RunnerTrail8419.holdLayerLevelFor8419(ts, "MOONSHOT", "MOONSHOT", runnerPosition = true))
        }
    }

    @Test fun aFreshWindowAfterMetadataLossCanArmAgainBelowTheRetainedHigh() {
        val ts = token("restart")
        ts.position.peakGainPct = 1000.0
        LiveProfitFixture9465(ts).use { f ->
            val at = System.currentTimeMillis() - 1000L
            assertNull(P.profitReturn9465(ts))
            f.mark(8.0, 116.0, at)
            assertEquals(8.0, P.profitReturn9465(ts)!!.peakPct, 1e-9)
            f.mark(0.4, 100.8, at + 1L)
            assertTrue(GreenFloor8363.breachedFor8363(ts, 100.8))
            assertEquals(1000.0, ts.position.peakGainPct, 0.0)
        }
    }

    @Test fun lifecycleGivebackAndUnknownWindowReleaseTheOrdinaryDoors() {
        val ts = token("lifecycle")
        LiveProfitFixture9465(ts).use { f ->
            LifecycleEvidence8189.noteSetupProven8189(ts, true)
            val at = System.currentTimeMillis() - 1000L
            f.mark(64.0, 231.0, at); f.mark(20.0, 142.0, at + 1L)
            assertNull(LifecycleHold8065.defer8065(ts, "RAPID_TRAILING_STOP"))
            val exits = mutableListOf<String>()
            LifecycleHold8065.onMark8065(ts, ts.lastPrice, at + 1L) { _, _, why -> exits += why }
            assertTrue(exits.single().startsWith("LIFECYCLE_GREEN_FLOOR_8363"))
            f.loseQuote()
            assertNull(LifecycleHold8065.defer8065(ts, "RAPID_TRAILING_STOP"))
            assertFalse(LifecycleHold8065.partialHeld8065(ts, "ORDINARY_PARTIAL"))
        }
    }

    @Test fun lifecyclePromotionDoesNotBorrowALegacyPeakAfterMetadataLoss() {
        val ts = token("promotion")
        ts.position.peakGainPct = 1000.0
        LiveProfitFixture9465(ts).use { f ->
            f.mark(20.0, 142.0)
            LifecycleEvidence8189.noteSetupProven8189(ts, false)
            assertNotEquals(LifecycleEvidence8189.Evidence8189.PROVEN_PEAK,
                LifecycleEvidence8189.evidenceFor8189(ts, "MOONSHOT"))
            assertEquals(1000.0, ts.position.peakGainPct, 0.0)
        }
    }

    @Test fun aRetainedTailUsesItsNetFloorAndReleasesWhenItsComparisonIsUnknown() {
        val ts = token("tail")
        @Suppress("UNCHECKED_CAST")
        val tails = TailBag8034::class.java.getDeclaredField("tails").apply { isAccessible = true }.get(TailBag8034)
            as MutableMap<String, TailBag8034.Tail>
        val old = tails.put(ts.mint, TailBag8034.Tail(ts.position.entryTime, System.currentTimeMillis(), 0))
        try {
            LiveProfitFixture9465(ts).use { f ->
                val at = System.currentTimeMillis() - 1000L
                f.mark(64.0, 231.0, at); f.mark(50.0, 202.0, at + 1L)
                assertEquals(TailBag8034.Decision.Hold, TailBag8034.decide8034(ts, "ORDINARY_TRAIL"))
                f.mark(20.0, 142.0, at + 2L)
                assertEquals(TailBag8034.Decision.Pass, TailBag8034.decide8034(ts, "ORDINARY_TRAIL"))
                f.loseQuote()
                assertEquals(TailBag8034.Decision.Pass, TailBag8034.decide8034(ts, "ORDINARY_TRAIL"))
            }
        } finally { if (old == null) tails.remove(ts.mint) else tails[ts.mint] = old }
    }

    @Test fun paperRetainsItsPriceBasisAndRawStopsStillPass() {
        val paper = token("paper", paper = true)
        paper.position.peakGainPct = 25.0
        paper.lastPrice = 1.09
        assertEquals(16.25, GreenFloor8363.floorFor8363(paper), 1e-9)
        assertTrue(GreenFloor8363.breachedFor8363(paper, 9.0))
        val live = token("hard")
        LiveProfitFixture9465(live).use { f ->
            f.mark(-50.0)
            val exits = mutableListOf<String>()
            RunnerGrab7967.heldExit7967(live, live.lastPrice, System.currentTimeMillis()) { _, _, why -> exits += why }
            assertTrue(exits.single().startsWith("RUNNER_HARD_STOP_7967"))
        }
    }
}
