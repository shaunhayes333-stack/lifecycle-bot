package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.Snapshot
import com.lifecyclebot.engine.truth.LearningEpoch8164
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import java.util.TimeZone
import java.util.concurrent.CountDownLatch

/** Actual entry-fact owner and codec. Only the existing durable-transaction boundary is controlled. */
class Aate9465ModeLearningTest {
    private val entryAt = 1_800_000_000_000L
    private class Store : ModeLearning.EntryStore9465 {
        val rows = linkedMapOf<String, String>()
        var available = true; var failRead = false; var retry = false; var lostAck = false; var commits = 0
        override fun ready() = available
        override fun read(key: String): String? { check(!failRead); return rows[key] }
        override fun commit(receipt: String, rows: Map<String, String>): LearningPersistence.Commit8090 {
            commits++
            if (retry) return LearningPersistence.Commit8090.RETRY
            if (receipt in this.rows) return LearningPersistence.Commit8090.ALREADY_COMMITTED
            this.rows.putAll(rows); this.rows[receipt] = "{\"committed\":true}"
            if (lostAck) { lostAck = false; error("process lost ACK after atomic commit") }
            return LearningPersistence.Commit8090.COMMITTED
        }
    }
    private lateinit var store: Store
    private var priorEpoch = 0L
    private var priorLiveForTest: Boolean? = null
    @Before fun before() {
        priorEpoch = LearningEpoch8164.epochMs8164(); LearningEpoch8164.setForTest8164(0L)
        priorLiveForTest = LiveFirst9269.liveForTest9453; LiveFirst9269.liveForTest9453 = false
        ModeLearning.forgetResident9465(); store = Store()
    }
    @After fun after() {
        ModeLearning.forgetResident9465(); LearningEpoch8164.setForTest8164(priorEpoch)
        LiveFirst9269.liveForTest9453 = priorLiveForTest
    }
    private fun env(id: String, net: Double = 30.0, mode: String = "PAPER", lane: String = "MOONSHOT") = Envelope(
        tradeId = "trade:$id", atMs = entryAt + 120_000L, realizedPnlSol = net / 100.0, realizedReturnPct = net,
        mint = "full-mint:$id", lane = lane, positionId = "position:$id", mode = mode,
        proofState = if (mode == "LIVE") "LIVE_FINALIZED" else "PAPER_SIMULATED", economicEventId = "terminal:$id")
    private fun snap(e: Envelope) = Snapshot(positionId = e.positionId, mint = e.mint, entryLane = e.lane,
        entryStrategyPid = "original-strategy", entryTactic = "BREAKOUT", entryRiskProfile = "", entryExitProfile = "",
        entrySource = "PRICE_FEED_IS_NOT_SCANNER", entryScore = 80, entryLiquiditySol = 0.0, entryMarketCapUsd = 100_000.0,
        entryTimestampMs = entryAt, entryThresholdSnapshot = "scanner=CREATE;liq=5000", v3Components = "score=80;phase=BUILDING",
        mode8090 = e.mode)
    private fun put(e: Envelope, s: Snapshot = snap(e)) = ModeLearning.recordTerminal9465(e, s, store)
    private fun cohort(mode: String = "PAPER", lane: String = "MOONSHOT") = ModeLearning.cohortForTest9465(lane, mode)
    private fun bonus(mode: String = "PAPER", phase: String = "BUILDING", liq: Double = 5000.0, source: String = "CREATE", at: Long = entryAt) =
        ModeLearning.getScoreBonus9465("MOONSHOT", mode, phase, liq, source, at)

