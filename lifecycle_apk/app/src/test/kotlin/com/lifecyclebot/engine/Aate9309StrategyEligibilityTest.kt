package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.EconomicPurityGate6504
import com.lifecyclebot.engine.truth.LearningQuarantineGate6470
import com.lifecyclebot.engine.truth.QuantityInvariantAuthority6500
import com.lifecyclebot.engine.truth.StrategyEligibility9309
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport
import java.util.concurrent.locks.ReentrantLock
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*

class Aate9309StrategyEligibilityTest {
    @Before fun setup() = resetAuthorities()
    @After fun cleanup() = resetAuthorities()

    private fun resetAuthorities() {
        QuantityInvariantAuthority6500.resetForTest()
        LearningQuarantineGate6470.resetForTest()
        EconomicPurityGate6504.clearForTest()
    }

    private fun row(id: String, pct: Double = 1100.0, ts: Long = 1_700_000_000_000L) = Trade(
        side = "SELL", mode = "live", sol = 0.1 * (1.0 + pct / 100.0), price = 1.0, ts = ts,
        reason = "TP", pnlSol = pct / 1000.0, pnlPct = pct, mint = "synthetic-mint-9309-$id",
        positionId = "synthetic-position-9309-$id", sig = "synthetic-sell-9309-$id",
        entryTsMs = ts - 60_000L, entryCostSol = 0.1, entryPriceSnapshot = 1.0,
        proofState = "LIVE_FINALIZED", tradingMode = "QUALITY",
    )

    private fun field(name: String): Any = StrategyTruthLedger::class.java.getDeclaredField(name)
        .apply { isAccessible = true }.get(StrategyTruthLedger)

    private fun memo(row: Trade): Any = StrategyTruthLedger::class.java
        .getDeclaredMethod("forensicVerdictOnce7344", Trade::class.java).apply { isAccessible = true }
        .invoke(StrategyTruthLedger, row)

    @Test fun quantityReleaseRestoresTheSameWinningRowWithoutANewJournalTrade() {
        val t = row("quantity-release")
        val raw = listOf(t)
        val journal = TradeHistoryStore.journalRevision7343()
        val identity = memo(t)
        QuantityInvariantAuthority6500.markInvariantBroken(t.mint, "REPAIR_PENDING")
        val excluded = StrategyTruthLedger.clean(raw, 7)
        assertTrue(excluded.rows.isEmpty())
        QuantityInvariantAuthority6500.release(t.mint)
        val restored = StrategyTruthLedger.clean(raw, 7)
        assertEquals(journal, TradeHistoryStore.journalRevision7343())
        assertEquals(1100.0, restored.rows.single().pnlPct, 0.0)
        assertSame(identity, memo(t))
        assertNotSame(excluded, restored)
        assertSame(restored, StrategyTruthLedger.clean(raw.toList(), 7))
    }

    @Test fun economicMarkAndProvenClearBothInvalidateTheSameCompletedRead() {
        val t = row("economic")
        val raw = listOf(t)
        val before = StrategyTruthLedger.clean(raw, 7)
        assertEquals(1, before.rows.size)
        EconomicPurityGate6504.markUntrusted(t.mint, "BASIS_PENDING")
        val excluded = StrategyTruthLedger.clean(raw, 7)
        assertTrue(excluded.rows.isEmpty())
        assertEquals(1, excluded.audit.forensicExcluded)
        EconomicPurityGate6504.clearUntrusted(t.mint)
        val restored = StrategyTruthLedger.clean(raw, 7)
        assertEquals(before, restored)
        assertNotSame(before, restored)
    }

    @Test fun historicalMintQuarantineCannotBorrowThePreviouslyAllowedPopulation() {
        val t = row("historical")
        val raw = listOf(t)
        val journal = TradeHistoryStore.journalRevision7343()
        assertEquals(1, StrategyTruthLedger.clean(raw, 7).rows.size)
        LearningQuarantineGate6470.quarantineMint(t.mint, "CORRUPT_LOT")
        val excluded = StrategyTruthLedger.clean(raw, 7)
        assertTrue(excluded.rows.isEmpty())
        assertEquals(1, excluded.audit.forensicExcluded)
        assertEquals(journal, TradeHistoryStore.journalRevision7343())
        assertSame(excluded, StrategyTruthLedger.clean(raw, 7))
    }

