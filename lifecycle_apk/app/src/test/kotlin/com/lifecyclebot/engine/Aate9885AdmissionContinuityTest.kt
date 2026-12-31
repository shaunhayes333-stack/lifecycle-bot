package com.lifecyclebot.engine

import com.lifecyclebot.data.CandidateDecision
import com.lifecyclebot.engine.truth.CandidateAdmission8136 as Admission
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.CoinLife9603
import com.lifecyclebot.engine.truth.LiveEdgeGate7877
import com.lifecyclebot.engine.truth.ShortObservation9884 as Watch
import com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.PaperAccountLedger6430
import com.lifecyclebot.engine.truth.EconomicEventSchema6464
import com.lifecyclebot.engine.truth.ExecutionDecisionSnapshot6510
import com.lifecyclebot.engine.truth.FillLotLedger6504
import com.lifecyclebot.data.TokenState
import java.math.BigInteger
import com.lifecyclebot.engine.truth.NetEdge8030
import org.junit.Assert.*
import org.junit.Test

/** Decision-time boundary controls. No later peak, profit or subsequent sale is a buy input. */
class Aate9885AdmissionContinuityTest {
    private val t = 1_798_620_000_000L
    private val setup = "EARLY_SUSTAINED_DEMAND"
    private fun candidate() = Admission.Candidate8136(
        mint = "ownEvidence9885pump", lane = "MOONSHOT", selectedSetup = setup, stage = "BASE",
        priceAgeMs = 1_000L, expectedGrossPct = 25.0, costPct = 4.0, costSizeSol = .05,
        genericScore = 10.0, genericFloor = 15.0, nativeQualified8213 = true, nativeSetup8213 = setup,
        live = true, liveEdge8114 = LiveEdgeGate7877.SIGNED_DEMAND_9885,
        chartWait9607 = ChartDirection9607.executionWait9884(ChartDirection9607.RED_REASON_9607, .98, true), firedSetups8528 = setOf(setup)
    )

    @Test fun currentSignedNativeSetupClearsWeakPriorButNeverExplicitOpposition() {
        val c = candidate()
        val d = Admission.decide8136(c)
        assertEquals(d.reason, Admission.decide8136(c.copy(chartWait9607 = "CHART_RED_60S_9607")).reason)
        // R933 (5.0.9905): a held fall with no reclaim by its own buyers is explicit opposition; it refuses a signed setup too
        assertEquals(ChartDirection9607.RED_REASON_9607, Admission.decide8136(c.copy(chartWait9607 = ChartDirection9607.RED_REASON_9607)).reason)
        assertEquals(d.trace.toString(), Admission.SIGNED_NATIVE_9885, d.reason)
        assertTrue(d.admitted && d.specific && fdgOwnSetupClears(d))
        assertNull(LiveEdgeGate7877.liveNo9746(d))
        val base = CandidateDecision.blocked("Signal is WAIT, not BUY").copy(signal = "WAIT", finalSignal = "WAIT", edgeVeto = false)
        assertTrue(OwnAdmissionFirst9727.supersedesWait9727(base, d))
        assertTrue(FinalDecisionGate.nativeGenericWait8210(base, c.lane, d))
        fun gate(b: CandidateDecision) = FinalDecisionGate.baseSignalVerdict8203(b, c.lane, c.lane, d,
            7L, null, mutableListOf(), mutableListOf())
        assertEquals(null to true, gate(base))
        val state = com.lifecyclebot.data.TokenState(c.mint)
        fun key(b: CandidateDecision) = FinalDecisionGate.fdgCacheKey(state, b, c.lane, "BUY", 10.0, 7L, .05)
        assertNotEquals(key(base), key(base.copy(signal = "SELL")))
        assertNotEquals(key(base), key(base.copy(signal = "HARD_NO_BUY")))
        val generic = base.copy(edgeVeto = true, blockReason = "Edge veto: Volume too low (12 < 30)")
        assertTrue(OwnAdmissionFirst9727.supersedesWait9727(generic, d))
        assertEquals(null to true, gate(generic))
        for (opposition in listOf(base.copy(signal = "SELL"), base.copy(finalSignal = "SELL"),
            base.copy(blockReason = "Signal is SELL, not BUY"), base.copy(signal = "HARD_NO_BUY"),
            base.copy(blockReason = "Edge veto: distribution phase"),
            base.copy(edgeVeto = true, blockReason = "Edge veto: Buy% too low (31% < 45%)"), base.copy(edgeVeto = true),
            base.copy(blockReason = "HARD_BLOCK:RUG"))) {
            assertFalse(gate(opposition).second)
            assertNotNull(gate(opposition).first)
            assertFalse(OwnAdmissionFirst9727.supersedesWait9727(opposition, d))
        }
        for (bad in listOf(base.copy(signal = "SELL"), base.copy(finalSignal = "HARD_NO_BUY"),
            base.copy(edgeVeto = true), base.copy(blockReason = "HARD_BLOCK:RUG")))
            assertFalse(FinalDecisionGate.nativeGenericWait8210(bad, c.lane, d))
        assertTrue(d.costSizeSol.isFinite() && d.costSizeSol > 0.0)
    }