    @Test fun terminalIsWholePositionNetIncludingEarlierPartialInsteadOfLosingFinalSlice() {
        // Original cost1; partial returns1.10 net; final remainder returns0.20 net: WHOLE +30%, final 50% slice -60%.
        val e = env("partial-whole", 30.0)
        assertFalse(put(e.copy(terminal = false, realizedReturnPct = -60.0, realizedPnlSol = -.30)))
        assertTrue(put(e)); val c = cohort()!!
        assertEquals(1L, c.completed); assertEquals(30.0, c.sumNetPct, 0.0); assertEquals(1L, c.target25To200)
        assertEquals(120_000.0, c.holdSumMs, 0.0); assertEquals(0L, c.losses)
    }
    @Test fun liveAndPaperNeverShareAuthorityOrFeatureCounts() {
        repeat(5) { assertTrue(put(env("paper$it"))) }
        assertEquals(20, bonus()); assertNull(bonus("LIVE"))
        repeat(5) { assertTrue(put(env("live$it", -20.0, "LIVE"))) }
        assertEquals(-20, bonus("LIVE")); assertEquals(20, bonus())
        assertEquals(5L, cohort("PAPER")!!.wins); assertEquals(5L, cohort("LIVE")!!.losses)
    }
    @Test fun canonicalLaneSurvivesAndUnrelatedDefaultLaneReceivesNoTrade() {
        repeat(5) { put(env("lane$it")) }
        assertNull(cohort("PAPER", "STANDARD")); assertEquals(5L, cohort()!!.completed)
        val e = env("alias", lane = "BLUECHIP")
        assertTrue(put(e, snap(e).copy(entryLane = "BLUE_CHIP")))
        assertEquals(1L, cohort("PAPER", "BLUE_CHIP")!!.completed)
    }
    @Test fun legacyDefaultAndExitFactsCannotSubstituteForMissingFrozenComponents() {
        repeat(5) { val e = env("missing$it"); assertTrue(put(e, snap(e).copy(entryThresholdSnapshot = "scanner=UNKNOWN;liq=NaN", entryLiquidityUsd = Double.NaN, v3Components = ""))) }
        val c = cohort()!!
        assertTrue(c.sources.isEmpty()); assertTrue(c.phases.isEmpty()); assertTrue(c.liquidity.isEmpty())
        assertEquals(5L, c.unknownSource); assertEquals(5L, c.unknownPhase); assertEquals(5L, c.unknownLiquidity)
        assertNull(bonus(at = entryAt + 3_600_000L))
        val prefs = ModeLearning.getScannerPrefs9465("MOONSHOT", "PAPER")
        assertFalse(prefs.liquidityObserved); assertEquals("ENTRY_FACTS_9465", prefs.recipe)
    }
    @Test fun sourceIsTheFrozenScannerKeyAndNeverTheJoinedExitOrPriceSource() {
        repeat(5) { put(env("src$it")) }
        val c = cohort()!!; assertEquals(setOf("CREATE"), c.sources.keys)
        assertEquals(5, bonus(phase = "other", liq = 100_000.0, source = "CREATE", at = entryAt + 3_600_000L))
        assertNull(bonus(phase = "other", liq = 100_000.0, source = "CREATE+TREND", at = entryAt + 3_600_000L))
    }
    @Test fun actualSemicolonPolicySchemaPreservesSourceEqualsAndUsesScannerInsteadOfPriceProvider() {
        val e = env("writer-schema")
        val source = "CREATE+TREND|origin=CURVE"
        val policy = listOf("v=4193", "mode=PAPER", "lane=MOONSHOT", "scanner=$source", "source=PRICE_FEED",
            "score=80.0", "liq=5000", "mcap=100000", "reasons=liq=wrong").joinToString(";")
        assertTrue(put(e, snap(e).copy(entryThresholdSnapshot = policy)))
        assertEquals(setOf(source), cohort()!!.sources.keys); assertEquals(setOf("2k-20k"), cohort()!!.liquidity.keys)
        assertEquals(source, ModeLearning.decisionSource9465(source, "OTHER"))
        assertEquals("FROZEN_SCANNER", ModeLearning.decisionSource9465("", "FROZEN_SCANNER"))
        val evidence = org.json.JSONObject(store.rows.getValue(ModeLearning.entryReceipt9465(e) + "|evidence"))
        assertEquals(source, evidence.getString("scanner")); assertEquals(entryAt, evidence.getLong("entryAtMs"))
        assertEquals(e.atMs, evidence.getLong("terminalAtMs")); assertEquals(e.realizedReturnPct, evidence.getDouble("netReturnPct"), 0.0)
    }
    @Test fun conflictingFrozenPhasesAreUnknownWithoutDroppingTheirKnownEconomicOutcome() {
        val e = env("phase-conflict", -20.0)
        assertTrue(put(e, snap(e).copy(v3Components = "phase=BUILDING", metaPolicyContext = "phase=FADE;mode=MOONSHOT")))
        val c = cohort()!!; assertTrue(c.phases.isEmpty()); assertEquals(1L, c.unknownPhase); assertEquals(1L, c.losses)
    }
    @Test fun utcEntryHourPersistsAndDecisionTimestampOverridesLocalWallClock() {
        repeat(5) { put(env("hour$it")) }
        val tz = TimeZone.getDefault()
        try {
            for (name in listOf("Australia/Brisbane", "UTC", "America/New_York")) {
                TimeZone.setDefault(TimeZone.getTimeZone(name))
                assertEquals(5, bonus(phase = "other", liq = 100_000.0, source = "other"))
                assertNull(bonus(phase = "other", liq = 100_000.0, source = "other", at = entryAt + 3_600_000L))
            }
        } finally { TimeZone.setDefault(tz) }
        ModeLearning.forgetResident9465(); assertTrue(ModeLearning.hydrate9465(store))
        assertEquals(5, bonus(phase = "other", liq = 100_000.0, source = "other"))
    }
    @Test fun fiveLossesRetainAllNegativeFactsAndLargeProvedTailsStayUncapped() {
        repeat(5) { put(env("loss$it", -20.0)) }
        assertEquals(5L, cohort()!!.completed); assertEquals(-100.0, cohort()!!.sumNetPct, 0.0)
        assertTrue(put(env("tail", 12_345.0, "LIVE")))
        val c = cohort("LIVE")!!; assertEquals(12_345.0, c.maxNetPct, 0.0); assertEquals(1L, c.above200); assertEquals(1L, c.atLeast100x)
    }
    @Test fun scratchesRemainCompletedCoverageWithoutChangingExistingWinLossFloor() {
        for ((i, net) in listOf(-1.5, -1.49, 0.0, 1.49, 1.5, 25.0, 200.0, 200.01).withIndex()) put(env("bands$i", net))
        val c = cohort()!!; assertEquals(8L, c.completed); assertEquals(5L, c.graded); assertEquals(3L, c.scratch)
        assertEquals(2L, c.target25To200); assertEquals(1L, c.above200)
    }
    @Test fun incompleteIdentityProofModeAndMismatchedEntryCannotLearn() {
        val e = env("bad")
        for (bad in listOf(e.copy(positionId = ""), e.copy(tradeId = ""), e.copy(economicEventId = ""), e.copy(mint = ""),
            e.copy(lane = "UNKNOWN"), e.copy(mode = "UNKNOWN"), e.copy(proofState = "UNKNOWN"), e.copy(learningEligible = false),
            e.copy(realizedReturnPct = Double.NaN), e.copy(realizedPnlSol = -.5), e.copy(assetClassTag = "EVM_TOKEN"))) assertFalse(put(bad))
        for (bad in listOf(snap(e).copy(mint = "another"), snap(e).copy(mode8090 = "LIVE"), snap(e).copy(entryLane = "STANDARD"),
            snap(e).copy(entryTimestampMs = 0L), snap(e).copy(entryTimestampMs = e.atMs + 1))) assertFalse(put(e, bad))
        assertNull(cohort()); assertTrue(store.rows.isEmpty())
    }
    @Test fun duplicateDeliveryAndRestartReloadDoNotChangeTheBook() {
        val e = env("once"); assertTrue(put(e)); val raw = store.rows[ModeLearning.ENTRY_BOOK_9465]
        repeat(5) { assertTrue(put(e)) }; ModeLearning.forgetResident9465(); assertTrue(put(e))
        assertEquals(raw, store.rows[ModeLearning.ENTRY_BOOK_9465]); assertEquals(1L, cohort()!!.completed); assertEquals(1, store.commits)
    }
    @Test fun unavailableOrFailedReadOrCommitDoesNotAcknowledgeOrPublishNewAuthority() {
        val e = env("retry"); store.available = false; assertFalse(put(e)); store.available = true
        store.failRead = true; assertFalse(put(e)); store.failRead = false
        store.retry = true; assertFalse(put(e)); assertNull(cohort()); assertTrue(store.rows.isEmpty())
        store.retry = false; assertTrue(put(e)); assertEquals(1L, cohort()!!.completed)
    }
    @Test fun lostCommitAckIsResolvedFromTheDurableBookBeforeAnyNewWrite() {
        store.lostAck = true; val e = env("lost"); assertFalse(put(e)); assertNull(cohort())
        assertTrue(put(env("next", -20.0))); assertTrue(put(e)); assertEquals(2L, cohort()!!.completed)
        assertEquals(10.0, cohort()!!.sumNetPct, 0.0)
    }
    @Test fun copiedImportRetainsBothReceiptsAndEvidenceAndNeverReseedsOldDefaultHistory() {
        val e = env("import"); put(e); val copy = LinkedHashMap(store.rows)
        store = Store().also { it.rows.putAll(copy) }; ModeLearning.forgetResident9465()
        assertTrue(put(e)); assertEquals(1L, cohort()!!.completed); assertEquals(0, store.commits)
    }
    @Test fun corruptBookCannotBeOverwrittenWithAnEmptyOrPartialCohort() {
        store.rows[ModeLearning.ENTRY_BOOK_9465] = "{\"recipe\":\"ENTRY_FACTS_9465\",\"epoch\":0}"
        val before = LinkedHashMap(store.rows); assertFalse(put(env("bad-wire"))); assertEquals(before, store.rows)
    }
    @Test fun exactIdentityDoesNotConflateDelimiterOrMalformedSurrogateKeys() {
        val ids = listOf("A|B", "A", "A:B", "A\ud800", "A\\ud800", "A\ud801", "A\ufffd")
        val keys = ids.map { ModeLearning.entryReceipt9465(env(it)) }
        assertEquals(ids.size, keys.toSet().size); assertTrue(keys.all { it.toByteArray(Charsets.UTF_8).toString(Charsets.UTF_8) == it })
        ids.forEach { assertTrue(put(env(it))) }; assertEquals(ids.size.toLong(), cohort()!!.completed)
    }
    @Test fun boundedFeatureMapsKeepAllOutcomeTotalsAndExplicitOverflowWithoutWinnerDependentEviction() {
        repeat(100) { i -> val e = env("cap$i", if (i % 2 == 0) 30.0 else -20.0); put(e, snap(e).copy(entryThresholdSnapshot = "scanner=SOURCE$i;liq=5000", v3Components = "phase=PHASE$i")) }
        val c = cohort()!!; assertEquals(100L, c.completed); assertEquals(64, c.sources.size); assertEquals(32, c.phases.size)
        assertEquals(36L, c.overflowSource); assertEquals(68L, c.overflowPhase); assertEquals(50L, c.wins); assertEquals(50L, c.losses)
        val roundTrip = ModeLearning.decodeEntryBook9465(store.rows[ModeLearning.ENTRY_BOOK_9465])
        assertEquals(store.rows[ModeLearning.ENTRY_BOOK_9465], ModeLearning.encodeEntryBook9465(roundTrip))
    }
    @Test fun totalUtf16FeatureBudgetDoesNotDropEconomicFactsOrTruncateLongKeysIntoOtherSources() {
        val seeded = linkedMapOf<String, ModeLearning.EntryCohort9465>()
        for (lane in listOf("MOONSHOT", "CORE", "EXPRESS", "QUALITY")) {
            val sources = (0 until 64).associate { i -> ("S$i" + "界".repeat(256)).take(256) to ModeLearning.Feature9465(5, 0) }
            seeded[lane] = ModeLearning.EntryCohort9465("PAPER", lane, 320, 320, 0, sumNetPct = 9600.0,
                minNetPct = 30.0, maxNetPct = 30.0, sources = sources)
        }
        val book = ModeLearning.EntryBook9465(0, seeded)
        assertEquals(ModeLearning.MAX_FEATURE_KEY_UNITS_9465, ModeLearning.featureKeyUnits9465(book))
        store.rows[ModeLearning.ENTRY_BOOK_9465] = ModeLearning.encodeEntryBook9465(book)
        val e = env("budget-loser", -20.0); assertTrue(put(e))
        val c = cohort()!!; assertEquals(321L, c.completed); assertEquals(1L, c.losses)
        assertEquals(1L, c.overflowSource); assertEquals(1L, c.overflowPhase)
        assertFalse(c.sources.containsKey("CREATE")); assertTrue(c.phases.isEmpty())
        val evidence = org.json.JSONObject(store.rows.getValue(ModeLearning.entryReceipt9465(e) + "|evidence"))
        assertEquals(-20.0, evidence.getDouble("netReturnPct"), 0.0); assertTrue(evidence.getBoolean("sourceCapacityUnknown"))
        assertEquals("CREATE", evidence.getString("scanner"))
    }
    @Test fun oversizedLaneIsExplicitCapacityCoverageAndItsFullExactReceiptSurvives() {
        val e = env("long-lane", 250.0, lane = "L".repeat(ModeLearning.MAX_LANE_CHARS_9465 + 1))
            // An unrecognized lane correctly infers UNKNOWN. This capacity case needs the actual producer's typed asset witness.
            .copy(assetClassTag = com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN.tag)
        assertNull(ModeLearning.terminalExclusion9465(e))
        assertTrue(put(e)); val b = ModeLearning.decodeEntryBook9465(store.rows[ModeLearning.ENTRY_BOOK_9465])
        assertEquals(1L, b.cohortOverflow); assertTrue(b.cohorts.isEmpty())
        val evidence = org.json.JSONObject(store.rows.getValue(ModeLearning.entryReceipt9465(e) + "|evidence"))
        assertEquals(e.lane, evidence.getString("lane")); assertEquals(250.0, evidence.getDouble("netReturnPct"), 0.0)
        assertTrue(evidence.getBoolean("cohortCapacityUnknown"))
        assertNull(cohort(lane = e.lane))
    }
    @Test fun oversizedLaneStillRequiresAnExplicitSolanaAssetWitness() {
        val e = env("long-lane-unknown", lane = "L".repeat(ModeLearning.MAX_LANE_CHARS_9465 + 1))
        assertEquals(com.lifecyclebot.engine.truth.AssetClass.UNKNOWN.tag, e.assetClassTag)
        for (asset in com.lifecyclebot.engine.truth.AssetClass.values().filter { it != com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN }) {
            val excluded = e.copy(assetClassTag = asset.tag)
            assertEquals("MODE_CROSS_ASSET_9465", ModeLearning.terminalExclusion9465(excluded))
            assertFalse(put(excluded))
        }
        assertTrue(store.rows.isEmpty()); assertEquals(0, store.commits); assertNull(cohort())
    }
    @Test fun capacityOverflowPreservesLossesExactReceiptsAndExistingCohortsAcrossRestart() {
        val ordinary = env("ordinary-loss", -20.0)
        assertTrue(put(ordinary)); val originalCohort = cohort()!!
        val prefix = "L".repeat(ModeLearning.MAX_LANE_CHARS_9465)
        val overflow = listOf(env("overflow-win", 250.0, lane = prefix + "A"),
            env("overflow-loss", -20.0, mode = "LIVE", lane = prefix + "B"),
            env("overflow-scratch", 0.0, lane = prefix + "A"))
            .map { it.copy(assetClassTag = com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN.tag) }
        for (e in overflow) {
            assertTrue(put(e))
            val evidence = org.json.JSONObject(store.rows.getValue(ModeLearning.entryReceipt9465(e) + "|evidence"))
            assertEquals(e.positionId, evidence.getString("positionId")); assertEquals(e.tradeId, evidence.getString("tradeId"))
            assertEquals(e.economicEventId, evidence.getString("economicEventId")); assertEquals(e.mint, evidence.getString("mint"))
            assertEquals(e.lane, evidence.getString("lane")); assertEquals(e.mode, evidence.getString("environment"))
            assertEquals(e.realizedReturnPct, evidence.getDouble("netReturnPct"), 0.0)
            assertEquals(e.realizedPnlSol, evidence.getDouble("netPnlSol"), 0.0)
            assertEquals(entryAt, evidence.getLong("entryAtMs")); assertEquals(e.atMs, evidence.getLong("terminalAtMs"))
            assertTrue(evidence.getBoolean("cohortCapacityUnknown"))
            assertNull(cohort(e.mode, e.lane))
        }
        val committed = LinkedHashMap(store.rows)
        ModeLearning.forgetResident9465(); assertTrue(ModeLearning.hydrate9465(store))
        overflow.forEach { assertTrue(put(it)) }; assertTrue(put(ordinary))
        assertEquals(committed, store.rows); assertEquals(4, store.commits)
        val book = ModeLearning.decodeEntryBook9465(store.rows[ModeLearning.ENTRY_BOOK_9465])
        assertEquals(3L, book.cohortOverflow); assertEquals(1, book.cohorts.size)
        assertEquals(originalCohort, cohort()); assertEquals(1L, cohort()!!.losses)
        for (e in overflow) assertNull(ModeLearning.getScoreBonus9465(e.lane, e.mode, "BUILDING", 5000.0, "CREATE", entryAt))
    }
    @Test fun laneAtCapacityBoundaryRetainsItsWholePositionOutcome() {
        val e = env("lane-at-limit", 250.0, lane = "L".repeat(ModeLearning.MAX_LANE_CHARS_9465))
            .copy(assetClassTag = com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN.tag)
        assertTrue(put(e))
        val c = cohort(lane = e.lane)!!
        assertEquals(1L, c.completed); assertEquals(250.0, c.sumNetPct, 0.0); assertEquals(1L, c.above200)
        val book = ModeLearning.decodeEntryBook9465(store.rows[ModeLearning.ENTRY_BOOK_9465])
        assertEquals(0L, book.cohortOverflow); assertEquals(1, book.cohorts.size)
        val evidence = org.json.JSONObject(store.rows.getValue(ModeLearning.entryReceipt9465(e) + "|evidence"))
        assertFalse(evidence.getBoolean("cohortCapacityUnknown")); assertEquals(e.lane, evidence.getString("lane"))
    }
    @Test fun explicitLearningEpochStartsNewActiveCohortAndDoesNotReplayOldTerminals() {
        val old = env("old"); put(old); val reset = old.atMs + 1L; LearningEpoch8164.setForTest8164(reset)
        assertNull(bonus()); assertFalse(put(old));
        val next = env("after").copy(atMs = reset + 10_000L)
        assertTrue(put(next)); assertEquals(1L, cohort()!!.completed)
        assertTrue(store.rows.containsKey(ModeLearning.entryReceipt9465(old)))
    }
    @Test fun concurrentRedeliverySerializesExactCommitAndPublishesOneImmutableSnapshot() {
        val e = env("threads"); val start = CountDownLatch(1); val failures = java.util.concurrent.atomic.AtomicInteger()
        val threads = (0 until 8).map { Thread { start.await(); if (!put(e)) failures.incrementAndGet() }.apply { start() } }
        start.countDown(); threads.forEach { it.join() }
        assertEquals(0, failures.get()); assertEquals(1L, cohort()!!.completed); assertEquals(1, store.commits)
    }
    @Test fun modeWorkerPermissionIsScopedAndRestoredAfterNestedExceptions() {
        val bus = com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
        assertFalse(bus.modeLearningWorkerEligible9465())
        try {
            bus.withRetryWorker9465 {
                assertTrue(bus.modeLearningWorkerEligible9465())
                try { bus.withRetryWorker9465<Unit> { throw IllegalStateException("nested") } } catch (_: IllegalStateException) {}
                assertTrue(bus.modeLearningWorkerEligible9465())
                throw IllegalArgumentException("worker")
            }
        } catch (_: IllegalArgumentException) {}
        assertFalse(bus.modeLearningWorkerEligible9465())
    }
    @Test fun modeWorkerPermissionCannotLeakToAnotherThreadOrInlineAdapter() {
        val bus = com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
        bus.withRetryWorker9465 {
            val other = java.util.concurrent.atomic.AtomicBoolean(true)
            Thread { other.set(bus.modeLearningWorkerEligible9465()) }.apply { start(); join() }
            assertFalse(other.get())
        }
        assertFalse(com.lifecyclebot.engine.truth.FinalizedBusConsumerBridge6465.deliverToMode9465(env("inline-no-io")))
        assertNull(cohort())
    }
    @Test fun oneBookAttemptUsesThePassBudgetWithoutGrantingLaterInlinePermission() {
        val bus = com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
        assertFalse(bus.reserveModeBookAttempt9465())
        bus.withRetryWorker9465 {
            assertTrue(bus.modeLearningWorkerEligible9465())
            assertTrue(bus.reserveModeBookAttempt9465())
            assertFalse(bus.modeLearningWorkerEligible9465())
            assertFalse(bus.reserveModeBookAttempt9465())
        }
        bus.withRetryWorker9465 { assertTrue(bus.reserveModeBookAttempt9465()) }
        assertFalse(bus.modeLearningWorkerEligible9465())
    }
    @Test fun existingCanonicalStartupAndDecisionReadersAreWiredWithoutLegacyCollectiveUpload() {
        fun src(file: String) = java.io.File("src/main/kotlin/com/lifecyclebot/engine/$file").readText()
        fun executable(source: String) = source.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .lineSequence().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")
        val bus = src("truth/CanonicalFinalizedTradeBus6464.kt")
        assertTrue(bus.substringAfter("private val CANONICAL_CONSUMERS_6485").substringBefore("fun ensureCanonicalConsumers6485").contains("\"ModeLearning9465\""))
        assertTrue(src("truth/FinalizedBusConsumerBridge6465.kt").contains("\"ModeLearning9465\" -> deliverToMode9465(env)"))
        val delivery = bus.substringAfter("private fun deliverOne6734(").substringBefore("fun deliverToConsumers(")
        assertTrue(delivery.indexOf("!modeLearningWorkerEligible9465()") < delivery.indexOf("hasAck6486"))
        assertTrue(bus.substringAfter("fun requestRetry6486()").substringBefore("fun ack(").contains("withRetryWorker9465 { redeliverPending6486() }"))
        val persistence = src("LearningPersistence.kt")
        val callback = persistence.substringAfter("loadAll()\n").substringBefore("Invoked by each tracker's record")
        assertTrue(callback.indexOf("restoreComplete8086 = true") < callback.indexOf("ModeLearning.hydrate9465()"))
        assertTrue(persistence.contains("fun currentStoreReady9465(): Boolean = db != null && restoreComplete8086 && !importAwaitingRestart8086"))
        val bot = executable(src("BotService.kt"))
        assertFalse(bot.contains("ModeLearning.getAllModeStats()")); assertFalse(bot.contains("CollectiveLearning.syncModeLearning(snapshots)"))
        assertTrue(bot.contains("CollectiveLearning.uploadPerformanceGenome"))
        val mode = executable(src("SolanaMarketScanner.kt").substringAfter("object ModeLearning {").substringBefore("class SolanaMarketScanner"))
        val record = mode.substringAfter("internal fun recordTerminal9465(").substringBefore("internal fun hydrate9465(")
        assertFalse(record.contains("selfHealingCheckForMode(")); assertFalse(record.contains("modeData"))
        assertTrue(record.contains("store.commit(receipt")); assertTrue(mode.contains("LearningPersistence.currentStoreReady9465()"))
        val cortex = executable(src("cortex/CortexVotersWide8004.kt"))
        assertTrue(cortex.contains("ModeLearning.getScoreBonus9465(lane, com.lifecyclebot.engine.LearningEnvironment7835.mode()"))
        // The full source check stays independent of comments: no flat SMART_SNIPER fallback in the Mode reader.
        val reader = executable(src("LifecycleStrategy.kt")).substringAfter("val environment9465 =").substringBefore("if (modeBonus != 0)")
        assertTrue(reader.contains("CanonicalPositionAuthority6441.getPosition(it.positionId)")); assertFalse(reader.contains("SMART_SNIPER"))
        assertTrue(reader.contains("decisionAtMs = modeDecisionAt9465"))
    }
}