    @Test fun noOpMarksBlankKeysAndPositionOnlyRecordsDoNotInventMintChanges() {
        val t = row("no-op")
        val before = StrategyEligibility9309.revision9309()
        QuantityInvariantAuthority6500.release(t.mint)
        EconomicPurityGate6504.clearUntrusted(t.mint)
        QuantityInvariantAuthority6500.markInvariantBroken("", "NONE")
        LearningQuarantineGate6470.quarantineMint("", "NONE")
        EconomicPurityGate6504.markUntrusted("", "NONE")
        LearningQuarantineGate6470.quarantinePositionId(t.positionId, "BASIS_UNCERTAIN_7807:test")
        assertTrue(LearningQuarantineGate6470.releaseProvenBasis8308(t.positionId))
        assertEquals(before, StrategyEligibility9309.revision9309())
        QuantityInvariantAuthority6500.markInvariantBroken(t.mint, "FIRST")
        val changed = StrategyEligibility9309.revision9309()
        assertEquals(before + 1L, changed)
        QuantityInvariantAuthority6500.markInvariantBroken(t.mint, "SECOND")
        assertEquals(changed, StrategyEligibility9309.revision9309())
    }

    @Test fun resettingMembershipAdvancesRatherThanReusingAnEarlierEpoch() {
        val t = row("reset")
        EconomicPurityGate6504.markUntrusted(t.mint, "PENDING")
        QuantityInvariantAuthority6500.markInvariantBroken(t.mint, "PENDING")
        LearningQuarantineGate6470.quarantineMint(t.mint, "PENDING")
        val marked = StrategyEligibility9309.revision9309()
        resetAuthorities()
        assertEquals(marked + 3L, StrategyEligibility9309.revision9309())
        val released = StrategyEligibility9309.revision9309()
        resetAuthorities()
        assertEquals(released, StrategyEligibility9309.revision9309())
        EconomicPurityGate6504.markUntrusted(t.mint, "PENDING_AGAIN")
        assertTrue(StrategyEligibility9309.revision9309() > released)
    }

    @Test fun clearingOneAuthorityNeverReleasesAnotherAuthoritysQuarantine() {
        val t = row("independent")
        val raw = listOf(t)
        EconomicPurityGate6504.markUntrusted(t.mint, "PRICE_PENDING")
        QuantityInvariantAuthority6500.markInvariantBroken(t.mint, "QUANTITY_PENDING")
        assertTrue(StrategyTruthLedger.clean(raw, 7).rows.isEmpty())
        EconomicPurityGate6504.clearUntrusted(t.mint)
        assertTrue(StrategyTruthLedger.clean(raw, 7).rows.isEmpty())
        QuantityInvariantAuthority6500.release(t.mint)
        assertEquals(1100.0, StrategyTruthLedger.clean(raw, 7).rows.single().pnlPct, 0.0)
    }

    @Test fun actualQuantityEconomicFailurePublishesMembershipBeforeReturning() {
        val t = row("economic-quantity")
        val raw = listOf(t)
        assertEquals(1, StrategyTruthLedger.clean(raw, 7).rows.size)
        val before = StrategyEligibility9309.revision9309()
        val bad = Position(qtyToken = 10.0, entryPrice = 1.0, costSol = 10.0,
            entryPriceSource = "TEST_USD", isPaperPosition = true)
        assertFalse(QuantityInvariantAuthority6500.check(t.mint, bad).ok)
        assertEquals(before + 1L, StrategyEligibility9309.revision9309())
        assertTrue(StrategyTruthLedger.clean(raw, 7).rows.isEmpty())
    }