    // Integration boundary: use the decision-time admission and base-signal result.
    // The remaining FDG inputs are a controlled PAPER benchmark, never a live send.
    @Test fun eligibleSetupSealsOnceAndOpensOneFundedPaperLot() {
        val c = candidate().copy(mint = "Seal9885" + System.nanoTime())
        val d = Admission.decide8136(c)
        val base = CandidateDecision.blocked("Signal is WAIT, not BUY").copy(signal = "WAIT", finalSignal = "WAIT", edgeVeto = false)
        val version = 9885L
        val gate = FinalDecisionGate.baseSignalVerdict8203(base, c.lane, c.lane, d,
            version, null, mutableListOf(), mutableListOf())
        val ts = TokenState(c.mint, symbol = "TEST", lastLiquidityUsd = 100_000.0, safety = SafetyReport(rugcheckScore = 90))
        val verdict = FinalDecisionGate.FinalDecision(
            shouldTrade = gate.second && fdgOwnSetupClears(d) && LiveEdgeGate7877.liveNo9746(d) == null,
            mode = FinalDecisionGate.TradeMode.PAPER, approvalClass = FinalDecisionGate.ApprovalClass.PAPER_BENCHMARK,
            quality = "A", confidence = 80.0, edge = FinalDecisionGate.EdgeVerdict.STRONG,
            blockReason = gate.first, blockLevel = null, sizeSol = d.costSizeSol, tags = emptyList(),
            mint = c.mint, symbol = ts.symbol, approvalReason = d.reason, gateChecks = emptyList(),
            effectiveEntryScore7687 = c.genericScore.toInt(), candidateVersion7835 = version, canonicalLane7835 = c.lane)
        RuntimeModeAuthority.publishRuntimeStart(paperMode = true, autoTrade = false)
        ExecutableOpenGate.resetForTests()
        ExecutionDecisionSnapshot6510.resetForTest()
        FillLotLedger6504.setTestMemoryMode6641(true)
        CanonicalPositionAuthority6441.resetForTest()
        PaperAccountLedger6430.resetForTest()
        PaperAccountLedger6430.initialize(1.0)
        try {
            assertNull(SpecialistPreauthSeal7834.ensure(ts, verdict.copy(shouldTrade = false), c.lane, d.costSizeSol))
            val ticket = requireNotNull(SpecialistPreauthSeal7834.ensure(ts, verdict, c.lane, d.costSizeSol))
            assertEquals(ticket.attemptId, SpecialistPreauthSeal7834.ensure(ts, verdict, c.lane, d.costSizeSol)?.attemptId)
            assertEquals("PAPER", ticket.mode)
            assertEquals(c.lane, ticket.canonicalLane)
            assertEquals(.05, ticket.resolvedSize, 1e-12)
            fun acquire() = ExecutionAttemptLease.acquire("BUY", ticket.mint, ts.symbol, "PAPER_BUY_" + c.lane, ticket.mode, version)
            val lease = acquire()
            assertTrue(lease.allowed)
            assertFalse(acquire().allowed)
            val qty = BigInteger.valueOf(10_000_000_000L)
            val opened = CanonicalPaperTransaction6486.open("PAPER:" + ticket.attemptId, ticket.mint, ts.symbol,
                ticket.canonicalLane, "TEST9885", ticket.resolvedSize, feeSol = .00025, qtyRaw = qty, decimals = 6,
                entryPriceUsd = .00075, executionIntent = ticket)
            assertTrue(opened.reason, opened.applied)
            ExecutionAttemptLease.terminalOk(lease.key, "BUY", ticket.mint, ts.symbol, "PAPER_FILLED")
            assertEquals(qty, CanonicalPositionAuthority6441.getPosition(opened.positionId)?.remainingQtyRaw)
            assertEquals(.94975, PaperAccountLedger6430.cashSol(), 1e-9)
            assertEquals(1, EconomicEventSchema6464.snapshot().count {
                it is EconomicEventSchema6464.Buy && it.mint == ticket.mint && it.filledQty == qty
            })
        } finally {
            ExecutionAttemptLease.forceReleaseForMint(c.mint, "TEST_CLEANUP")
            ExecutableOpenGate.resetForTests()
            ExecutionDecisionSnapshot6510.resetForTest()
            CanonicalPositionAuthority6441.resetForTest()
            PaperAccountLedger6430.resetForTest()
        }
    }

