package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.SellRouteRace8083 as Race
import com.lifecyclebot.engine.truth.AccountingIntegrity7948 as Ledger
import com.lifecyclebot.engine.truth.AdmissionEdge8180 as Admission
import com.lifecyclebot.engine.truth.BalanceStake9725 as Stake
import com.lifecyclebot.engine.truth.CandidateAdmission8136 as Candidate
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Lots
import com.lifecyclebot.engine.truth.EconomicEventSchema6464 as Cash
import com.lifecyclebot.engine.truth.EntryEconomics8329 as Entry
import com.lifecyclebot.engine.truth.LiveRiskPolicy7807 as Risk
import com.lifecyclebot.engine.truth.MinPromotion8188 as Min
import com.lifecyclebot.engine.truth.OrderSizeResolver6441 as Resolver
import com.lifecyclebot.engine.truth.Promotion9879 as Promotion
import com.lifecyclebot.engine.truth.TradeTape8100 as Tape
import com.lifecyclebot.network.RaydiumSellRoute7311 as Ray
import com.lifecyclebot.network.SignedTxLedger8085 as Signed
import java.math.BigInteger
import java.util.concurrent.CompletableFuture
import org.junit.Assert.*
import org.junit.Test

class Aate9885ExecutionRepairsTest {
    @Test fun staleSealCanTakeAnExecutedWitnessWithoutChangingItsClock() {
        val now = 100_000L
        fun mark(age: Long = 350L, curve: String = Tape.VENUE_CURVE_8285, sig: String = "signed",
                 inferred: Boolean = false, sourceTime: Boolean = true, solUsd: Double = 60.0,
                 last: Long = 26_201L) = Entry.curveSeal9885(
            Tape.Trade(now - age, 0.00000005, 0.005, true, source = "pump", pool = curve, signature = sig,
                recvMs = now, tokenQty = 100_000.0, inferred = inferred, sourceTimeKnown8386 = sourceTime,
                liveSigned9885 = sig.isNotBlank()),
            solUsd, now, now - last)
        val ring = Tape.TapeBuf9652()
        val feed = com.lifecyclebot.engine.truth.MintInterner9650.intern("pump")
        val venue = com.lifecyclebot.engine.truth.MintInterner9650.intern(Tape.VENUE_CURVE_8285)
        ring.insertOrdered(now - 350L, 0.00000005, 0.005, true, false, feed, venue, now, 100_000.0, false, true, true)
        ring.insertOrdered(now - 500L, 0.00000005, 0.005, true, false, feed, venue, now, 100_000.0, false, true)
        assertNull(Entry.curveSeal9885(ring.materialize(0), 60.0, now, now - 26_201L))
        val ref = Entry.curveSeal9885(ring.materialize(1), 60.0, now, now - 26_201L)!!
        assertEquals(0.000003, ref.priceUsd, 1e-14)
        assertEquals(now - 350L, ref.atMs)
        assertEquals("pump", ref.source)
        assertNotNull(mark(last = 12_195L))
        assertNull(mark(last = 1_000L))
        assertNull(mark(age = -1L))
        assertNull(mark(age = 5_001L))
        assertNull(mark(curve = "other pool"))
        assertNull(mark(sig = ""))
        assertNull(mark(inferred = true))
        assertNull(mark(sourceTime = false))
        assertNull(mark(solUsd = Double.NaN))
    }

    @Test fun failedQuoteSkipsRetryOnlyForFreshUnsentMatchingAlternative() {
        val f = CompletableFuture<Ray.Built?>()
        val r = Race.Race(f, 10_000L, 150L, 500)
        assertFalse(r.readyAfterFailure9885(150L, 10_001L))
        f.complete(Ray.Built(listOf("unsigned"), 4_000L, 0L))
        assertTrue(r.readyAfterFailure9885(150L, 10_001L))
        assertTrue(r.rotationAllowed9885(false, null, false))
        assertFalse(r.rotationAllowed9885(true, null, false))
        assertFalse(r.rotationAllowed9885(false, "VENUE_BLOCKED", false))
        assertFalse(r.rotationAllowed9885(false, null, true))
        assertFalse(r.readyAfterFailure9885(151L, 10_001L))
        assertFalse(r.readyAfterFailure9885(150L, 9_999L))
        assertFalse(r.readyAfterFailure9885(150L, 10_001L + Race.FRESH_MS))
        assertFalse(r.sent)
        r.outcome8085 = Race.TxOutcome8085.OUTCOME_UNKNOWN
        assertFalse(r.readyAfterFailure9885(150L, 10_002L))
        r.outcome8085 = null
        r.sent = true
        assertFalse(r.readyAfterFailure9885(150L, 10_003L))
        assertFalse(Race.preferRaydium(Ray.Built(emptyList(), 1L, 0L), false, null))
        assertFalse(Race.preferRaydium(Ray.Built(listOf("unsigned"), 0L, 0L), false, null))
    }