    @Test fun actualProjectionFailureAndBothAutomaticReleasePathsVersionTheRead() {
        val t = row("projection")
        val raw = listOf(t)
        val canonical = CanonicalPositionAuthority6441.Position(
            positionId = t.positionId, mode = "paper", mint = t.mint, symbol = "SYNTHETIC", lane = "QUALITY",
            runId = "test9309", openedAtMs = 1L, entryCostSol = 0.1, remainingQtyRaw = BigInteger.valueOf(100L),
            originalQtyRaw = BigInteger.valueOf(100L), soldCostBasisSol = 0.0, realizedPnlSol = 0.0,
            realizedProceedsSol = 0.0, feesSol = 0.0, tokenDecimals = 0, quantityScale = 0,
            lifecycle = CanonicalPositionAuthority6441.Lifecycle.OPEN, lastMutationMs = 1L,
            quarantineReason = "", entryPriceUsd = 0.1, entryPriceSource = "TEST_USD",
        )
        withCanonical(canonical) {
            val good = Position(qtyToken = 100.0, entryPrice = 0.1, costSol = 0.1,
                entryPriceSource = "TEST_USD", positionId = t.positionId, isPaperPosition = true)
            assertEquals(1, StrategyTruthLedger.clean(raw, 7).rows.size)
            val before = StrategyEligibility9309.revision9309()
            assertFalse(QuantityInvariantAuthority6500.check(t.mint, good.copy(qtyToken = 200.0)).ok)
            assertEquals(before + 1L, StrategyEligibility9309.revision9309())
            assertTrue(StrategyTruthLedger.clean(raw, 7).rows.isEmpty())
            assertTrue(QuantityInvariantAuthority6500.check(t.mint, good).ok)
            assertEquals(before + 2L, StrategyEligibility9309.revision9309())
            assertEquals(1, StrategyTruthLedger.clean(raw, 7).rows.size)
            QuantityInvariantAuthority6500.markInvariantBroken(t.mint, "runtime_projection_vs_canonical_raw:test")
            assertTrue(StrategyTruthLedger.clean(raw, 7).rows.isEmpty())
            // Same canonical object and runtime values exercise the existing cached PASS release path.
            assertTrue(QuantityInvariantAuthority6500.check(t.mint, good).ok)
            assertEquals(before + 4L, StrategyEligibility9309.revision9309())
            assertEquals(1100.0, StrategyTruthLedger.clean(raw, 7).rows.single().pnlPct, 0.0)
        }
    }

    @Test fun aPostMarkReadCannotJoinOrRetainTheOlderInFlightBuild() = inFlightTransition(false)
    @Test fun aPostReleaseReadCannotJoinOrRetainTheOlderInFlightBuild() = inFlightTransition(true)

    private fun inFlightTransition(release: Boolean) {
        val t = row("inflight-$release")
        val raw = listOf(t)
        if (release) EconomicPurityGate6504.markUntrusted(t.mint, "PENDING")
        val oldEpoch = StrategyEligibility9309.revision9309()
        val oldAnswer = AtomicReference<StrategyTruthLedger.Result?>()
        val newAnswer = AtomicReference<StrategyTruthLedger.Result?>()
        val failure = AtomicReference<Throwable?>()
        fun reader(out: AtomicReference<StrategyTruthLedger.Result?>) = Thread {
            try { out.set(StrategyTruthLedger.clean(raw, 7)) } catch (t: Throwable) { failure.compareAndSet(null, t) }
        }
        val old = reader(oldAnswer)
        val current = reader(newAnswer)
        @Suppress("UNCHECKED_CAST")
        val reads = field("cleanReads9306") as StrategyCleanReads9306<Any, Any>
        try {
            // Pause the actual ledger at its existing row-memo monitor, outside the eligibility/cache locks.
            synchronized(field("forensicVerdicts7344")) {
                old.start()
                await { old.state == Thread.State.BLOCKED && reads.activeCount9306() == 1 }
                if (release) EconomicPurityGate6504.clearUntrusted(t.mint)
                else EconomicPurityGate6504.markUntrusted(t.mint, "NEW_QUARANTINE")
                current.start()
                await { current.state == Thread.State.BLOCKED && reads.activeCount9306() == 2 }
            }
            old.join(5_000L); current.join(5_000L)
            assertFalse(old.isAlive); assertFalse(current.isAlive); assertNull(failure.get())
            val expected = if (release) 1 else 0
            assertEquals(expected, newAnswer.get()!!.rows.size)
            assertEquals(0, reads.activeCount9306())
            assertSame(newAnswer.get(), StrategyTruthLedger.clean(raw, 7))
            @Suppress("UNCHECKED_CAST")
            val cache = field("cleanCache7319") as Map<StrategyCleanCorpus9306<Trade>, Any>
            synchronized(field("cleanCacheLock")) {
                val keys = cache.keys.filter { it.rows9306().any { row -> row === t } }
                assertEquals(1, keys.size)
                val epoch = keys.single().javaClass.getDeclaredField("eligibilityRevision9309")
                    .apply { isAccessible = true }.getLong(keys.single())
                assertNotEquals(oldEpoch, epoch)
                assertEquals(StrategyEligibility9309.revision9309(), epoch)
            }
        } finally {
            old.join(5_000L); if (current.state != Thread.State.NEW) current.join(5_000L)
        }
    }