    @Test fun missingOrDifferentEvidenceCannotClearSafetyDataOrEconomics() {
        val c = candidate()
        for (bad in listOf(c.copy(safetyRefusal = "HONEYPOT"), c.copy(structuralRisk = "RUG"),
            c.copy(missingInputs = listOf("liquidity")), c.copy(priceAgeMs = Long.MAX_VALUE),
            c.copy(pastPeak9603 = "0.44@225m"), c.copy(freshTopFading9606 = "FADE"),
            c.copy(costPct = 100.0), c.copy(costSizeSol = Double.NaN), c.copy(liveEdge8114 = null),
            c.copy(nativeQualified8213 = false), c.copy(stage = "DUMPING"),
            c.copy(stage = "NO_SETUP", firedSetups8528 = emptySet()),   // 5.0.9892 (R920): NO_SETUP with nothing fired
            c.copy(chartWait9607 = ChartDirection9607.executionWait9884(ChartDirection9607.NO_BUYERS_REASON_9735, .7, true, bought = false)),   // V5.0.9952 (R954)
            c.copy(chartWait9607 = ChartDirection9607.EARLY_REASON_9751))) {
            val d = Admission.decide8136(bad)
            assertFalse(d.trace.toString(), d.admitted)
        }
        val bookOnly = c.copy(selectedSetup = null, expectedGrossBySetup = mapOf(setup to 25.0))
        assertTrue(fdgOwnSetupClears(Admission.decide8136(bookOnly)))
        assertFalse(fdgOwnSetupClears(Admission.decide8136(bookOnly.copy(expectedGrossBySetup = emptyMap()))))
    }

    @Test fun onlyFreshSignedRecoveryAnswersAnOlderBarAndOptionalFlow() {
        val c = candidate().copy(entryWait8506 = "FLOW_UNOBSERVED")
        assertTrue(Admission.decide8136(c).admitted)
        assertFalse(Admission.decide8136(c.copy(liveEdge8114 = null)).admitted)
        assertFalse(Admission.decide8136(c.copy(missingInputs = listOf("liquidity"))).admitted)
        val plan = com.lifecyclebot.engine.truth.TradePlan7739
        val bar = com.lifecyclebot.engine.truth.TradePlan7739.Bar(t, 1.0, 1.1, 0.9, 1.0)
        fun test(stage: String, px: Double = 1.11, ms: Long = 69_000L, signed: Boolean = true) =
            plan.newerReclaim9885(stage, bar, px, t + ms, t + 70_000) { signed }
        assertTrue(test("NOT_TURNING_UP"))
        assertFalse(test("NOT_TURNING_UP", 1.0))
        assertFalse(test("NO_RECLAIM", ms = 59_000L))
        assertFalse(test("NO_RECLAIM", ms = 71_000L))
        assertFalse(test("STILL_FALLING", signed = false))
        for (r in listOf("UNRETRACED_IMPULSE", "PULLBACK_TOO_DEEP", "SELL_DOMINANT_TAPE", "CHASING_THE_HIGH"))
            assertFalse(test(r))
    }

    @Test fun sparseSlotsAndUnrelatedBandCannotGenerateTradingPenalties() {
        val h = CoinLife9603.Hour9724()
        for (i in listOf(0, 1, 2, 4)) h.mark(1.0, t + i * 300_000L)
        assertTrue(h.rangePct(t + 4 * 300_000L).isNaN())
        for (i in 0..11) h.mark(1.0, t + i * 300_000L)
        assertTrue(CoinLife9603.flat9724(h.rangePct(t + 11 * 300_000L)))
        assertEquals(0.0, NetEdge8030.gapPct9359("SHITCOIN", 546.0, "mint9885"), 0.0)
        for (r in listOf("LANE_CAPITAL_LOW","LANE_LIQUIDITY_FAIL","FDG_LANE_CAPITAL_LOW", "SETUP_WEAK SETUP=LIQUIDITY_DEPTH_QUALITY"))
            assertFalse(r, SpecialistElection8136.fdgWall8136(r))
        for (r in listOf("LIQUIDITY_BELOW_EXECUTION_FLOOR","SELLABILITY","WALLET_CAPITAL","HOSTILE","LANE_CAPITAL_LOW|WALLET",
            "LANE_CAPITAL_LOW|CAPITAL_EXHAUSTED", "LANE_LIQUIDITY_LOW SETUP=BASE|LIQUIDITY_ZERO"))
            assertTrue(r, SpecialistElection8136.fdgWall8136(r))
    }

    @Test fun lateReadCannotInventTimeAndRealDemandCanEndSparseObservation() {
        val w = Watch.Wait(t, t + 5_000)
        val early = Watch.Sample(t, t + 16_000, 5, .02)
        assertTrue(Watch.short(early, t + 20_000))
        assertFalse(Watch.ready(w, early, t + 20_000, true))
        val active = early.copy(count = 8, buysSol = 2.5, sellsSol = .25)
        assertTrue(Watch.ready(w, active, t + 16_000, true))
        assertFalse(Watch.ready(w, active, t + 16_000, false))
        assertFalse(Watch.ready(w, active.copy(lastSellMs = t + 16_000), t + 16_000, true))
        assertFalse(Watch.ready(w, active.copy(sellsSol = 4.0), t + 16_000, true))
        assertTrue(Watch.short(active.copy(sellsSol = 4.0), t + 16_000))
    }
}
