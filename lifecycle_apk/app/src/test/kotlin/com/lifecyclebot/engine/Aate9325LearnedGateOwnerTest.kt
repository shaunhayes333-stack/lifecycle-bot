package com.lifecyclebot.engine

import android.content.Context
import com.lifecyclebot.AATEApp
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.*
import com.lifecyclebot.engine.truth.LearnedDoorProof9310 as Book
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/** Actual gate owners, synthetic attributable paths. No picked winner, wallet order or closed-label import. */
class Aate9325LearnedGateOwnerTest {
    private val lane = "CORE"
    private val setup = "BASE_RECLAIM"
    private val now = System.currentTimeMillis()
    private fun mint(i: Int) = "A".repeat(42) + "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"[i % 58] +
        "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"[(i / 58) % 58]
    private fun field(owner: Any, name: String) = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }
    private fun book() = field(PerCoinTruth9256, "recordProof9310").get(PerCoinTruth9256) as Book
    private fun durable(revision: Long = book().revision()) = field(PerCoinTruth9256, "recordWritten9310").setLong(PerCoinTruth9256, revision)
    private val app = AATEApp::class.java.getDeclaredField("_appCtx").apply { isAccessible = true }
    private var oldApp: Any? = null
    private var oldWorker: Any? = null
    private var oldMode: RuntimeModeAuthority.Snapshot? = null
    private lateinit var modeState: AtomicReference<RuntimeModeAuthority.Snapshot>
    private lateinit var stats: ConcurrentHashMap<String, TradeShapeLearner7883.Stat>
    private lateinit var lanes: ConcurrentHashMap<String, TradeShapeLearner7883.Stat>
    private lateinit var cells: ConcurrentHashMap<String, ForwardReturnLabeler7731.Tally>
    private lateinit var savedStats: Map<String, TradeShapeLearner7883.Stat>
    private lateinit var savedLanes: Map<String, TradeShapeLearner7883.Stat>
    private lateinit var savedCells: Map<String, ForwardReturnLabeler7731.Tally>
    private var oldLoaded = false
    private lateinit var tickets: ConcurrentHashMap<String, RunnerTicket8073.Claim9553>
    private lateinit var savedTickets: Map<String, RunnerTicket8073.Claim9553>
    private var oldCoverageAt = 0L
    private var oldCoverage = true
    private lateinit var positives: ConcurrentHashMap<String, Long>
    private lateinit var savedPositives: Map<String, Long>

    // V5.0.9708 (R194) — these tests exercise the retained pooled-record mechanism; production now defaults it to record-only.
    private var oldPooledOnly9708 = true
    @Before fun setUp() {
        oldPooledOnly9708 = PerCoinTruth9256.pooledRecordOnly9708; PerCoinTruth9256.pooledRecordOnly9708 = false
        oldApp = app.get(null); oldWorker = field(PerCoinTruth9256, "worker").get(PerCoinTruth9256)
        @Suppress("UNCHECKED_CAST")
        modeState = field(RuntimeModeAuthority, "state").get(RuntimeModeAuthority) as AtomicReference<RuntimeModeAuthority.Snapshot>
        oldMode = modeState.get()
        RuntimeModeAuthority.publishRuntimeStart(false, true)
        PerCoinTruth9256.resetForTest9256()
        field(PerCoinTruth9256, "worker").set(PerCoinTruth9256, Thread("no-background-grader-in-owner-test"))
        field(PerCoinTruth9256, "recordLoad9310").set(PerCoinTruth9256, "LOADED")
        // Keep the suite's default maker: mixing the subclass and inline makers for Context
        // makes both recognize the proxy and breaks later stubbing under Mockito assertions.
        app.set(null, mock(Context::class.java))
        @Suppress("UNCHECKED_CAST")
        stats = field(TradeShapeLearner7883, "stats").get(TradeShapeLearner7883) as ConcurrentHashMap<String, TradeShapeLearner7883.Stat>
        @Suppress("UNCHECKED_CAST")
        lanes = field(TradeShapeLearner7883, "laneAll").get(TradeShapeLearner7883) as ConcurrentHashMap<String, TradeShapeLearner7883.Stat>
        @Suppress("UNCHECKED_CAST")
        cells = field(ForwardReturnLabeler7731, "cells").get(ForwardReturnLabeler7731) as ConcurrentHashMap<String, ForwardReturnLabeler7731.Tally>
        savedStats = stats.toMap(); savedLanes = lanes.toMap(); savedCells = cells.toMap()
        stats.clear(); lanes.clear(); cells.clear()
        oldLoaded = field(TradeShapeLearner7883, "loaded").getBoolean(TradeShapeLearner7883)
        field(TradeShapeLearner7883, "loaded").setBoolean(TradeShapeLearner7883, true)
        @Suppress("UNCHECKED_CAST")
        tickets = field(RunnerTicket8073, "tickets").get(RunnerTicket8073) as ConcurrentHashMap<String, RunnerTicket8073.Claim9553>
        savedTickets = tickets.toMap(); tickets.clear()
        oldCoverageAt = field(LiveEdgeGate7877, "bookCoveredAt8505").getLong(LiveEdgeGate7877)
        oldCoverage = field(LiveEdgeGate7877, "bookCoveredVal8505").getBoolean(LiveEdgeGate7877)
        field(LiveEdgeGate7877, "bookCoveredAt8505").setLong(LiveEdgeGate7877, now)
        field(LiveEdgeGate7877, "bookCoveredVal8505").setBoolean(LiveEdgeGate7877, true)
        @Suppress("UNCHECKED_CAST")
        positives = field(LiveEdgeGate7877, "positive7975").get(LiveEdgeGate7877) as ConcurrentHashMap<String, Long>
        savedPositives = positives.toMap(); positives.clear()
    }

    @After fun tearDown() {
        PerCoinTruth9256.pooledRecordOnly9708 = oldPooledOnly9708
        if (::savedStats.isInitialized) { stats.clear(); stats.putAll(savedStats) }
        if (::savedLanes.isInitialized) { lanes.clear(); lanes.putAll(savedLanes) }
        if (::savedCells.isInitialized) { cells.clear(); cells.putAll(savedCells) }
        if (::savedStats.isInitialized) field(TradeShapeLearner7883, "loaded").setBoolean(TradeShapeLearner7883, oldLoaded)
        if (::savedTickets.isInitialized) {
            tickets.clear(); tickets.putAll(savedTickets)
            field(LiveEdgeGate7877, "bookCoveredAt8505").setLong(LiveEdgeGate7877, oldCoverageAt)
            field(LiveEdgeGate7877, "bookCoveredVal8505").setBoolean(LiveEdgeGate7877, oldCoverage)
        }
        if (::savedPositives.isInitialized) { positives.clear(); positives.putAll(savedPositives) }
        PerCoinTruth9256.resetForTest9256()
        field(PerCoinTruth9256, "worker").set(PerCoinTruth9256, oldWorker)
        app.set(null, oldApp); oldMode?.let { modeState.set(it) }
    }

    private fun token(source: String = "OWNER_TEST_9325", cap: Double = 60_000.0) = TokenState(mint(3_000), "synthetic", "synthetic").also {
        it.source = source; it.lastMcap = cap; it.lastLiquidityUsd = 20_000.0
        it.lastBuyPressurePct = 70.0; it.buyPressureObservedAtMs8084 = now
    }
    private fun seedShape(l: String = lane, bin: Int = 3) {
        stats["$l|BUY_PRESSURE|$bin"] = TradeShapeLearner7883.Stat().also { s -> repeat(877) { s.add(-12.0, -9.0) } }
        lanes[l] = TradeShapeLearner7883.Stat().also { s -> repeat(877) { s.add(0.0, 3.0) } }
    }
    private fun seedCell(ts: TokenState, l: String = lane): String {
        val key = ForwardReturnLabeler7731.cellKey(ts.source, l, ts.lastMcap, -1L)
        cells[key] = ForwardReturnLabeler7731.Tally().also { t -> t.n60 = 200; t.sum60 = -4_000.0; t.sumSq60 = 80_000.0 }
        return key
    }
    private fun key(door: String, mode: String = "LIVE", l: String = lane, s: String = setup) = Book.key(mode, l, s, door)!!
    private fun seed(k: Book.Key, value: Double = -10.0, observed: Long = now - 1_000L) {
        repeat(60) { i ->
            val t = Book.Trial(k, mint(i), now - 4_000L + i, now - 3_000L + i)
            assertTrue(book().offer(t)); assertTrue(book().complete(t, value, observed + i))
        }
    }
    private fun prove(door: String, mode: String = "LIVE", l: String = lane, s: String = setup, commit: Boolean = true) {
        val k = key(door, mode, l, s); seed(k); seed(k.copy(door = Book.ADMITTED), 5.0)
        if (commit) durable()
    }
    // The fallback exercises the exact predecessor call path in the frozen-source host witness.
    private fun shape(ts: TokenState, l: String = lane, s: String? = setup, mode: String = "LIVE"): String? {
        val method = TradeShapeLearner7883.javaClass.methods.firstOrNull { it.name == "bindingRefusal9325" && it.parameterCount == 5 }
        return if (method == null) TradeShapeLearner7883.shapeRefusal(ts, l)
        else method.invoke(TradeShapeLearner7883, ts, l, now, s, mode) as String?
    }
    private fun cell(ts: TokenState, s: String? = setup, paper: Boolean = false): String? {
        val method = CellProofLadder7731.javaClass.methods.first { it.name == "liveBlockReason" }
        return if (method.parameterCount == 5) method.invoke(CellProofLadder7731, ts, lane, paper, now, s) as String?
        else method.invoke(CellProofLadder7731, ts, lane, paper, now) as String?
    }
    private fun binding(reason: String, ts: TokenState = token(), cohort: String? = null): String? {
        val method = LiveEdgeGate7877.javaClass.methods.firstOrNull { it.name.startsWith("bindingReason9325") && !it.name.endsWith("\$default") }
        assertNotNull("the final owner needs the same proof boundary as admission", method)
        return method!!.invoke(LiveEdgeGate7877, ts, lane, reason, now, setup, false, cohort, "LIVE") as String?
    }
    private fun verdict(ts: TokenState): LiveEdgeGate7877.Verdict {
        val method = LiveEdgeGate7877.javaClass.methods.first { it.name == "verdictFor" }
        return (if (method.parameterCount == 5) method.invoke(LiveEdgeGate7877, ts, lane, now, setup, "LIVE")
        else method.invoke(LiveEdgeGate7877, ts, lane, now)) as LiveEdgeGate7877.Verdict
    }

    @Test fun anonymousShapeTotalsCannotVetoTheCurrentNativeSetup() {
        seedShape(); val ts = token()
        assertNotNull("legacy tally is still visible", TradeShapeLearner7883.shapeRefusal(ts, lane))
        assertNull("n877 mean-12 has no attributable compatible proof", shape(ts))
    }

    @Test fun anonymousCellTotalsCannotVetoTheCurrentNativeSetup() {
        val ts = token(); seedCell(ts)
        assertEquals(CellProofLadder7731.Tier.NEGATIVE, CellProofLadder7731.tierFor(ForwardReturnLabeler7731.cellStatFor(ts, lane, now)))
        assertNull("raw cell tier cannot acquire final gate authority", cell(ts))
    }

    @Test fun durableCompatibleShapeProofStillRefusesANewMint() {
        seedShape(); val ts = token(); prove("SHAPE_7883_BUY_PRESSURE_BIN_3")
        assertNotNull(shape(ts))
        val k = key("SHAPE_7883_BUY_PRESSURE_BIN_3")
        assertEquals("candidate enrolled once and is not a manufactured close", 60, book().summary(k, now)!!.n)
        assertEquals(61, book().summary(k, now)!!.retained)
    }

    @Test fun shapeEvidenceDoesNotTransferAcrossBinsSetupsLanesOrModes() {
        seedShape(); seedShape(bin = 4); seedShape("EXPRESS"); val ts = token(); prove("SHAPE_7883_BUY_PRESSURE_BIN_3")
        assertNotNull(shape(ts))
        ts.lastBuyPressurePct = 90.0; assertNull("different buy-flow band", shape(ts))
        ts.lastBuyPressurePct = 70.0
        assertNull(shape(ts, s = "BREAKOUT_RETEST")); assertNull(shape(ts, l = "EXPRESS")); assertNull(shape(ts, mode = "SHADOW"))
    }

    @Test fun cellAuthorityPreservesSourceCapAgeAndRejectsTheLegacyBareDoor() {
        val ts = token(); val c = seedCell(ts)
        prove("CELL_PROOF_NEGATIVE_7731")
        assertNull("a bare rule cannot certify any specific cell", cell(ts))
        book().clearForTest(); prove("CELL_PROOF_NEGATIVE_7731@CTX9325:$c")
        assertEquals("CELL_PROOF_NEGATIVE_7731@CTX9325:$c", cell(ts))
        val otherSource = token("OTHER_SOURCE_9325"); seedCell(otherSource); assertNull(cell(otherSource))
        val otherCap = token(cap = 2_000.0); seedCell(otherCap); assertNull(cell(otherCap))
        assertFalse("different birth-age band", PerCoinTruth9256.binds9256(
            "CELL_PROOF_NEGATIVE_7731@CTX9325:${c.replace("AGE_UNKNOWN", "AGE_LT15M")}", ts.mint, lane, now, setup, "LIVE"))
    }

    @Test fun uncommittedMissingOrFutureProofCannotBindTheGate() {
        seedShape(); val ts = token(); val door = "SHAPE_7883_BUY_PRESSURE_BIN_3"
        prove(door, commit = false); assertNull(shape(ts)); durable(); assertNotNull(shape(ts))
        val t = Book.Trial(key(door), mint(1_000), now - 500L, now - 1L)
        assertTrue(book().offer(t)); durable(); assertNull("matured missing member remains missing", shape(ts))
        book().clearForTest(); seed(key(door), observed = now + 1L); seed(key(Book.ADMITTED), 5.0, observed = now + 1L); durable()
        assertNull("future outcomes cannot certify this decision", shape(ts))
    }

    @Test fun historicalSiblingDoorsNeedCompatibleProofBeforeReturning() {
        for (door in listOf("TIMING_RECORD_NEGATIVE_8094", "PICKED_SETUP_RECORD_NEGATIVE_8094", "TACTIC_RECORD_LOSING_8094",
            "WATCH_FIRST_8019_BAND_NEGATIVE", "WATCH_FIRST_7994_CELL_NEGATIVE", "STAGE_PROVEN_LOSING_7928_CORE_PEAK",
            "PLAYBOOK_SETUP_PROVEN_LOSING_7907_CORE_BASE_RECLAIM", "PLAYBOOK_SETUP_EXPECTED_NEGATIVE_7948_CORE_BASE_RECLAIM")) {
            assertNull(door, binding(door))
        }
        book().clearForTest(); prove("TIMING_RECORD_NEGATIVE_8094@CTX9325:BASE_RECLAIM@PEAK")
        assertNotNull(binding("TIMING_RECORD_NEGATIVE_8094", cohort = "BASE_RECLAIM@PEAK"))
        assertNull(binding("TIMING_RECORD_NEGATIVE_8094", cohort = "BASE_RECLAIM@PULLBACK"))
    }

    @Test fun currentSafetyDataEconomicsAndRealizedDisciplineKeepAuthority() {
        for (reason in listOf("SAFETY_REFUSED_8136", "TOP_HOLDER_CONCENTRATION", "FREEZE_AUTHORITY", "LP_UNLOCKED",
            "SELLABILITY_FAILED", "STRUCTURAL_RISK_8136", "EXECUTION_ECONOMICS_8136", "COST_TOO_HIGH", "WALLET_BLIND",
            "DATA_INCOMPLETE_DEFER_8136", "STALE_PRICE", "LIVE_DOOR_PROVEN_LOSING_8985")) {   // V5.0.9461 — buys-the-high is a learned door
            assertNull(PerCoinTruth9256.door9256(reason))
            assertTrue(PerCoinTruth9256.binds9256(reason, token().mint, lane, now, setup, "LIVE"))
            assertEquals(reason, binding(reason))
        }
    }

    @Test fun paperBehaviorAndHypotheticalLiveModeRemainSeparate() {
        seedShape(); val ts = token(); seedCell(ts)
        assertNotNull(shape(ts, mode = "PAPER")); assertNull(cell(ts, paper = true))
        prove("SHAPE_7883_BUY_PRESSURE_BIN_3")
        RuntimeModeAuthority.publishRuntimeStart(true, true)
        assertNull("a PAPER runtime's strict-live read is SHADOW, not LIVE", shape(ts, mode = "LIVE"))
        book().clearForTest(); prove("SHAPE_7883_BUY_PRESSURE_BIN_3", mode = "SHADOW")
        assertNotNull(shape(ts, mode = "LIVE"))
    }

    @Test fun unknownSetupAndRepeatedReadsCannotInventCompletedEvidence() {
        seedShape(); val ts = token()
        assertNull(shape(ts, s = "UNKNOWN")); assertEquals(0, book().size())
        repeat(100) { assertNull(shape(ts)) }
        val summary = book().summary(key("SHAPE_7883_BUY_PRESSURE_BIN_3"), now)!!
        assertEquals(0, summary.n); assertEquals(1, summary.retained)
        durable(); assertNull(shape(ts))
    }

    @Test fun statefulVerdictConsumerCannotReintroduceAnAnonymousVeto() {
        val ts = token(); seedShape(); seedCell(ts)
        val v = verdict(ts)
        assertTrue(v.why, v.allow); assertEquals("advisory is no positive cell proof", LiveEdgeGate7877.Source.NONE, v.source)
        book().clearForTest(); prove("SHAPE_7883_BUY_PRESSURE_BIN_3")
        assertFalse(verdict(ts).allow)
    }

    @Test fun shapeRecognitionPreservesExactFeatureBandAndHardSafetyReasons() {
        assertEquals("SHAPE_7883_BUY_PRESSURE_BIN_3", PerCoinTruth9256.door9256("EDGE_7877_SHAPE_7883_BUY_PRESSURE_65-80_n877_-12.0PCT"))
        assertEquals("SHAPE_7883_BUY_PRESSURE_BIN_3", PerCoinTruth9256.door9256("SHAPE_7883_BUY_PRESSURE_65-80_n794_-11.5PCT"))
        assertEquals("SHAPE_7883_TOP_HOLDER_PCT_BIN_2", PerCoinTruth9256.door9256("SHAPE_7883_TOP_HOLDER_PCT_20-30_n100_-8.0PCT"))
        for (reason in listOf("SAFETY_REFUSED_SHAPE_7883_BUY_PRESSURE_65-80_n877_-12.0PCT",
            "SHAPE_7883_BUY_PRESSURE_65-80_n877_-12.0PCT_TOP_HOLDER_CONCENTRATION", "SHAPE_7883_BUY_PRESSURE_BIN_99"))
            assertNull(reason, PerCoinTruth9256.door9256(reason))
    }

    private fun candidate(l: String = lane) = CandidateAdmission8136.Candidate8136(token().mint, l, setup,
        live = true, expectedGrossPct = 25.0, costPct = 3.0, genericScore = 80.0, genericFloor = 50.0,
        nativeQualified8213 = true, nativeSetup8213 = setup)
    private fun admitted(vararg trace: String) = CandidateAdmission8136.Decision8136(
        CandidateAdmission8136.Terminal8136.ADMIT, "SPECIFIC_EDGE_PROVEN_8136", true, setup, 22.0,
        trace.toList(), costPct = 3.0)
    private fun watch(ts: TokenState, d: CandidateAdmission8136.Decision8136 = admitted(), paper: Boolean = false): String? =
        LiveEdgeGate7877.javaClass.getDeclaredMethod("watchFirst7994", TokenState::class.java, String::class.java,
            Long::class.javaPrimitiveType, Long::class.javaPrimitiveType, CandidateAdmission8136.Decision8136::class.java,
            java.lang.Boolean::class.java).apply { isAccessible = true }.invoke(LiveEdgeGate7877, ts, lane, now, 7L, d, paper) as String?

    @Test fun watchFirstTicketCannotEraseItsCurrentCompatibleDurableNegative() {
        val ts = token(); val cohort = seedCell(ts); tickets[ts.mint] = RunnerTicket8073.Claim9553(now)
        assertNull("cold negative totals remain advisory and the pending ticket keeps its existing path", watch(ts))
        val door = "WATCH_FIRST_7994_CELL_NEGATIVE@CTX9325:$cohort"
        prove(door)
        assertEquals("the actual watch-first owner must check the certificate before the ticket", door, watch(ts))
        assertNull("the negative cannot transfer to another actual chosen setup", watch(ts, admitted().copy(chosenSetup = "OTHER")))
        assertNull("paper ticket behavior is unchanged", watch(ts, paper = true))
    }

    @Test fun watchFirstDoesNotTurnAStaleNegativeCertificateIntoAnUnconditionalBan() {
        val ts = token(); val cohort = seedCell(ts); tickets[ts.mint] = RunnerTicket8073.Claim9553(now)
        prove("WATCH_FIRST_7994_CELL_NEGATIVE@CTX9325:$cohort")
        cells[cohort]!!.apply { sum60 = 2_000.0; sumSq60 = 20_000.0 }
        assertNull("the current measured cell is positive, so the old negative rule is not firing", watch(ts))
        cells[cohort]!!.apply { sum60 = Double.NaN; sumSq60 = Double.NaN }
        assertNull("a nonfinite current estimate is not a measured negative", watch(ts))
        cells[cohort]!!.apply { sum60 = -4_000.0; sumSq60 = 80_000.0; lost = 10_000 }
        assertNull("an uncovered current cohort cannot borrow a certificate to manufacture a current finding", watch(ts))
    }

    @Test fun aThinOrInvalidLiveCohortCannotStampPositivePlanEvidence() {
        val ts = token()
        assertNull("no current cohort is advisory", watch(ts))
        assertFalse("absence is not a positive plan receipt", LiveEdgeGate7877.positiveAdmit7975(ts.mint, now))
        val cohort = seedCell(ts)
        cells[cohort]!!.apply { sum60 = Double.NaN; sumSq60 = Double.NaN }
        assertNull("invalid current estimate also abstains", watch(ts))
        assertFalse(LiveEdgeGate7877.positiveAdmit7975(ts.mint, now))
        tickets[ts.mint] = RunnerTicket8073.Claim9553(now)
        assertNull(watch(ts))
        assertTrue("the independent pending ticket keeps its explicit positive path", LiveEdgeGate7877.positiveAdmit7975(ts.mint, now))
        tickets.clear(); positives.clear(); cells.clear()
        assertNull(watch(ts, paper = true))
        assertTrue("legacy PAPER stand-down behavior is preserved", LiveEdgeGate7877.positiveAdmit7975(ts.mint, now))
    }

    @Test fun finalSourceProofCompositionRetainsExactContextAndTheDecisionClock() {
        val ts = token(); val raw = "LIVE_SOURCE_PROVEN_LOSING_8536"
        val door = "$raw@CTX9325:SOURCE_A|SOURCE_B"
        assertNull(binding(raw, ts, "SOURCE_A|SOURCE_B"))
        book().clearForTest() // completed historical fixture precedes the just-enrolled current candidate
        prove(door)
        val qualified = binding(raw, ts, "SOURCE_A|SOURCE_B")!!
        val retain = LiveEdgeGate7877.javaClass.methods.firstOrNull { it.name.startsWith("retainFinalProof9326") && !it.name.endsWith("\$default") }
        assertNotNull(retain)
        assertEquals(door, retain!!.invoke(LiveEdgeGate7877, ts, lane, qualified, now, setup))
        assertNull(binding(raw, ts, "SOURCE_C"))
        val p = File("src/main/kotlin/com/lifecyclebot/engine/truth/PerCoinTruth9256.kt").readText()
        assertTrue("fallback setup must use the decision clock at the cache reader itself", p.contains("cachedSnapshot7650(mint, at)"))
    }
    private fun apply(c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136, high: String? = null) =
        LaneAuthority8577.javaClass.methods.first { it.name == "apply8577" }.let { m ->
            (if (m.parameterCount == 6) m.invoke(LaneAuthority8577, c, d, high, null, null, now)
            else m.invoke(LaneAuthority8577, c, d, high, null, null)) as CandidateAdmission8136.Decision8136
        }

    @Test fun aCertifiedRecordCannotBeErasedByTheLegacyLearningProbe() {
        val door = "SETUP_RECORD_LOSING_8136"; val d = admitted("probe8429=$door")
        assertTrue(apply(candidate(), d).admitted)
        prove(door)
        val refused = apply(candidate(), d)
        assertFalse(refused.admitted); assertEquals(door, refused.reason)
        assertTrue("another chosen setup is not this proof", apply(candidate().copy(selectedSetup = "OTHER", nativeSetup8213 = "OTHER"), d.copy(chosenSetup = "OTHER")).admitted)
    }

    @Test fun aCertifiedCurrentEntryRecordSurvivesRoleAdvisoryComposition() {
        val door = LaneAuthority8577.LIVE_STAGE_LOSES_8626
        val d = admitted("${LaneAuthority8577.ROLE_TRACE_9221} BASE rec=12")
        assertTrue(apply(candidate(), d, door).admitted)
        prove(door)
        val refused = apply(candidate(), d, door)
        assertFalse(refused.admitted); assertEquals(door, refused.reason)
    }

    @Test fun aNativeReadyTraceCannotEraseACertifiedRestoredRoleRefusal() {
        val door = "SETUP_RECORD_LOSING_8136"; prove(door)
        val d = admitted("${LaneAuthority8577.ROLE_TRACE_9221} BASE advisory=$door", "coinGrade9286 grade=NATIVE_READY current")
        val m = LaneAuthority8577.javaClass.methods.first { it.name == "rolePerCoin9225" }
        val out = (if (m.parameterCount == 3) m.invoke(LaneAuthority8577, candidate(), d, now)
            else m.invoke(LaneAuthority8577, candidate(), d)) as CandidateAdmission8136.Decision8136
        assertFalse(out.admitted); assertEquals(door, out.reason)
    }

    @Test fun theAdmissionNativeWaiverCannotEraseItsCompatibleDurableNegative() {
        val c = candidate("CRYPTO_CORE"); val door = "SETUP_RECORD_LOSING_8136"
        assertTrue("independently current native facts", CandidateAdmission8136.nativeRecordWitness9302(c, now))
        prove(door, l = c.lane)
        assertTrue(CandidateAdmission8136.recordDoor9256(c, now)(door))
        assertFalse(CandidateAdmission8136.recordDoor9256(c.copy(selectedSetup = "OTHER", nativeSetup8213 = "OTHER"), now)(door))
    }

    @Test fun fallingHourUsesTheSameClockScopedDoorPolicy() {
        val door = CandidateAdmission8136.FALLING_HOUR_PROVEN_LOSING_8418
        prove(door)
        assertTrue(CandidateAdmission8136.recordDoor9256(candidate(), now)(door))
        assertFalse(CandidateAdmission8136.recordDoor9256(candidate(), now - 10_000L)(door))
    }

    @Test fun longCompositeCohortsKeepTheirWholeIdentityWithinThePersistedLimit() {
        val method = PerCoinTruth9256.javaClass.methods.first { it.name.startsWith("contextualDoor9325") }
        val a = "SOURCE|CORE|MC_10K_100K|AGE_15M_1H|".repeat(8)
        val x = method.invoke(PerCoinTruth9256, "RUNNER_COHORT_PROVEN_LOSING", a) as String?
        val y = method.invoke(PerCoinTruth9256, "RUNNER_COHORT_PROVEN_LOSING", a + "OTHER") as String?
        assertNotNull(x); assertNotNull(y); assertNotEquals(x, y)
        assertTrue(x!!.length <= 128); assertEquals(x, PerCoinTruth9256.door9256(x))
        prove(x); assertNotNull(binding("RUNNER_COHORT_PROVEN_LOSING", cohort = a))
        assertNull(binding("RUNNER_COHORT_PROVEN_LOSING", cohort = a + "OTHER"))
    }

    @Test fun directOwnersPreserveSetupClockAndContinuePastAnAdvisory() {
        val root = File("src/main/kotlin/com/lifecyclebot")
        val edge = File(root, "engine/truth/LiveEdgeGate7877.kt").readText()
        assertTrue(edge.contains("bindingReason9325(ts, l8059, r8094, nowMs, setup8083, paper, at) ?: return@let"))
        assertTrue(edge.contains("bindingReason9325(ts, l8059, r8094, nowMs, setup8083, paper, neg) ?: return@let"))
        assertTrue(edge.contains("bindingReason9325(ts, l8059, r8094, nowMs, setup8083, paper, t) ?: return@let"))
        assertTrue(edge.contains("bindingReason9325(ts, l8079, r, nowMs, boundSetup, paper)"))
        assertTrue(edge.contains("TradeShapeLearner7883.bindingRefusal9325(ts, l, nowMs, setup9325, mode9325)"))
        assertTrue(edge.contains("TradeShapeLearner7883.bindingRefusal9325(ts, l, nowMs, boundSetup, if (paper) \"PAPER\" else \"LIVE\")"))
        val cell = File(root, "engine/truth/CellProofLadder7731.kt").readText()
        assertTrue(cell.contains("contextualDoor9325(CELL_PROOF_RULE_8180, stat?.key.orEmpty())"))
        assertTrue(File(root, "engine/FinalDecisionGate.kt").readText().contains("setup9325 = candidateAdmission?.chosenSetup"))
        assertTrue(File(root, "engine/truth/TradePlan7739.kt").readText().contains("CellProofLadder7731.liveBlockReason(ts, lane, false, nowMs)"))
        val admission = File(root, "engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(admission.contains("doorBinds8393(FALLING_HOUR_PROVEN_LOSING_8418)"))
        assertTrue(admission.contains("recordDoor9256(live9018, nowMs)"))
        assertTrue(admission.contains("LaneAuthority8577.rolePerCoin9225(candidate, it, nowMs)"))
    }
}