    @Test fun unrelatedTransitionsPreserveWinningPartialAndLosingEconomicsWithinTheCacheBound() {
        val winner = row("retained-winner")
        val runner = row("retained-partial", -10.0, 100L).copy(mode = "paper", proofState = "PAPER_SIMULATED")
        val partial = runner.copy(side = "PARTIAL_SELL", ts = 90L, sig = "partial9309",
            sol = 0.16, pnlSol = 0.06, pnlPct = 60.0, remainingQtyToken = 1.0)
        val loss = row("retained-loss", -50.0, 180L)
        val raw = listOf(winner, runner, partial, loss)
        val first = StrategyTruthLedger.clean(raw, 100)
        assertEquals(3, first.rows.size)
        assertEquals(1100.0, first.rows.single { it.positionId == winner.positionId }.pnlPct, 0.0)
        assertEquals(-50.0, first.rows.single { it.positionId == loss.positionId }.pnlPct, 0.0)
        val folded = first.rows.single { it.positionId == runner.positionId }
        assertEquals(0.05, folded.pnlSol, 1e-12)
        assertEquals(0.20, folded.entryCostSol, 1e-12)
        assertEquals(25.0, folded.pnlPct, 1e-10)
        repeat(40) { index ->
            EconomicPurityGate6504.markUntrusted("unrelated9309-$index", "PENDING")
            val refreshed = StrategyTruthLedger.clean(raw, 100)
            assertEquals(first, refreshed)
            assertNotSame(first, refreshed)
        }
        synchronized(field("cleanCacheLock")) { assertTrue((field("cleanCache7319") as Map<*, *>).size <= 16) }
    }

    @Test fun frozenCorpusIdentityIncludesTheEligibilityEpochWithoutCopyingTradeRows() {
        val raw = listOf(row("epoch-key"))
        val old = StrategyCleanCorpus9306(1L, 7, raw, 42, 5L).frozen9306()
        assertEquals(old, StrategyCleanCorpus9306(1L, 7, raw.toList(), 42, 5L))
        assertNotEquals(old, StrategyCleanCorpus9306(1L, 7, raw, 42, 6L))
        assertSame(raw.single(), old.rows9306().single())
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!condition() && System.nanoTime() < deadline) LockSupport.parkNanos(1_000_000L)
        assertTrue("actual ledger did not reach the expected bounded concurrency seam", condition())
    }

    private fun withCanonical(p: CanonicalPositionAuthority6441.Position, block: () -> Unit) {
        fun authorityField(name: String): Any = CanonicalPositionAuthority6441::class.java.getDeclaredField(name)
            .apply { isAccessible = true }.get(CanonicalPositionAuthority6441)
        @Suppress("UNCHECKED_CAST")
        val rows = authorityField("positions") as MutableMap<String, CanonicalPositionAuthority6441.Position>
        val revision = authorityField("muts") as AtomicLong
        val lock = authorityField("lock") as ReentrantLock
        lock.lock()
        val old = try { rows.put(p.positionId, p).also { revision.incrementAndGet() } } finally { lock.unlock() }
        try { block() } finally {
            lock.lock()
            try {
                if (old == null) rows.remove(p.positionId) else rows[p.positionId] = old
                revision.incrementAndGet()
            } finally { lock.unlock() }
        }
    }
}