    @Test fun exactCostedNativeAdmissionCanReachMinimumWithNoExplorationSlot() {
        val d = Candidate.Decision8136(Candidate.Terminal8136.ADMIT, Candidate.SIGNED_NATIVE_9885, false,
            "BREAKOUT_RUNNER", 12.0, emptyList(), costPct = 4.0, costSizeSol = 0.013, tokenNetAtSizedCost9553 = 12.0)
        for (reason in listOf(Candidate.EARLY_DESK_FIRST_9619, "NATIVE_QUALIFIED_ADMIT_8259", Candidate.SIGNED_NATIVE_9885)) {
            assertTrue(reason, Admission.measuredPromotion9885(d.copy(reason = reason)))
        }
        for (bad in listOf(d.copy(reason = "GENERIC_PRIOR_CLEARS_8136"), d.copy(terminal = Candidate.Terminal8136.REFUSE),
            d.copy(tokenNetAtSizedCost9553 = null), d.copy(costSizeSol = 0.0), d.copy(costPct = Double.NaN),
            d.copy(tokenNetAtSizedCost9553 = 2.0), d.copy(tokenNetAtSizedCost9553 = 1.0, expectedNetPct = 1.0))) {
            assertFalse(Admission.measuredPromotion9885(bad))
        }
        val mint = "mint9885"
        val time = 300_000L
        try {
            Admission.note8180("LIVE", mint, "SHITCOIN", 7L, d, time)
            fun promote(lane: String, v: Long, at: Long) = Promotion.review(false, 13, 16, true, false,
                { Admission.proof8198("LIVE", mint, lane, v, at)?.measuredPromotion9885 == true }, { false })
            assertEquals(Promotion.CONTINUE, promote("SHITCOIN", 7L, time + 1))
            assertEquals(Promotion.NO_EDGE, promote("EXPRESS", 7L, time + 1))
            assertEquals(Promotion.NO_EDGE, promote("SHITCOIN", 8L, time + 1))
            assertEquals(Promotion.NO_EDGE, promote("SHITCOIN", 7L, time + Admission.TTL_MS_8180 + 1))
            assertNull(Min.refusal8188(0.013, 0.016, 10.0, 4.0, 4.0, 16.0, 0.0, 0.020))
            assertEquals(Min.REFUSED_NEGATIVE_EDGE_8188, Min.refusal8188(0.013, 0.016, 10.0, 4.0, 4.0, 2.0, 0.0, 0.020))
            assertEquals(Min.REFUSED_LOSS_BUDGET_8188, Min.refusal8188(0.013, 0.050, 10.0, 4.0, 4.0, 16.0, 0.0))
        } finally { Admission.resetForTests8180() }
    }

    @Test fun optionalPaddingCannotForceAnOversizeButRealMinimumStillRoutes() {
        val stake = Stake.stakeSol9725(0.10)
        fun floor(route: Double) = FinalDecisionGate.sealMinimum9507(0.01, route, true, route * 1.03, 0.094, 0.03, stake)
        assertEquals(0.0169, floor(0.0169), 1e-12)
        assertEquals(0.018, floor(0.018), 1e-12)
        val base = Risk.Inputs("SHITCOIN", 0.10, 0.012, floor(0.0169), 10.0, 60.0, 100.0,
            60.0, 40_000.0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, false, false, 0,
            costAtSizePct8153 = { 6.0 }, tradeableSol8153 = 0.094, laneDeployedSol8153 = 0.0,
            fixedRoundTripSol8169 = 0.0005, admissionProven8319 = true, tradeOneRisk8489 = true, balanceStakeSol9725 = stake)
        for (route in listOf(0.0169, 0.018)) {
            val risk = Risk.decide(base.copy(execMinSol = floor(route)))
            assertTrue(risk.toString(), Stake.sized9725(risk))
            val order = Resolver.resolve(risk.sizeSol, "SHITCOIN", 0.10, false, laneRiskCapSol = 0.03,
                laneMinExecutableSol = floor(route), streakAlreadyApplied7925 = true, alreadyShaped7925 = true,
                mintShapingAlreadyApplied9320 = true)
            assertTrue(order.reason, order.executable)
            assertEquals(maxOf(stake, route), order.finalSizeSol, 1e-9)
        }
        assertFalse(Risk.decide(base.copy(tradeableSol8153 = 0.009)).open)
    }

    @Test fun delayedBuyProofIsRetriedAndCannotBeBorrowedFromANewerLot() {
        val mint = "mintReceipt9885"
        val id = "LIVE:$mint:test:1"
        val raw = BigInteger.valueOf(2_000_000L)
        Lots.resetForTest()
        Cash.resetForTest()
        Ledger.resetForTest7948()
        try {
            assertEquals(Lots.MutateResult.APPLIED, Lots.openPosition(idempotencyKey = "BUY:$id", positionId = id,
                mint = mint, symbol = mint, lane = "MOONSHOT", runId = "test", entryCostSol = 0.018805,
                openedQtyRaw = raw, tokenDecimals = 6, feesSol = 0.0002, paperMode = false, entryPriceUsd = 0.00001,
                entryPriceSource = "TEST"))
            val lot = Lots.getPosition(id)!!
            val late = lot.openedAtMs + Ledger.GRACE_MS_7948
            Ledger.onLiveBuyCommitted7948(id, lot.openedAtMs)
            fun tx(pid: String, sig: String) = Signed.Entry(sig, "", "", mint, "BUY", 0, pid, "buy", "PUMP_LOCAL",
                lot.openedAtMs + 20, Signed.State.CONFIRMED, lot.openedAtMs + 500)
            val newer = tx("LIVE:$mint:test:2", "newer")
            val own = tx(id, "own")
            assertEquals("", Ledger.confirmedForLot9885(lot, listOf(own, tx(id, "ambiguous"))))
            assertEquals(0, Ledger.sweepMissingReceipts9727(late) { Ledger.confirmedForLot9885(it, listOf(newer)) })
            assertTrue(Cash.creditLegs(id).isEmpty())
            val retry = late + Ledger.economicRetryDelay9644(1)
            assertEquals(1, Ledger.sweepMissingReceipts9727(retry) { Ledger.confirmedForLot9885(it, listOf(newer, own)) })
            assertEquals(0, Ledger.sweepMissingReceipts9727(retry + 1) { "duplicate" })
            val event = Cash.creditLegs(id).single() as Cash.Buy
            assertEquals("buy_live_tx_own", event.idempotencyKey)
            assertEquals(raw, event.filledQty)
            assertEquals(lot.openedAtMs, event.atMs)
            assertEquals(0.0002, event.entryFeesSol, 1e-12)
        } finally {
            Ledger.resetForTest7948()
            Cash.resetForTest()
            Lots.resetForTest()
        }
    }

    @Test fun failedRecoveryReleasesOnlyItsOwnBuyClaimUntilTheJournalAcknowledgesIt() {
        val sig = "backfill9885"
        val mint = "receipt9885"
        val pid = "LIVE:$mint:test:1"
        val trade = com.lifecyclebot.data.Trade(ts = 1L, side = "BUY", mode = "live", mint = mint, sig = sig,
            positionId = pid, reason = "LIVE_BUY_JOURNAL_BACKFILL_7948", sol = 0.018805, price = 0.00001)
        val registry = AccountingIdempotencyRegistry
        val previous = ReconcileSignatureGuard8144.journalLookup8144
        try {
            registry.reset()
            Ledger.resetForTest7948()
            ReconcileSignatureGuard8144.journalLookup8144 = { emptyList() }
            Ledger.onLiveBuyCommitted7948(pid, 1L)
            assertFalse(Ledger.persistBackfill9885(trade) { error("store unavailable") })
            assertFalse(Ledger.persistBackfill9885(trade) { /* silently quarantined */ })
            assertTrue(Ledger.coverageLine7948(1, 0).contains("awaitingJournal=1"))
            assertTrue(Ledger.persistBackfill9885(trade) {
                assertFalse(registry.claim(sig, mint, "BUY"))
                Ledger.onLiveBuyJournaled7948(pid)
                error("post-insertion observer failed")
            })
            assertFalse(registry.claim(sig, mint, "BUY"))
            assertTrue(registry.claim(sig, mint, "SELL"))
            Ledger.onLiveBuyCommitted7948(pid, 2L)
            assertTrue(Ledger.coverageLine7948(1, 1).contains("awaitingJournal=0"))
            val other = trade.copy(sig = "another", positionId = "LIVE:$mint:test:2")
            assertTrue(registry.claim(other.sig, mint, "BUY"))
            assertFalse(Ledger.persistBackfill9885(other) { fail("executor owns this signature") })
            assertFalse(registry.claim(other.sig, mint, "BUY"))
            ReconcileSignatureGuard8144.journalLookup8144 = { listOf("durable" to "BUY") }
            assertFalse(Ledger.persistBackfill9885(other.copy(sig = "durable")) { fail("already durable") })
        } finally {
            ReconcileSignatureGuard8144.journalLookup8144 = previous
            Ledger.resetForTest7948()
            registry.reset()
        }
    }
}
