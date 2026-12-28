package com.lifecyclebot.engine.cortex

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.LearningPersistence
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.SpecialistBrainBridge7542
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7885 — AATE Cortex runtime (plan v1 §2, v2 §E builds 4-10).
 *
 *   snapshot   one frozen read per (mint, lane) decision: every voter's raw
 *              opinion + feature provenance (OBSERVED / UNKNOWN / STALE)
 *   ledger     every voter graded prequentially on forward labels (net of
 *              cost, admitted AND refused candidates) — authority is earned
 *              per lane and decays when skill does
 *   fusion     authority x independence pooling around the lane prior
 *   rules      a Constitution that can only refuse, every refusal named
 *   authority  the Cortex refuses in PAPER once its REFUSE record is proven
 *              (bar V1, n>=20) and in LIVE at n>=40; it overrules a live
 *              edge-gate refusal only when its STRONG record is proven.
 *              Until then it shadows: what it would have done is counted.
 *              V5.0.7955: STRONG-side authority is graduated (0..1 from 15
 *              grades); overrule from 0.5, size-up scaled by the fraction.
 *
 * Horizon: every lane is graded on THE read — label slot 60, the 5-minute
 * spike-credited label (V5.0.7946). V5.0.7948: a decision is filed under the
 * bucket assigned by the ledger of the same label epoch (see restorePending).
 *
 * Nothing here sizes a trade. Every entry point fails open (null / false).
 */
object Cortex7885 {
    // V5.0.8318 — 20 s made most decision-time captures cold (5.0.8314: capture meanLagMs 111,764; each queued capture re-ran
    // a full assessment, damaging labels, not entry timing). A 60 s assessment still carries its own stale mark
    // (priceAge > MARK_STALE_MS) and the cache stays bounded by MAX_ASSESS_CACHE / ASSESS_PRUNE_AT_8144.
    private const val ASSESS_TTL_MS = 60_000L
    private const val PENDING_TTL_MS = 5L * 60L * 60_000L
    /** Hour-lane decisions awaiting their first model grade; paired checkpoints preserve the original prediction. */
    private const val DEFERRED_HOUR_MAX_8415 = 20_000
    private const val HOUR_GRADE_MIN_MS_8415 = CortexForwardEpoch8521.HOUR_MS
    private val deferredHour8415 = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    /** Pure: does this 5-minute label defer its model grade to the hour (hour-graded lane, clean authority label)? */
    internal fun deferHourRule8415(hourLane: Boolean, accepted: Boolean, authority: Boolean, lateFirstPrice: Boolean, lateRead: Boolean): Boolean =
        hourLane && accepted && authority && !lateFirstPrice && !lateRead

    /** Pure: is a revision at [horizonMs] the hour outcome (not an intermediate 15-minute checkpoint)? */
    internal fun hourGradeDue8415(horizonMs: Long): Boolean = horizonMs >= HOUR_GRADE_MIN_MS_8415

    // The mandate is frozen on the original pending prediction, never looked up again for a later label or replay.
    private fun hourDeferred8415(p: Pending, accepted: Boolean, authority: Boolean, late: Boolean, lateRead: Boolean): Boolean =
        deferHourRule8415(p.outcomeKind8394 == CortexForwardEpoch8521.HOUR_KIND, accepted, authority, late, lateRead)
    private const val MAX_PENDING = 8_000
    private const val MAX_ASSESS_CACHE = 4_000
    /**
     * V5.0.7947 — the forward-label ledgers moved to a new key. They were graded on
     * 60/240-minute, spike-blind labels; since 7945/7946 a label is the 5-minute read
     * with the spike tiers credited, so the old grades measured a different thing and
     * kept refusing on it (5.0.7944: C3 on CASHGEN 1,006). The realised-trade ledgers
     * ("real") are fills and exits, still true, and carry over. The old key is left in
     * place, untouched.
     */
    // V5.0.8064 — the voters were graded on spike-credited labels; they restart on the honest label (the realised-trade
    // ledgers carry over from the 7947 key, as they did from the original).
    private const val PERSIST_KEY = CortexForwardEpoch8521.BOOKS
    private const val LEGACY_PERSIST_KEY_7947 = "CORTEX_7885_V8064"
    private const val PERSIST_EVERY = 40
    private const val MARK_STALE_MS = CortexLabelHygiene8144.DECISION_MARK_STALE_MS_8871

    class Assessment(
        val lane: String,
        val runnerLane: Boolean,
        val raws: DoubleArray,
        val ids: List<String>,
        val edges: List<DoubleArray>,
        val regime: String,
        val fused: CortexLedger7885.Fused,
        val calibratedEdge: Double,
        val bucket: CortexScoreboard7885.Bucket,
        val unknownFeatures: Int,
        val staleMark: Boolean,
        val atMs: Long,
        val prediction8076: CortexLedger7885.PredictionSnapshot8076? = null,
        /** Runner-tail diagnostic. Since 8372 it cannot substitute for this token's displayed forecast/verdict. */
        val tailEv8324: Double = Double.NaN,
        /** Frozen score semantics; legacy snapshots retain version 0 rather than being relabelled after the outcome. */
        val scoreVersion8372: Int = CortexForwardEpoch8521.SCORE_VERSION,
        /** The slope-free predictor actually paired with this outcome; never recomputed from a changed lane prior. */
        val calibrationInput8372: Double = Double.NaN,
        /** Hot-cache ordering only: frozen input time, or read start for a live input. [atMs] remains read completion. */
        val inputAtMs8522: Long = atMs,
        /** Hot operator-policy binding only; restored historical reads deliberately remain unbound. */
        val opportunitySource8522: CortexOpportunityPolarity8522.Source? = null,
        /** Mode of the completed in-session read. Historical reads without this witness
         * may remain diagnostic, but cannot be a new paper ticket's pre-fill prediction. */
        val captureMode9865: String = "UNKNOWN",
    )

    private fun predictionForGrade8076(a: Assessment): CortexLedger7885.PredictionSnapshot8076 =
        a.prediction8076 ?: CortexLedger7885.PredictionSnapshot8076(
            DoubleArray(a.ids.size) { Double.NaN }, DoubleArray(a.ids.size) { Double.NaN }, Double.NaN, Double.NaN,
        )

    private class Pending(val a: Assessment, val legacyAdmitted: Boolean, val atMs: Long, val vetoRule: String? = null, val source: String = "", val setup7961: String = "",
                          /** V5.0.8094 — every OTHER setup the coin fired in this lane (session-only): each is graded in its own cell. */
                          val fired8094: List<String> = emptyList()) {
        /** V5.0.8153 — the strategy the coin trades as at the decision (selectedSetup8094, taken with the snapshot). */
        @Volatile var selected8153: String = ""
        /** V5.0.8169 — the voters were read after this decision's forward label started (CortexAudit8169.voterReadLeaks8169). */
        @Volatile var lateRead8169: Boolean = false
        /** 8196: capture-time account mode and complete refusal are immutable provenance. */
        @Volatile var decisionMode8196: String = "UNKNOWN"
        @Volatile var decisionReason8196: String? = null
        /** Owned by this exact observation, never borrowed from a newer mint|lane capture. */
        @Volatile var context8372: DecisionCtx8144? = null
        var outcomeKind8394: String = CortexForwardEpoch8521.targetKind(a.lane)
        var outcomeDueAtMs8394: Long = atMs + CortexForwardEpoch8521.targetHorizon(outcomeKind8394)
    }

    private val ledger = CortexLedger7885().also { it.runnerLane8324 = { l -> isRunner(l) } }  // V5.0.8324 — anti-runner seats demoted
    private val board = CortexScoreboard7885()
    private val calibration = CortexCalibration7901()
    private val realLedgers = HashMap<String, CortexLedger7885>()   // mode -> outcome-truth ledger
    /** V5.0.8904 — the brief's census of the assessment ledger's seats and each outcome-truth ledger's. */
    fun census8904(): String = try {
        synchronized(this) { "main{${ledger.census8904(this)}}" + realLedgers.entries.joinToString("") { (m, l) -> " $m{${l.census8904(this)}}" } }
    } catch (_: Throwable) { "main{busy}" }
    /** V5.0.8309 — census: the voter seat ledger plus the per-mode outcome-truth ledgers (learning: counted, never trimmed). */
    fun ledgerBytes8309(): Long = ledger.estBytes8309().coerceAtLeast(0L) +
        (try { realLedgers.values.toList() } catch (_: Throwable) { emptyList() }).sumOf { it.estBytes8309().coerceAtLeast(0L) }
    private val assessCache = ConcurrentHashMap<String, Assessment>()

    /** A slow older input may finish last, but cannot replace a newer prediction. Equal input clocks keep the first read. */
    @Synchronized
    internal fun publishAssessment8522(key: String, a: Assessment): Assessment {
        val current = assessCache[key]
        if (current == null || current.inputAtMs8522 < a.inputAtMs8522) {
            assessCache[key] = a
            return a
        }
        return current
    }

    private val pending = ConcurrentHashMap<String, Pending>()

    // ── V5.0.8443 §A_REDECIDED_COIN_KEEPS_ITS_EARLIER_LABEL ──
    // pending holds one decision per mint|lane. A re-decision inside the 5-minute read replaced it and marked the earlier
    // one lost; that decision's own label (priced, on time) then arrived and was dropped as LABEL_EPISODE_MISMATCH_8371
    // (8439: LABEL_LOST_EPISODE_MISMATCH 641 of 2695 lost). The earlier decision now waits here, keyed by its own time,
    // for its own label; it is marked lost only when that label is lost too, or when it is evicted.
    private val superseded8443 = ConcurrentHashMap<String, Pending>()
    private const val MAX_SUPERSEDED_8443 = 4_000
    // superseded by V5.0.8447 — 90 minutes, pending's own reach (DEAD_PENDING_MS_8144; was 2 h): no label arrives later.
    private const val SUPERSEDED_MAX_AGE_MS_8443 = 90L * 60_000L
    private val supersededKept8443 = AtomicLong(0)
    private val supersededEvicted8443 = AtomicLong(0)

    /**
     * Pure (V5.0.8443): the ids to evict from [atById] (id -> decision time): every one older than [maxAgeMs], then the
     * oldest until at most [max] remain.
     */
    fun evictSuperseded8443(atById: Map<String, Long>, nowMs: Long, max: Int, maxAgeMs: Long): List<String> {
        val stale = atById.filter { nowMs - it.value > maxAgeMs }.keys
        val rest = atById.filterKeys { it !in stale }
        val over = (rest.size - max).coerceAtLeast(0)
        return stale.toList() + rest.entries.sortedBy { it.value }.take(over).map { it.key }
    }

    /** Called inside the capture publish (the Cortex monitor): keep [old] for its own label; evict as the cap requires. */
    private fun keepSuperseded8443(key: String, old: Pending, nowMs: Long) {
        superseded8443["$key|${old.atMs}"] = old
        supersededKept8443.incrementAndGet()
        if (superseded8443.size <= MAX_SUPERSEDED_8443 && supersededKept8443.get() % 64L != 0L) return
        evictSupersededNow8447(nowMs)
    }

    /** Under the Cortex monitor: evict the stale / over-cap superseded episodes, each marked lost in the grade book. */
    private fun evictSupersededNow8447(nowMs: Long) {
        if (superseded8443.isEmpty()) return
        for (id in evictSuperseded8443(superseded8443.mapValues { it.value.atMs }, nowMs, MAX_SUPERSEDED_8443, SUPERSEDED_MAX_AGE_MS_8443)) {
            val p = superseded8443.remove(id) ?: continue
            val k = id.substringBeforeLast('|')
            if (gradeBook8144.decision(id) == null) gradeBook8144.addDecision(newDecision8144(id, k, p, p.context8372, verdict8144(k, p, p.context8372)))
            gradeBook8144.markLost(id)
            supersededEvicted8443.incrementAndGet()
        }
    }

    /** V5.0.8443 — "superseded8443[kept=.. waiting=.. evicted=..]". */
    fun supersededLine8443(): String =
        "superseded8443[kept=${supersededKept8443.get()} waiting=${superseded8443.size} evicted=${supersededEvicted8443.get()}]"
    private val shadowPending8372 = ConcurrentHashMap<String, Pending>()
    private val shadowCtx8372 = ConcurrentHashMap<String, DecisionCtx8144>()
    private val outcomeBook8372 = CortexOutcomeBook8372()
    private val gradingForward8372 = ConcurrentHashMap.newKeySet<String>()
    private val shadowReady8372 = ConcurrentHashMap<String, CortexOutcomeBook8372.Terminal8372>()
    private val shadowFlushRunning8372 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val durableTraining8372 = ConcurrentHashMap<String, String>()
    private const val TRAINING_RECEIPT_8372 = "CORTEX_TRAINING_8372|"
    private val voterFailures = ConcurrentHashMap<String, AtomicLong>()
    private val counters = ConcurrentHashMap<String, AtomicLong>()
    private val assessed = AtomicLong(0)
    private val graded = AtomicLong(0)
    private val sincePersist = AtomicLong(0)
    private val assessNanos = AtomicLong(0)
    @Volatile private var loaded = false

    private fun inc(k: String) { counters.computeIfAbsent(k) { AtomicLong(0) }.incrementAndGet() }

    private fun canon(lane: String): String {
        val c = try { com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(lane).uppercase() } catch (_: Throwable) { "" }
        return if (c.isBlank()) lane.trim().uppercase() else c
    }

    private fun accountMode8077(): String = if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) "PAPER" else "LIVE"

    private fun credits7888(): Double = try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.creditsToday7888() } catch (_: Throwable) { 0.0 }

    // V5.0.8187 — the robust read, with the raw stored mean beside it where the cap rules the raw mean out.
    private fun fmtStat(s: CortexLedger7885.Stat): String = CortexLedger7885.fmt8187(s)
    private fun fmtRow8153(n: Int, mean: Double): String = if (n < 1 || !mean.isFinite()) "-" else "n$n/${"%+.1f".format(mean)}%"

    private fun isRunner(lane: String): Boolean =
        try { com.lifecyclebot.engine.RunnerExitProfile7277.isRunnerLane(lane) } catch (_: Throwable) { false }

    /**
     * V5.0.8623 §VOTER_GRAPH_RETIRED — the ~400-voter per-decision read (assess / capture / grade) is retired. 14:12 dump
     * (8622, 143 min): it assessed 9,086 decisions, graded 127, and held no power on any lane (every lane SUSPENDED / INVERTED
     * / INSUFFICIENT; "did: refusedPaper=0 refusedLive=0 overruled=0 sizedUp=0"), while its threads burned ~18 CPU-s a minute
     * (cortex, cortex-persist, cortex-capture), its pending book was the largest restored blob (CORTEX_PENDING_8521 26.7 M
     * chars, re-encoded on every checkpoint) and the 512 MB heap sat at 100 % with blocking GC 7,704 s of 8,598 s uptime until
     * an OutOfMemoryError. The realised books (live closes per lane / setup, the label-to-bank offset, the veto record) are
     * still restored, read and fed by closes; only the voter graph stops. Every reader of an assessment already treats null
     * as "no Cortex read" (no overrule, no paper choice, conviction x1).
     */
    private val VOTER_GRAPH_RETIRED_8623: Boolean = voterGraphRetired8623(graphMode8684(System.getProperty("aate.cortexVoterGraph8623")))

    // V5.0.9344 — owner, 9 Dec: "the Cortex voter graph ... switched off in production, so the Cortex assesses nothing" — back
    // on in its BOUNDED sampled form (8644 / 8649 / 8684: one worker read per sample gap, never inline on a decision, pending
    // capped). 9286 had set "off". Its authority is unchanged: a read binds nothing on a lane until the Cortex's picks beat
    // the main stack's admits there (provenOverStack8539), so a cold Cortex only learns. No read is taken while the heap is at
    // the retention policy's HARD line ([heapAllows9344]): the 8623 crash was the unbounded graph on a full heap.
    internal const val GRAPH_MODE_DEFAULT_8684 = "sampled"

    /** Pure: may a graph sample be taken with the heap at [frac] of its limit? */
    internal fun heapAllows9344(frac: Double): Boolean =
        !frac.isFinite() || frac < com.lifecyclebot.engine.RetentionPolicy8136.HARD_FRAC_8136
    private fun heapOk9344(): Boolean {
        val rt = Runtime.getRuntime()
        val ok = heapAllows9344((rt.totalMemory() - rt.freeMemory()).toDouble() / rt.maxMemory().toDouble())
        if (!ok) inc("CORTEX_SAMPLE_HEAP_HELD_9344")
        return ok
    }
    fun graphMode8684(prop: String?): String = prop?.trim()?.takeIf { it.isNotEmpty() } ?: GRAPH_MODE_DEFAULT_8684

    /** Owner authority: the inverted voter graph stays OFF on live APKs until proven.
     * Tests opt into `on`; an explicit `sampled` diagnostic can run a bounded shadow graph.
     * Neither changes V3/V4's native decision authority. */
    fun voterGraphRetired8623(prop: String?): Boolean = prop != "on" && prop != "sampled"

    /** No implicit 400-voter reads on a memory-constrained production device. */
    fun voterGraphBounded8644(prop: String?): Boolean = prop == "sampled"

    private val BOUNDED_VOTER_GRAPH_8644 = voterGraphBounded8644(graphMode8684(System.getProperty("aate.cortexVoterGraph8623")))

    /** V5.0.8684 — the in-memory pending decisions the sampled graph may hold (~10 decisions a minute over 5 h horizons is far less). */
    private const val PENDING_CAP_SAMPLED_8684 = 1_500
    private fun pendingCap8684(): Int = if (BOUNDED_VOTER_GRAPH_8644) PENDING_CAP_SAMPLED_8684 else MAX_PENDING
    // V5.0.8649 — 8648 sampled only 120 graphs per hour across every lane and graded none.
    // The measured graph read was p50=28ms, p90=265ms. A still-bounded 6s global
    // budget plus an independent 20s ceiling for speculative prewarm restores
    // pre-decision evidence without running voters on the scanner thread.
    private const val GRAPH_SAMPLE_GAP_MS_8644 = 6_000L
    private const val PREWARM_SAMPLE_GAP_MS_8649 = 20_000L
    private val sampleBudget8871 = CortexSampleBudget8871(GRAPH_SAMPLE_GAP_MS_8644)
    private val prewarmBudget8871 = CortexSampleBudget8871(PREWARM_SAMPLE_GAP_MS_8649)
    /** One labelled capture per sampled graph read; repeated same-mint decisions retain their cheap playbook labels. */
    private val capturedSampleEpoch8644 = ConcurrentHashMap<String, Long>()

    /** At most ten fresh reads a minute globally; reused cached reads cost no additional graph work. */
    fun sampleDue8644(previousMs: Long, nowMs: Long): Boolean =
        nowMs > 0L && (previousMs == 0L || (nowMs >= previousMs && nowMs - previousMs >= GRAPH_SAMPLE_GAP_MS_8644))

    private fun reserveSample8644(): Boolean {
        if (!BOUNDED_VOTER_GRAPH_8644) return true
        if (!heapOk9344()) return false
        return when (sampleBudget8871.claim()) {
            CortexSampleBudget8871.Claim.GRANTED -> { inc("CORTEX_SAMPLE_GRANTED_8644"); true }
            CortexSampleBudget8871.Claim.WAIT -> { inc("CORTEX_SAMPLE_QUOTA_8644"); false }
            CortexSampleBudget8871.Claim.CONTENDED -> { inc("CORTEX_SAMPLE_CONTENTION_8644"); false }
        }
    }

    // V5.0.8684 — an ADMITTED decision (the ones that become trades) gets a graph read from its own small quota when the global
    // one is spent: 8680 bound 0 of 16 live closes to a Cortex decision record (binding8187 unmatched=16), so the Cortex could
    // never learn from a real fill. FDG allowed ~2.4 decisions a minute; one admitted read per [ADMITTED_SAMPLE_GAP_MS_8684].
    private const val ADMITTED_SAMPLE_GAP_MS_8684 = 2_000L
    private val admittedBudget8871 = CortexSampleBudget8871(ADMITTED_SAMPLE_GAP_MS_8684)

    private fun reserveAdmitted8684(): Boolean {
        if (!BOUNDED_VOTER_GRAPH_8644) return true
        if (!heapOk9344()) return false
        return when (admittedBudget8871.claim()) {
            CortexSampleBudget8871.Claim.GRANTED -> { inc("CORTEX_ADMITTED_SAMPLE_GRANTED_8684"); true }
            CortexSampleBudget8871.Claim.WAIT -> { inc("CORTEX_ADMITTED_QUOTA_8684"); false }
            CortexSampleBudget8871.Claim.CONTENDED -> { inc("CORTEX_ADMITTED_CONTENTION_8871"); false }
        }
    }

    private val prewarms = CortexPrewarm9645(prewarmBudget8871, sampleBudget8871, BOUNDED_VOTER_GRAPH_8644)
    private fun prewarmHeapAllows(): Boolean {
        if (!BOUNDED_VOTER_GRAPH_8644) return true
        if (!heapOk9344()) return false
        return true
    }

    private fun claimCapture8644(key: String, assessedAtMs: Long, nowMs: Long): Boolean {
        if (!BOUNDED_VOTER_GRAPH_8644) return true
        if (capturedSampleEpoch8644.size > 4_000)
            capturedSampleEpoch8644.entries.removeIf { nowMs - it.value > 120_000L }
        repeat(8) {
            val previous = capturedSampleEpoch8644.putIfAbsent(key, assessedAtMs)
            if (previous == null) return true
            if (previous >= assessedAtMs) return false
            if (capturedSampleEpoch8644.replace(key, previous, assessedAtMs)) return true
        }
        inc("CORTEX_CAPTURE_SAMPLE_CONTENTION_8644")
        return false
    }

    /** Snapshot + votes + fusion for (ts, lane); cached briefly so the gate and the labeler see one read. */
    fun assess(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis(),
               inputAtMs8522: Long = nowMs,
               opportunitySource8522: CortexOpportunityPolarity8522.Source? = null,
               sampleReserved8644: Boolean = false,
               maxCacheAgeMs8653: Long = ASSESS_TTL_MS): Assessment? {
        if (ts.mint.isBlank() || laneRaw.isBlank()) return null
        val lane = canon(laneRaw)
        val key = "${ts.mint}|$lane"
        // V5.0.8418 — the coin reached scoring: a first-block scan deferred at its safety check is released now.
        try { com.lifecyclebot.engine.BundleScanScope8418.noteScored8418(ts.mint, nowMs) } catch (_: Throwable) {}
        if (VOTER_GRAPH_RETIRED_8623) return null
        assessCache[key]?.let {
            if (opportunitySource8522 == null) { if (nowMs - it.atMs in 0L..maxCacheAgeMs8653) return it }
            else if (CortexOpportunityPolarity8522.currentInput8522(opportunitySource8522, it, nowMs)) return it
        }
        if (!sampleReserved8644 && !reserveSample8644()) return null
        // Only the explicitly frozen operator read can bind an opportunity action. Older learning-cache reads
        // remain valid learning observations, but were not captured under this source-identity contract.
        val source8522 = opportunitySource8522
        val captureMode9865 = accountMode8077()
        ensureLoaded()
        // Freeze the input's own price clock before reading voters. A later, different registry quote
        // cannot make the old snapshot fresh, and an observation after inputAtMs cannot enter this read.
        val priceAt8871 = com.lifecyclebot.engine.ObservedPriceIdentity8871.observedAt(
            com.lifecyclebot.engine.ObservedPriceIdentity8871.Observation(ts.mint, ts.lastPrice, ts.lastPriceUpdate),
            inputAtMs8522,
            try { com.lifecyclebot.engine.truth.CanonicalPriceMarkRegistry6522.get(ts.mint)
                ?.takeIf { it.priceUnits7424 == "USD_PER_TOKEN" }
                ?.let { com.lifecyclebot.engine.ObservedPriceIdentity8871.Observation(
                    it.canonicalAssetId7424, it.priceUsd.value.toDouble(), it.timestampMs) }
            } catch (_: Throwable) { null })
        val t0 = System.nanoTime()
        val nativeAtInput = source8522?.originalOpinions8522 ?: CortexVoters7885.opinionsAtInput(ts, inputAtMs8522)
        // Delayed captures share the decision clock for every static and dynamic
        // voter. Completion and late-label checks still use the worker clock.
        fun readStaticAtInput(nowMs: Long) =
            CortexVoters7885.readAll(ts, lane, nowMs, voterFailures, coreVoters8291(lane, nowMs))
        val staticRaws = CortexVoters7885.withOriginalOpinions8522(ts.mint, nativeAtInput) {
            readStaticAtInput(inputAtMs8522)
        }
        val runner = isRunner(lane)
        val voters: List<CortexVoters7885.Voter> = CortexVoters7885.ALL
        // V5.0.7895 — dynamic voters: every V3 UnifiedScorer module recorded for this mint (read outside the Cortex lock).
        val dynamic8325 = try { CortexVoters7885.withOriginalOpinions8522(ts.mint, nativeAtInput) {
            CortexVoters7885.dynamicVotes(ts, inputAtMs8522)
        } } catch (_: Throwable) { emptyList() }
        val baseVotes8325 = voters.mapIndexed { i, v -> CortexLedger7885.Vote(v.id, v.edges, staticRaws[i], v.evidence) } + dynamic8325
        // V5.0.7898 — Cortex v4: the decision is read in the current market regime.
        val regime = try { com.lifecyclebot.engine.RegimeDetector.currentRegime().name } catch (_: Throwable) { "" }
        // V5.0.8325 §LOCK_ONLY_FOR_SMALL_STATE — ONE short critical section per assessment: the cross votes, the fusion over the
        // ledger's seats and the calibration slope. Every voter read, pond, ranking, sheet and persistence read is outside it.
        val wait8324 = System.nanoTime()
        val locked8325 = synchronized(this) {
            noteAssessWait8324(System.nanoTime() - wait8324)
            val cross = try { crossVotes(lane, staticRaws) } catch (_: Throwable) { emptyList() }
            val fp = ledger.fuseWithSnapshot8324(lane, baseVotes8325 + cross, regime)  // Freeze the raw prequential prediction before the optional cost-basis projection.
            val offset8404 = executableOffset8187(lane)
            val fit8404 = calibration.netFit8372(lane, offset8404)
            Locked8325(cross, fp.first, fp.second, calibration.slope(lane), fit8404,
                fp.first, offset8404)   // V5.0.8418 — no shadow cost credit: every read pays the full offset (CortexLedger7885.effectiveReadOffset8404)
        }
        val dyn = dynamic8325 + locked8325.cross
        val ids = CortexVoters7885.IDS + dyn.map { it.voterId }
        val edges = CortexVoters7885.EDGES + dyn.map { it.edges }
        val raws = DoubleArray(ids.size) { i -> if (i < staticRaws.size) staticRaws[i] else dyn[i - staticRaws.size].raw }
        val fused = locked8325.fused
        val prediction8076 = locked8325.prediction
        // V5.0.7901 — Cortex v7: buckets read the calibrated edge, not the raw one.
        // V5.0.8187 — and executable: the lane's label-to-bank gap comes off the edge the bucket is read on.
        // V5.0.8325 §REGIME_NEUTRAL_SCALP_ORDER — a scalp lane reads the voters' deviation around the lane's ALL-regime prior: the
        // regime-conditioned prior made every coin of a regime share one edge, so the lane's ordering was a bet on the regime's
        // past mean (TREASURY ic -0.33 INVERTED, QUALITY / BLUECHIP / CYCLIC FLAT on lanes with few seated voters).
        // One frozen per-token NET-return forecast drives the panel, verdict and validation record.
        // Log-growth, lane rank and tail ponds remain diagnostics; they must not silently rewrite YES/NO.
        val calibrated = calibratedRead8372(runner, fused, locked8325.slope, locked8325.net8372, locked8325.executionOffset8404, locked8325.costFused8404)
        val ev8324 = if (runner) tailEvNow8324(lane, fused) else Double.NaN
        val bucket = bucketNow8418(lane, runner, calibrated, fused.runnerRate, ev8324, locked8325.net8372)
        // A queued/shared voter read or model-lock wait can cross the label's fill deadline. The assessment did not
        // exist at call-start: stamp its actual completion, so that waiting never masquerades as decision-time evidence.
        val readCompletedMs8522 = maxOf(nowMs, System.currentTimeMillis())
        val priceAge = if (priceAt8871 > 0L) readCompletedMs8522 - priceAt8871 else Long.MAX_VALUE
        val a = Assessment(lane, runner, raws, ids, edges, regime, fused, calibrated, bucket, raws.count { !it.isFinite() }, priceAge < 0L || priceAge > MARK_STALE_MS, readCompletedMs8522, prediction8076, ev8324,
            calibrationInput8372 = calibratedRead8325(runner, fused, 1.0), inputAtMs8522 = inputAtMs8522,
            opportunitySource8522 = source8522?.takeIf {
                it == operatorSource8522(ts, lane, accountMode8077(), it.originalOpinions8522)
            }, captureMode9865 = captureMode9865.takeIf { it == accountMode8077() } ?: "UNKNOWN")
        try { CortexInvariants7911.recordProvenance(ts, a.atMs) } catch (_: Throwable) {}
        assessNanos.addAndGet(System.nanoTime() - t0)
        noteAssessMs8187((System.nanoTime() - t0) / 1_000_000.0)
        assessed.incrementAndGet()
        if (assessCache.size >= MAX_ASSESS_CACHE) assessCache.entries.removeIf { nowMs - it.value.atMs > ASSESS_TTL_MS }
        if (assessCache.size >= ASSESS_PRUNE_AT_8144) pruneAssess8144(nowMs)
        // V5.0.8368: every NEW Cortex lane assessment attempts an independent shadow decision episode.
        // The native-opinion shadow hook is not a Cortex verdict; this keeps YES/NO/HOLD outcomes
        // distinct even when FDG blocks the candidate. Never changes LIVE/PAPER authority or fills.
        val shadowId8372 = "$key|${a.atMs}"
        val shadowContext8372 = try { decisionCtx8144(ts, lane, false, "CORTEX_SHADOW_${a.bucket.name}") } catch (_: Throwable) { null }
        val reserved8372 = synchronized(this) {
            // Publish only after ownership exists. A concurrent capture must not see a prediction whose
            // forward alias cannot yet bind. Coalesced assessments also keep the first immutable prediction.
            assessCache[key]?.let {
                if (opportunitySource8522 == null) { if (nowMs - it.atMs in 0L..maxCacheAgeMs8653) return it }
                else if (CortexOpportunityPolarity8522.currentInput8522(opportunitySource8522, it, nowMs)) return it
            }
            outcomeBook8372.prune(nowMs - GRADED_KEEP_MS_8013)
            outcomeBook8372.reserve(shadowId8372, a.atMs).also { reserved ->
                if (reserved) {
                    shadowPending8372[shadowId8372] = Pending(a, false, a.atMs, source = ts.source).also {
                        it.decisionMode8196 = accountMode8077()
                        it.decisionReason8196 = "CORTEX_SHADOW_${a.bucket.name}"
                        it.context8372 = shadowContext8372
                    }
                    if (shadowContext8372 != null) shadowCtx8372[shadowId8372] = shadowContext8372
                }
                // Read completion controls causality; input time separately controls cache publication order.
                publishAssessment8522(key, a)
            }
        }
        try {
            if (reserved8372) LanePlaybook7907.onShadowObserved8372(ts.mint, lane, a.atMs)
            // Price evidence has its own bounded observation lifecycle. A simulated non-fill must not
            // decide whether this already-frozen prediction gets a future price outcome.
            if (reserved8372 && shadowContext8372?.executable == true && !a.staleMark)
                com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.observe(
                ts, lane, false, "CORTEX_SHADOW_${a.bucket.name}", a.atMs)
            val opened8372 = if (reserved8372) com.lifecyclebot.engine.truth.ExploreShadow8347.onCortexAssessment8368(
                ts, a.lane, a.bucket.name, a.fused.pWin, a.atMs,
            ) else null
            if (opened8372 == null && reserved8372) synchronized(this) {
                if (outcomeBook8372.cancelUnopened(shadowId8372)) { shadowPending8372.remove(shadowId8372); shadowCtx8372.remove(shadowId8372) }
            }
        } catch (_: Exception) {
            synchronized(this) { if (outcomeBook8372.cancelUnopened(shadowId8372)) { shadowPending8372.remove(shadowId8372); shadowCtx8372.remove(shadowId8372) } }
            inc("CORTEX_SHADOW_DELIVERY_ERROR_8368")
        }
        return a
    }

    /** V5.0.8325 — what the assessment's one critical section returns. */
    private class Locked8325(val cross: List<CortexLedger7885.Vote>, val fused: CortexLedger7885.Fused,
                             val prediction: CortexLedger7885.PredictionSnapshot8076, val slope: Double,
                             /** Arithmetic net-return calibration, read in the same critical section. */
                             val net8372: CortexCalibration7901.NetFit8372? = null,
                             val costFused8404: CortexLedger7885.Fused = fused,
                             val executionOffset8404: Double = 0.0)

    /** A flat/unmeasured map has no token discrimination: retain the original fused token read, never a lane-wide HOLD. */
    internal fun calibratedRead8372(runner: Boolean, fused: CortexLedger7885.Fused, slope: Double,
                                    fit: CortexCalibration7901.NetFit8372?, executionOffset: Double = 0.0,
                                    costFused8404: CortexLedger7885.Fused = fused): Double {
        if (fit?.calibrated == true) {
            val edge = fit.expectedNetPct8372(calibratedRead8325(runner, fused, 1.0))
            if (edge.isFinite()) return edge
        }
        return calibratedRead8325(runner, costFused8404, slope) - executionOffset.takeIf { it.isFinite() && it > 0.0 }.orZero8372()
    }

    private fun Double?.orZero8372(): Double = this ?: 0.0

    private fun calibrationScore8372(a: Assessment): Double = a.calibrationInput8372.takeIf { it.isFinite() }
        ?: calibratedRead8325(a.runnerLane, a.fused, 1.0)

    private fun provenance8372(a: Assessment) = CortexAssessmentProvenance8372(
        a.scoreVersion8372, a.fused.edgePct, a.fused.laneMean, a.fused.laneMeanAll8325,
        calibrationScore8372(a), a.calibratedEdge, a.atMs,
    )

    /**
     * Pure (V5.0.8366 §RANK_CALIBRATION): the calibrated (pre-offset) edge. A lane whose rank fit is calibrated reads the
     * isotonic expected return at its slope-free score ([calibratedRead8325] at slope 1, the same score the fit learned on);
     * otherwise the stored slope read stands (thin fit). This geometric map remains a legacy diagnostic.
     */
    internal fun calibratedRead8366(runner: Boolean, fused: CortexLedger7885.Fused, slope: Double, iso: CortexCalibration7901.IsoFit8366?): Double {
        if (iso != null && iso.calibrated) {
            val e = iso.expectedPct8366(calibratedRead8325(runner, fused, 1.0))
            if (e.isFinite()) return e
        }
        return calibratedRead8325(runner, fused, slope)
    }

    /**
     * Legacy projection for diagnostics: the former policy changed an uncalibrated prediction to NEUTRAL.
     * The current forecast bucket stays frozen independently of whether its outcomes have earned authority.
     */
    private fun uncalibratedNeutral8366(lane: String, fit: CortexCalibration7901.NetFit8372?, b: CortexScoreboard7885.Bucket): CortexScoreboard7885.Bucket {
        if (!uncalibratedNeutralDue8418(fit?.measured == true, fit?.rankable8418 == true, fit?.calibrated == true, b)) return b
        inc("UNCALIBRATED_NEUTRAL_8366_${lane}_${b.name}")
        return CortexScoreboard7885.Bucket.NEUTRAL
    }

    /** Pure (V5.0.8418): does an uncalibrated fit hold [b] at NEUTRAL? */
    internal fun uncalibratedNeutralDue8418(measured: Boolean, rankable: Boolean, calibrated: Boolean, b: CortexScoreboard7885.Bucket): Boolean =
        measured && rankable && !calibrated && b != CortexScoreboard7885.Bucket.NEUTRAL

    /** A prediction is a testable forecast, not permission to spend. Authority is earned separately on its outcomes. */
    internal fun forecastBucket8521(calibrated: Double): CortexScoreboard7885.Bucket =
        CortexScoreboard7885.bucketOf(calibrated, 0.0, false)

    /**
     * V5.0.8521 — freeze the bucket of the SAME net forecast that the panel and proof rank. 8418 rewrote uncalibrated or
     * inverted lanes to NEUTRAL before recording the prediction. That starved their STRONG/REFUSE recovery cohorts and
     * made a lane's current proof determine the labels used to prove it. The former projection is diagnostic only.
     * Every live overrule, size-up and refusal still checks its existing calibration, coverage and authority proof.
     */
    internal fun bucketNow8418(lane: String, runner: Boolean, calibrated: Double, runnerRate: Double, ev8324: Double,
                              fit: CortexCalibration7901.NetFit8372?): CortexScoreboard7885.Bucket {
        val forecast = forecastBucket8521(calibrated)
        val first = if (runner && ev8324.isFinite()) runnerBucketNow8324(lane, calibrated, ev8324)
            else CortexScoreboard7885.bucketOf(calibrated, runnerRate, runner)
        val legacyProjection = uncalibratedNeutral8366(lane, fit, rankConsistentBucket8325(lane, runner, first, calibrated))
        if (forecast != legacyProjection) inc("FORECAST_PRESERVED_FOR_LEARNING_8521_${lane}_${forecast.name}")
        return forecast
    }

    /**
     * Pure (V5.0.8325): the calibrated (pre-offset) edge an assessment is bucketed and ranked on. Runner lanes: the 7901 read
     * (their ordering and STRONG read the tail EV, [tailEvNow8324]). Scalp lanes: the regime-neutral read
     * ([CortexRunOdds8325.regimeNeutral8325]) when the lane's all-regime prior is known.
     */
    internal fun calibratedRead8325(runner: Boolean, fused: CortexLedger7885.Fused, slope: Double): Double {
        val s = if (slope.isFinite()) slope else 1.0
        if (runner || !fused.laneMeanAll8325.isFinite()) return fused.laneMean + s * (fused.edgePct - fused.laneMean)
        return CortexRunOdds8325.regimeNeutral8325(fused.edgePct, fused.laneMean, fused.laneMeanAll8325, s)
    }

    // ── V5.0.8324 §TAIL_EV — runner lanes are bucketed on p x E[run] + (1 - p) x E[non-run] (CortexTailEv8324) ──
    /** Lane -> its pond (graded hold-window objective, raw while plausible), refreshed with the executable offsets. Lock-free reads. */
    private val tailPonds8324 = ConcurrentHashMap<String, CortexTailEv8324.Pond8324>()
    private const val EV_WINDOW_8324 = 256
    /** Lane -> ring of recent decision-time tail EVs (the lane's own distribution the STRONG bar follows). */
    private val evWindows8324 = ConcurrentHashMap<String, DoubleArray>()
    private val evWindowAt8324 = ConcurrentHashMap<String, AtomicLong>()

    /** V5.0.8324 — [lane]'s tail pond (null until graded records exist): admission and the cheat sheets read the same pond. */
    fun tailPond8324(laneRaw: String): CortexTailEv8324.Pond8324? = tailPonds8324[canon(laneRaw)]

    private fun noteEv8324(lane: String, ev: Double) {
        if (!ev.isFinite()) return
        val w = evWindows8324.computeIfAbsent(lane) { DoubleArray(EV_WINDOW_8324) { Double.NaN } }
        val i = evWindowAt8324.computeIfAbsent(lane) { AtomicLong(0) }.getAndIncrement()
        w[(i % EV_WINDOW_8324).toInt()] = ev
    }

    private fun recentEvs8324(lane: String): List<Double> = evWindows8324[lane]?.filter { it.isFinite() }.orEmpty()

    /**
     * The coin's tail EV on its lane's pond (NaN without one). V5.0.8325 §RUN_ODDS — p(run) from the voters' bins on the
     * run / no-run outcome (CortexLedger7885.runOdds8325) when run-skilled seats read the coin; else the 8324 deviation read.
     */
    private fun tailEvNow8324(lane: String, fused: CortexLedger7885.Fused): Double = try {
        val pond = tailPonds8324[lane]
        CortexRunOdds8325.ev8325(pond, fused.pRun8325).takeIf { it.isFinite() }?.also { inc("TAIL_EV_RUN_ODDS_8325_$lane") }
            ?: CortexTailEv8324.ev8324(pond, fused.runnerRate, fused.laneRunnerRate8324)
    } catch (_: Throwable) { Double.NaN }

    /**
     * V5.0.8325 §BUCKET_IS_RANK — a scalp lane's STRONG must sit in the top fifth of its own recent calibrated reads (runner
     * lanes: the tail-EV STRONG bar already is the top fifth, CortexTailEv8324.strongBar8324); and a lane whose own recent
     * ordering is measured INVERTED (cached ranking, never computed here) buckets NEUTRAL. Lock-free.
     */
    private fun rankConsistentBucket8325(lane: String, runner: Boolean, b: CortexScoreboard7885.Bucket, calibrated: Double): CortexScoreboard7885.Bucket = try {
        var out = b
        if (!runner && calibrated.isFinite()) {
            val k = "$lane|CAL8325"
            if (out == CortexScoreboard7885.Bucket.STRONG && !CortexRunOdds8325.strongInTopFifth8325(calibrated, recentEvs8324(k))) out = CortexScoreboard7885.Bucket.NEUTRAL
            noteEv8324(k, calibrated)
        }
        val g = rankCache8325.peek()?.get(lane)
        out = CortexRunOdds8325.guardedBucket8325(out, g?.verdict, g?.rows ?: 0)
        if (out != b) inc("BUCKET_RANK_8325_${lane}_${b.name}_TO_${out.name}")
        out
    } catch (_: Throwable) { b }

    /** Legacy runner-bucket diagnostic: tail EV against the former lane STRONG bar. */
    private fun runnerBucketNow8324(lane: String, calibrated: Double, ev: Double): CortexScoreboard7885.Bucket = try {
        val pond = tailPonds8324[lane]
        val bar = CortexTailEv8324.strongBar8324(recentEvs8324(lane), pond?.mean ?: Double.NaN)
        noteEv8324(lane, ev)
        val b = CortexTailEv8324.runnerBucket8324(calibrated, ev, pond, bar)
        if (b != CortexScoreboard7885.bucketOf(calibrated, 0.0, true)) inc("TAIL_EV_REBUCKET_8324_${lane}_${b.name}")
        b
    } catch (_: Throwable) { CortexScoreboard7885.Bucket.NEUTRAL }

    /** V5.0.8325 — every lane's label pond (runner and scalp): the live admission's lane-label check reads it. Lock-free. */
    private val lanePonds8325 = ConcurrentHashMap<String, CortexTailEv8324.Pond8324>()
    fun lanePond8325(laneRaw: String): CortexTailEv8324.Pond8324? = lanePonds8325[canon(laneRaw)]
    private val pondCache8325 = CortexRank8325.TtlCache8325<Map<String, CortexTailEv8324.Pond8324>>(CortexRank8325.TTL_MS_8325)
    private val rankCache8325 = CortexRank8325.TtlCache8325<Map<String, CortexRank8325.LaneRank8325>>(CortexRank8325.TTL_MS_8325)

    /**
     * Rebuild every lane's pond from its graded records. V5.0.8325 §COPY_ON_READ — never call while holding the lock: the rows
     * are copied under it in one pass, the ponds computed outside it, at most every [CortexRank8325.TTL_MS_8325].
     */
    private fun refreshPonds8324(lanes: Collection<String>) {
        val want = lanes.toSet()
        pondCache8325.get(System.currentTimeMillis()) {
            val rows = synchronized(this) { gradeBook8144.pondRowsByLane8325() }
            val out = HashMap<String, CortexTailEv8324.Pond8324>()
            for ((lane, r) in rows) {
                if (lane !in want) continue
                CortexTailEv8324.pond8324(r.values, r.caps, witnessed = r.witnessed)?.let { out[lane] = it }
            }
            for (lane in want) {
                val pond = out[lane]
                if (pond == null) lanePonds8325.remove(lane) else lanePonds8325[lane] = pond
                if (isRunner(lane)) { if (pond == null) tailPonds8324.remove(lane) else tailPonds8324[lane] = pond }
            }
            out
        }
    }

    /** V5.0.8325 — every lane's ranking check, cached ([CortexRank8325.TTL_MS_8325]); rows copied under the lock, ranked outside. */
    private fun rankings8325(nowMs: Long = System.currentTimeMillis()): Map<String, CortexRank8325.LaneRank8325> =
        rankCache8325.get(nowMs) {
            val rows = synchronized(this) { gradeBook8144.rankRowsByLane8325(scoreVersion = CortexForwardEpoch8521.SCORE_VERSION) }
            rows.mapNotNull { (lane, r) -> CortexRank8325.rankLane8325(lane, r, isRunner(lane), tailPonds8324[lane]?.compact) }.associateBy { it.lane }
        } ?: emptyMap()

    /**
     * V5.0.8324 — does the Cortex's ranking order forward returns? Per lane with 10+ graded records: Spearman rank IC of the
     * decision-time fused edge (and of the tail EV where recorded) against the lane objective (runner lanes: hold-window
     * revision, raw, executable-net), the top / bottom quintile means, the Cortex buckets and AATE's own take / refuse counts.
     */
    private fun inversionLine8324(): String {
        // V5.0.8325 — cached; computed outside the lock (CortexRank8325). Never call while holding the lock.
        val parts = rankings8325().values.sortedBy { it.lane }.map { it.line }
        return "inversion8324[currentSourceTimeV2 score=executed_forecast ${parts.joinToString(" · ").ifBlank { "no lane with 10+ graded records" }}]"
    }

    // ── V5.0.8324 — how long an assessment waits for the Cortex lock (the capture pool queues behind it) ──
    private val assessWaitNanos8324 = AtomicLong(0)
    private val assessWaitN8324 = AtomicLong(0)
    private val assessWaitMaxNanos8324 = AtomicLong(0)

    private fun noteAssessWait8324(nanos: Long) {
        if (nanos < 0L) return
        assessWaitNanos8324.addAndGet(nanos); assessWaitN8324.incrementAndGet()
        LaneBrainVotes8366.noteWaitMs8366(nanos / 1_000_000L)  // V5.0.8366 — the lane-brain vote TTL covers the lock wait
        while (true) { val m = assessWaitMaxNanos8324.get(); if (nanos <= m || assessWaitMaxNanos8324.compareAndSet(m, nanos)) break }
    }

    private fun assessWaitLine8324(): String {
        val n = assessWaitN8324.get()
        return "snapshot8386[g=$snapshotGeneration8386 wait=${snapshotWaitMs8386}ms hold=${snapshotHoldMs8386}ms encode=${snapshotEncodeMs8386}ms db=${snapshotDbMs8386}ms parts8491=$snapshotParts8491 closeCommits8818{encoded=$closeCommitsEncoded8818 joined=$closeCommitsJoined8818 paced9031=$closeCommitsPaced9031 batches9031=$closeBatches9031/$closesInBatches9031}] wholeGraph9218[heapFloor=${heapFloorFrac9218()?.let { "%.0f%%".format(it * 100) } ?: "unread"} gap=${wholeGraphGapMs9218(0L, heapFloorFrac9218()) / 1000}s periodicHeld=$wholeGraphHeld9218] assessLockWait8324[mean=${if (n > 0) "%.1f".format(assessWaitNanos8324.get() / n / 1e6) else "-"}ms max=${"%.0f".format(assessWaitMaxNanos8324.get() / 1e6)}ms n=$n]"
    }

    // ── V5.0.8291 §CORE_VOTERS — the voters seated in a lane are never abstained by the read budget ──
    private const val CORE_REFRESH_MS_8291 = 30_000L
    private val coreCache8291 = ConcurrentHashMap<String, Pair<Long, BooleanArray>>()

    /** Index-aligned with CortexVoters7885.ALL: true where the voter holds authority in [lane] (fusion weighs it). */
    private fun coreVoters8291(lane: String, nowMs: Long): BooleanArray? = try {
        coreCache8291[lane]?.takeIf { nowMs - it.first in 0L until CORE_REFRESH_MS_8291 }?.second ?: run {
            val ids = CortexVoters7885.IDS
            val core = synchronized(this) { BooleanArray(ids.size) { i -> (ledger.seats["${ids[i]}|$lane"]?.authority() ?: 0.0) > 0.0 } }
            coreCache8291[lane] = nowMs to core
            core
        }
    } catch (_: Throwable) { null }

    // ── V5.0.8144 — memory: assessments and pending decisions are the heaviest resident Cortex rows ──
    // An Assessment carries ~400 voter slots (raws, ids, edges and the prediction snapshot): ~15-20 KB. The cache kept
    // up to 4,000 of them although each is read for 20-60 s (stale ones went only once the cache was full: ~70 MB at
    // steady state), and a pending decision whose 5-minute label can no longer arrive (ForwardReturnLabeler7731 keeps
    // an observation 70 min at most) stayed for 5 hours (up to 8,000 x ~18 KB). Neither was reached by any trim.
    private const val ASSESS_PRUNE_AT_8144 = 512
    /** The longest any reader trusts a cached assessment (cortexStake7893 and the legacy-shape read: 60 s). */
    private const val ASSESS_KEEP_MS_8144 = 60_000L
    /** Past this a pending decision cannot be graded: the labeler never holds an observation past 70 min. */
    const val DEAD_PENDING_MS_8144 = 90L * 60_000L
    const val ASSESSMENT_BASE_BYTES_8144 = 512L
    @Volatile private var lastAssessPruneMs8144 = 0L
    @Volatile private var lastDeadPrune8144 = 0L
    private val assessEvicted8144 = AtomicLong(0)
    private val deadPendingEvicted8144 = AtomicLong(0)

    /** Drop cached assessments no reader can use any more (at most every 5 s). */
    private fun pruneAssess8144(nowMs: Long) {
        if (nowMs - lastAssessPruneMs8144 < 5_000L) return
        lastAssessPruneMs8144 = nowMs
        val before = assessCache.size
        assessCache.entries.removeIf { nowMs - it.value.atMs > ASSESS_KEEP_MS_8144 }
        assessEvicted8144.addAndGet((before - assessCache.size).coerceAtLeast(0).toLong())
    }

    /** Drop pending decisions older than [DEAD_PENDING_MS_8144] (their label can no longer arrive; at most every 60 s). */
    private fun pruneDeadPending8144(nowMs: Long, force: Boolean = false) {
        if (!force && nowMs - lastDeadPrune8144 < 60_000L) return
        lastDeadPrune8144 = nowMs
        for ((id, p) in pairedPending8401.entries) if (nowMs - p.atMs > DEAD_PENDING_MS_8144) synchronized(this) {
            if (pairedPending8401.remove(id, p)) retainMissingOutcome8521(id, p)
        }
        synchronized(this) { evictSupersededNow8447(nowMs) }   // V5.0.8447 — same 90-minute reach as pending
        val before = pending.size
        for ((key, p) in pending.entries) if (nowMs - p.atMs > DEAD_PENDING_MS_8144) {
            synchronized(this) {
                if (pending.remove(key, p)) {
                    retainMissingOutcome8521("$key|${p.atMs}", p)
                    captureOwners8397.terminal(key, p.atMs)
                    deferredLabels8397.remove("$key|${p.atMs}")
                    p.context8372?.let { pendingCtx8144.remove(key, it) }
                }
            }
        }
        deadPendingEvicted8144.addAndGet((before - pending.size).coerceAtLeast(0).toLong())
    }

    /** Dropping an expired feature snapshot must not erase its missing outcome from the authority denominator. */
    private fun retainMissingOutcome8521(id: String, p: Pending) {
        val key = id.substringBeforeLast('|')
        if (gradeBook8144.decision(id) == null)
            gradeBook8144.addDecision(newDecision8144(id, key, p, p.context8372, verdict8144(key, p, p.context8372)))
        gradeBook8144.markLost(id)
    }

    /**
     * MemoryGuard7977 (registry trim): stale assessments and dead pending decisions go at any pressure; under HARD /
     * CRITICAL pressure every cached assessment older than the 20 s read window goes (each is rebuilt on demand).
     * Entry reads of open positions (entryReads) and live pending decisions are never touched.
     */
    fun trim8144(p: com.lifecyclebot.engine.RetentionPolicy8136.Pressure) {
        val now = System.currentTimeMillis()
        decisionSnapshots8522.trim(now)
        lastAssessPruneMs8144 = 0L
        pruneAssess8144(now)
        pruneDeadPending8144(now, force = true)
        if (p == com.lifecyclebot.engine.RetentionPolicy8136.Pressure.HARD || p == com.lifecyclebot.engine.RetentionPolicy8136.Pressure.CRITICAL) {
            val before = assessCache.size
            assessCache.entries.removeIf { now - it.value.atMs > ASSESS_TTL_MS }
            assessEvicted8144.addAndGet((before - assessCache.size).coerceAtLeast(0).toLong())
            capPendingUnderPressure8524(pendingCapFor8524(p))
        }
    }

    /** Pure (V5.0.8524): the pending-decision cap at [p] — HARD half of [MAX_PENDING]'s working band, CRITICAL a quarter. */
    fun pendingCapFor8524(p: com.lifecyclebot.engine.RetentionPolicy8136.Pressure): Int = when (p) {
        com.lifecyclebot.engine.RetentionPolicy8136.Pressure.CRITICAL -> PENDING_CAP_CRITICAL_8524
        com.lifecyclebot.engine.RetentionPolicy8136.Pressure.HARD -> PENDING_CAP_CRITICAL_8524 * 2
        else -> MAX_PENDING
    }

    /**
     * V5.0.8524 §HEAP — 8522: CORTEX_PENDING_8521 was the largest restored state (12.7 MB of JSON, ~20 KB a decision in
     * memory, 2,128 pending on a 512 MB heap at 100 %, hard trims recovering 0 MB). Under HARD / CRITICAL pressure the
     * pending book is capped: NON-selected decisions (refused / shadow reads, the bulk) go oldest first; a decision the
     * desk selected or executed is never dropped here. Each dropped decision is retained as a MISSING outcome in the grade
     * book (retainMissingOutcome8521) so the authority denominator stays honest — nothing is graded, nothing invented.
     */
    @Synchronized
    fun capPendingUnderPressure8524(cap: Int): Int {
        if (cap <= 0 || pending.size <= cap) return 0
        val victims = pending.entries.filter { it.value.selected8153.isBlank() }.sortedBy { it.value.atMs }.take(pending.size - cap)
        var n = 0
        for (e in victims) {
            val key = e.key; val pd = e.value
            // V5.0.8575 — freeze the prediction (the forward outbox's own packed checkpoint) before the live object goes.
            val packed8575 = try { ForwardCheckpoint8401.pack(synchronized(this) { pendingSnapshot8076(setOf("$key|${pd.atMs}")) }()) } catch (_: Throwable) { null }
            if (pending.remove(key, pd)) {
                if (packed8575 != null) spill8575("$key|${pd.atMs}", packed8575)
                else retainMissingOutcome8521("$key|${pd.atMs}", pd)
                captureOwners8397.terminal(key, pd.atMs)
                deferredLabels8397.remove("$key|${pd.atMs}")
                pd.context8372?.let { pendingCtx8144.remove(key, it) }
                n++
            }
        }
        if (n > 0) {
            pressureEvictedPending8524.addAndGet(n.toLong())
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelAdd("CORTEX_PENDING_PRESSURE_EVICTED_8524", n.toLong()) } catch (_: Throwable) {}
        }
        return n
    }
    private val pressureEvictedPending8524 = java.util.concurrent.atomic.AtomicLong(0L)

    // ── V5.0.8575 — a pressure-evicted prediction is kept frozen, not lost ──
    // CRITICAL heap evicted non-selected pending decisions (cap 1,200); when their forward outcome arrived the original was
    // gone (8562: FORWARD_ORIGINAL_UNAVAILABLE_8404=410 + checkpoint misses 231 — outcomes graded against nothing). Each
    // victim is packed into the forward outbox's own frozen checkpoint (gzip, a fraction of the live object) and served by
    // freezeForwardOutcome8404 when its outcome is staged. Bounded by characters; the oldest frozen copy goes first (counted).
    private val spillMap8575 = LinkedHashMap<String, String>()
    private var spillChars8575 = 0L
    const val SPILL_MAX_CHARS_8575 = 4_000_000L
    private val spilled8575 = java.util.concurrent.atomic.AtomicLong(0L)
    private val spillServed8575 = java.util.concurrent.atomic.AtomicLong(0L)
    private val spillDropped8575 = java.util.concurrent.atomic.AtomicLong(0L)

    /** Only the spill monitor is taken here (never the model lock), so it cannot invert freezeForwardOutcome8404's order. */
    private fun spill8575(id: String, packed: String) = synchronized(spillMap8575) {
        spillMap8575.remove(id)?.let { spillChars8575 -= it.length }
        spillMap8575[id] = packed; spillChars8575 += packed.length
        spilled8575.incrementAndGet()
        while (spillChars8575 > SPILL_MAX_CHARS_8575 && spillMap8575.isNotEmpty()) {
            val oldest = spillMap8575.entries.iterator().next()
            spillMap8575.remove(oldest.key); spillChars8575 -= oldest.value.length
            spillDropped8575.incrementAndGet()
        }
    }

    /** The frozen prediction of a pressure-evicted decision [id], handed out once (the outbox persists it), else null. */
    private fun takeSpilled8575(id: String): String? = synchronized(spillMap8575) {
        spillMap8575.remove(id)?.also { spillChars8575 -= it.length; spillServed8575.incrementAndGet() }
    }

    fun spillLine8575(): String = synchronized(spillMap8575) {
        "pressureSpill8575[held=${spillMap8575.size} chars=$spillChars8575 spilled=${spilled8575.get()} served=${spillServed8575.get()} dropped=${spillDropped8575.get()}]"
    }
    private const val PENDING_CAP_CRITICAL_8524 = 1_200

    fun assessCacheCount8144(): Int = assessCache.size

    /** V5.0.9121 — ScoreLedger9121: Cortex's latest calibrated edge for [mint] across its lanes, or null. */
    fun cachedEdge9121(mint: String, lane: String, atMs: Long): Double? =
        assessCache["$mint|${canon(lane)}"]?.takeIf { atMs - it.atMs in 0L..ASSESS_TTL_MS }
            ?.calibratedEdge?.takeIf { it.isFinite() }
    fun entryReadCount8144(): Int = entryReads.size
    fun gradedCount8144(): Int = synchronized(this) { graded8006.size }
    fun evicted8144(): Long = assessEvicted8144.get() + deadPendingEvicted8144.get() + pressureEvictedPending8524.get()

    /** Census: bytes of one assessment of the current voter width (raws, ids, edges, prediction: ~40 B a slot). */
    fun assessmentBytes8144(): Long = ASSESSMENT_BASE_BYTES_8144 + 40L * (try { CortexVoters7885.IDS.size + 120 } catch (_: Throwable) { 400 })

    /** Pure: the persisted pending snapshot carries only decisions a label can still reach. */
    fun persistablePending8144(atMs: Long, nowMs: Long): Boolean = nowMs - atMs <= DEAD_PENDING_MS_8144

    // ── V5.0.8169 — audit accessors and the voter-read leakage check ──

    /**
     * Were this decision's voters read after its forward label started? The labeler starts the label at the first mark
     * ForwardReturnLabeler7731.rebaseDelayMs8094(lane fill latency) after the decision; a later read graded features that
     * already contain part of the graded move (a lagged voter "predicts" the pump it watched). Recorded per capture.
     */
    private fun lateVoterRead8169(labelLane: String, decisionAtMs: Long, readAtMs: Long): Boolean {
        val delay = try {
            com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.rebaseDelayMs8094(
                try { com.lifecyclebot.engine.truth.EntryChase7961.laneLatencyMs8094(labelLane) } catch (_: Throwable) { 0L })
        } catch (_: Throwable) { 5_000L }
        val late = CortexAudit8169.voterReadLeaks8169(readAtMs, decisionAtMs, delay)
        CortexAudit8169.noteCapture(readAtMs - decisionAtMs, late)
        return late
    }

    // ── V5.0.8187 — assessment latency distribution (the 8186 mean of 1.8 s hid whether every read was slow) ──
    private val assessMsRing8187 = DoubleArray(256)
    private val assessMsN8187 = AtomicLong(0)

    private fun noteAssessMs8187(ms: Double) {
        if (!ms.isFinite()) return
        LaneBrainVotes8366.noteComputeMs8366(ms.toLong())  // V5.0.8366
        val i = (assessMsN8187.getAndIncrement() % assessMsRing8187.size).toInt()
        synchronized(assessMsRing8187) { assessMsRing8187[i] = ms }
    }

    /** Pure (V5.0.8187): the [q]-quantile of the first [n] values of [ring] (NaN with none). */
    fun quantile8187(ring: DoubleArray, n: Int, q: Double): Double {
        val m = n.coerceIn(0, ring.size)
        if (m == 0) return Double.NaN
        val v = ring.copyOf(m).sorted()
        return v[((m - 1) * q.coerceIn(0.0, 1.0)).toInt()]
    }

    /** V5.0.8187 — "assessMs8187[p50= p90= n=]" over the last 256 assessments. */
    fun assessLatencyLine8187(): String {
        val n = assessMsN8187.get().coerceAtMost(assessMsRing8187.size.toLong()).toInt()
        val ring = synchronized(assessMsRing8187) { assessMsRing8187.copyOf() }
        return "assessMs8187[p50=${"%.1f".format(quantile8187(ring, n, 0.5))} p90=${"%.1f".format(quantile8187(ring, n, 0.9))} n=${assessMsN8187.get()}]"
    }

    fun assessedCount8169(): Long = assessed.get()
    fun gradedCount8169(): Long = graded.get()
    fun avgAssessMs8169(): Double = assessed.get().let { n -> if (n > 0) assessNanos.get() / n / 1_000_000.0 else 0.0 }
    fun gradeBookSize8169(): Long = try { synchronized(this) { (gradeBook8144.size() + gradeBook8144.tradeCount()).toLong() } } catch (_: Throwable) { 0L }
    fun calibrationLine8169(): String = synchronized(this) { "slope=${calibration.line()}" }
    private fun counterSum8169(prefix: String): Long = counters.entries.filter { it.key.startsWith(prefix) }.sumOf { it.value.get() }
    /** V5.0.8441 — DiagnosisBrief8438 F LEARNING: [assessed, graded, pendingLabels, lostLabels] this process. */
    fun grading8441(): LongArray = longArrayOf(assessed.get(), graded.get(), pending.size.toLong(), counterSum8169("LABEL_LOST_"))
    fun hygieneLine8169(): String =
        "lateVoterRead=${counterSum8169("LABEL_HYGIENE_LATE_VOTER_READ_8169")} lateFirstPrice=${counterSum8169("LABEL_HYGIENE_LATE_FIRST_PRICE_8153")} " +
            "repeat=${counterSum8169("LABEL_HYGIENE_REPEAT")} unexec=${counterSum8169("LABEL_HYGIENE_UNEXECUTABLE")} seen[R/N/S]=" +
            "${counterSum8169("SEEN_REFUSE")}/${counterSum8169("SEEN_NEUTRAL")}/${counterSum8169("SEEN_STRONG")} " +
            "lost8187=${counterSum8169("LABEL_LOST_")} ${supersededLine8443()} restoredPastLabel8187=${counterSum8169("PENDING_RESTORE_PAST_LABEL_8187")} " +
            "clamped8187=${counterSum8169("LABEL_CLAMPED_AT_INGESTION_8187")} gradedPerHour8187=${"%.1f".format(gradedPerHour8187())} " +
            "unexecWhy8291=[${counters.entries.filter { it.key.startsWith("LABEL_UNEXEC_CLASS_8291_") }.sortedByDescending { it.value.get() }.take(6)
                .joinToString(",") { "${it.key.removePrefix("LABEL_UNEXEC_CLASS_8291_")}=${it.value.get()}" }.ifBlank { "-" }}]"
    fun gradeBookLine8169(): String =
        "decisions+trades=${gradeBookSize8169()} unboundFiled=${counterSum8169("REALIZED_UNBOUND_FILED_8153")} " +
            "replayedCloses=${counterSum8169("REALIZED_REPLAYED_8169")} olderThanBook=${counterSum8169("REALIZED_UNBOUND_OLDER_THAN_BOOK_8169")} " +
            "evictionPasses8187=${try { synchronized(this) { gradeBook8144.evicted8187 } } catch (_: Throwable) { 0L }}"
    private val loadedAtMs8169 = System.currentTimeMillis()

    // ── v1 §2.9 compute model (V5.0.7909): voters run off the decision path ──
    //
    // 5.0.7891: 1,073 assessments at 25.7 ms each, inline on the FDG thread. The
    // gate now only READS a fresh cached assessment; a miss schedules one on a
    // small bounded worker pool and the gate proceeds without a Cortex opinion
    // this cycle (the candidate is re-evaluated next cycle). Capture runs on the
    // pool too; its label still starts at the observation time.
    // V5.0.8318 — assessment workers 2 → 4 (core 2): with the queue bounded at 256 the two extra workers only start when
    // the queue is full; the voter time budget (CortexVoters7885.ASSESS_BUDGET_MS_8187) still bounds each assessment.
    private val pool: java.util.concurrent.ThreadPoolExecutor = java.util.concurrent.ThreadPoolExecutor(
        2, 4, 30L, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue(256),
        { r -> Thread(r, "cortex-7909").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } },
        // Speculative work cannot evict a trade open or a checkpoint. An
        // accepted prewarm displaced by more urgent work retires both claims.
        java.util.concurrent.RejectedExecutionHandler { r, ex ->
            if (ex.isShutdown || r is CortexPrewarm9645.Task)
                throw java.util.concurrent.RejectedExecutionException()
            val evicted = ex.queue.poll()
            if (evicted != null) {
                (evicted as? CortexPrewarm9645.Task)?.cancel?.invoke()
                inc("ASYNC_DROPPED")
            }
            if (!ex.queue.offer(r)) throw java.util.concurrent.RejectedExecutionException()
        },
    ).also { com.lifecyclebot.util.IdleThreads9728.release(it) }
    // V5.0.8171: decision-time Cortex captures no longer wait behind a queue
    // of slow native/voter assessments. 8169 measured mean capture lag 3.65 s
    // with 190 queued and 257 late reads. Two single-worker pools retain the
    // original maximum of two workers but reserve one exclusively for captures.
    // Bounded queue: if overwhelmed the oldest observation is discarded and
    // accounted for; we never relabel a late read as decision-time proof.
    // V5.0.8187 — the queue is admitted to by submitCaptureKeyed8187's own accounting (coalesced per mint|lane, bounded,
    // every refusal counted by reason), so the executor never evicts a queued decision: 8186 lost 86 captures to the
    // oldest-job poll. Its own last resort runs the job on the caller (the decision stays, immutable) and is counted.
    // V5.0.8318 — capture workers 1 → 2: 5.0.8314 measured capture meanLagMs 111,764 with the single worker behind a queue
    // of up to 416 cold captures. The queue hard cap (CAPTURE_QUEUE_HARD_8187, declared first: the executor's queue is sized
    // from it) and submitCaptureKeyed8187's per-key accounting still bound memory; a capture's label still starts at the
    // observation time, never at the run time.
    private const val CAPTURE_QUEUE_HARD_8187 = 416
    private val capturePool8171: java.util.concurrent.ThreadPoolExecutor = java.util.concurrent.ThreadPoolExecutor(
        3, 3, 30L, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue(CAPTURE_QUEUE_HARD_8187 + 32),   // V5.0.8399 — 2 → 3 workers
        { r -> Thread(r, "cortex-capture-8171").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } },
        java.util.concurrent.RejectedExecutionHandler { r, ex ->
            if (!ex.isShutdown) {
                inc("CAPTURE_QUEUE_DROP_8171_CALLER_RUNS_8187")
                try { r.run() } catch (_: Throwable) { inc("CAPTURE_REJECTED_8171") }
            }
        },
    ).also { com.lifecyclebot.util.IdleThreads9728.release(it) }

    // ── V5.0.8187 §ACCOUNTABLE_CAPTURE_QUEUE ──
    /** Non-admitted decisions queue up to this; an admitted decision (a trade's entry verdict) may use the headroom above. */
    private const val CAPTURE_QUEUE_SOFT_8187 = 320
    /** "mint|LANE" -> the newest decision's capture job not yet run (one queued runnable per key). */
    private val captureLatest8187 = ConcurrentHashMap<String, () -> Unit>()
    private val captureQueued8187 = java.util.concurrent.atomic.AtomicInteger(0)
    private val captureOwners8397 = CortexCaptureOwnership8397(this)

    /** A label can beat a queued immutable capture; retain it until that exact capture publishes. */
    private data class DeferredLabel8397(val mint: String, val lane: String, val atMs: Long,
        val net: Double, val gross: Double, val family: DoubleArray?, val flat: Boolean, val witness: Boolean,
        val proof: CortexOutcomeProof8395?)
    private val deferredLabels8397 = HashMap<String, DeferredLabel8397>() // guarded by the model lock, <= queued/running captures

    /** Pure (V5.0.8187): may a new key enter a capture queue already holding [queued] keys? */
    fun captureAdmits8187(queued: Int, admitted: Boolean): Boolean =
        queued < (if (admitted) CAPTURE_QUEUE_HARD_8187 else CAPTURE_QUEUE_SOFT_8187)

    /**
     * V5.0.8187 — one queued capture per (mint, lane). A newer decision for a key still queued REPLACES its job (the labeler
     * keeps one observation per key and an admit supersedes a refusal, so the label belongs to the newest decision; each job
     * carries its own frozen decision-time evidence). A new key on a full queue is the one refused (the newest, never a queued
     * decision), admitted decisions keep headroom, and every refusal is counted by reason.
     */
    private fun submitCaptureKeyed8187(ticket: CortexCaptureOwnership8397.Ticket, admitted: Boolean, job: () -> Unit) {
        val key = ticket.key
        val ownedJob8397 = {
            try { job() } finally {
                synchronized(this) {
                    if (captureOwners8397.abandon(ticket)) {
                        deferredLabels8397.remove("$key|${ticket.atMs}")
                        inc("CAPTURE_ENDED_WITHOUT_PUBLICATION_8397")
                    }
                }
            }
        }
        synchronized(this) {
            // Freeze/setup work can itself finish out of order before enqueue. An old enqueue must not replace the new job.
            if (!captureOwners8397.current(ticket)) { inc("CAPTURE_SUPERSEDED_BEFORE_QUEUE_8397"); return }
            if (captureLatest8187.put(key, ownedJob8397) != null) { inc("CAPTURE_COALESCED_SAME_KEY_8187"); return }
            if (!captureAdmits8187(captureQueued8187.get(), admitted)) {
                captureLatest8187.remove(key, ownedJob8397)
                // V5.0.8399 §NO_DECISION_LOSES_ITS_OUTCOME — a frozen decision whose capture cannot queue now waits in a
                // bounded overflow (one per key, admitted first) and drains as captures complete. 5.0.8398 dropped 135
                // admitted + 594 newest captures as terminal: each became a matured decision with no outcome, CORE/MOONSHOT
                // STRONG coverage fell to ~3%, and CortexAuthority8366 answered INCOMPLETE_OUTCOMES (authority 0) for every
                // lane — the learning was retained while the permission to use it was lost.
                overflowPut8399(key, ticket, admitted, ownedJob8397)
                return
            }
            captureQueued8187.incrementAndGet()
        }
        submitCapture8171 { try { captureLatest8187.remove(key)?.invoke() } finally { captureQueued8187.decrementAndGet(); drainOverflow8399() } }
    }

    // ── V5.0.8399 §NO_DECISION_LOSES_ITS_OUTCOME ──
    private class Overflow8399(val ticket: CortexCaptureOwnership8397.Ticket, val admitted: Boolean, val job: () -> Unit)
    private const val CAPTURE_OVERFLOW_MAX_8399 = 2_000
    /** "mint|LANE" -> the newest decision's capture waiting for queue room; insertion-ordered so the oldest drains first. */
    private val captureOverflow8399 = LinkedHashMap<String, Overflow8399>()   // guarded by the model lock
    private val overflowPeak8399 = java.util.concurrent.atomic.AtomicInteger(0)

    /** Model lock held. A newer decision for a key already waiting replaces it (the older ticket ends exactly as a drop did). */
    private fun overflowPut8399(key: String, ticket: CortexCaptureOwnership8397.Ticket, admitted: Boolean, job: () -> Unit) {
        captureOverflow8399.remove(key)?.let { old ->
            captureOwners8397.terminal(key, old.ticket.atMs)
            deferredLabels8397.remove("$key|${old.ticket.atMs}")
            inc("CAPTURE_OVERFLOW_SUPERSEDED_SAME_KEY_8399")
        }
        if (captureOverflow8399.size >= CAPTURE_OVERFLOW_MAX_8399) {
            // Evict the oldest NON-admitted waiter (an admitted decision is a trade's own verdict: it waits); if every
            // waiter is admitted, the oldest admitted one goes. Bounded memory, and the loss is counted by kind.
            val victimKey = captureOverflow8399.entries.firstOrNull { !it.value.admitted }?.key ?: captureOverflow8399.keys.first()
            captureOverflow8399.remove(victimKey)?.let { v ->
                captureOwners8397.terminal(victimKey, v.ticket.atMs)
                deferredLabels8397.remove("$victimKey|${v.ticket.atMs}")
                inc(if (v.admitted) "CAPTURE_OVERFLOW_EVICT_ADMITTED_8399" else "CAPTURE_OVERFLOW_EVICT_NEWEST_8399")
            }
        }
        captureOverflow8399[key] = Overflow8399(ticket, admitted, job)
        overflowPeak8399.updateAndGet { maxOf(it, captureOverflow8399.size) }
        inc(if (admitted) "CAPTURE_OVERFLOW_WAIT_ADMITTED_8399" else "CAPTURE_OVERFLOW_WAIT_NEWEST_8399")
    }

    /** After a capture completes: move waiting decisions into the queue while it admits them (admitted keys first). */
    private fun drainOverflow8399() {
        while (true) {
            var key: String? = null
            var o: Overflow8399? = null
            synchronized(this) {
                if (captureOverflow8399.isEmpty()) return
                val e = captureOverflow8399.entries.firstOrNull { it.value.admitted } ?: captureOverflow8399.entries.first()
                if (!captureAdmits8187(captureQueued8187.get(), e.value.admitted)) return
                key = e.key; o = e.value
                captureOverflow8399.remove(e.key)
                if (!captureOwners8397.current(o!!.ticket)) { inc("CAPTURE_OVERFLOW_SUPERSEDED_BEFORE_QUEUE_8399"); key = null; return@synchronized }
                if (captureLatest8187.put(e.key, o!!.job) != null) { inc("CAPTURE_COALESCED_SAME_KEY_8187"); key = null; return@synchronized }
                captureQueued8187.incrementAndGet()
            }
            val k = key ?: continue
            inc("CAPTURE_OVERFLOW_DRAINED_8399")
            submitCapture8171 { try { captureLatest8187.remove(k)?.invoke() } finally { captureQueued8187.decrementAndGet(); drainOverflow8399() } }
            return   // one drain per completed capture keeps the queue's own accounting the authority
        }
    }

    /** V5.0.8399 — report: decisions waiting for capture room and the high-water mark. */
    private fun captureOverflowStatsLocked8399(): String = "overflow8399=${captureOverflow8399.size} peak=${overflowPeak8399.get()}"

    private fun submitCapture8171(job: () -> Unit) {
        try {
            capturePool8171.execute { try { job() } catch (_: Throwable) { inc("CAPTURE_FAILED_8171") } }
            inc("ASYNC_CAPTURE")
        } catch (_: Throwable) { inc("CAPTURE_REJECTED_8171") }
    }

    private fun submit(tag: String, job: () -> Unit) {
        try {
            pool.execute { try { job() } catch (_: Throwable) {} }
            inc("ASYNC_$tag")
        } catch (_: Throwable) { inc("ASYNC_REJECTED") }
    }

    /** V5.0.7948 — CortexTiming7900: an inverted lane's STRONG read is not exempt from the dip wait. */
    fun laneInverted7948(laneRaw: String): Boolean =
        try { ensureLoaded(); synchronized(this) { invertedCurrent8372(canon(laneRaw)) } } catch (_: Throwable) { false }

    /**
     * V5.0.8418 §AN_INVERTED_SEAT_DOES_NOT_VOTE — may this lane's Cortex ORDERING (its STRONG / NEUTRAL / REFUSE bucket) vote
     * on a live entry? Only when the one walk-forward authority test (8366) grants the lane authority AND the lane is not
     * measured inverted (STRONG below NEUTRAL or REFUSE, 7948 / 8372). 5.0.8416: TREASURY STRONG n150 -14.3% vs REFUSE n107
     * +113.0% (INVERTED); CORE ic -0.12, SHITCOIN -0.14, CYCLIC -0.14, every lane auth 0. A failed read abstains (false).
     */
    fun orderingVotes8418(laneRaw: String): Boolean =
        try {
            ensureLoaded()
            synchronized(this) {
                val l = canon(laneRaw)
                authorityFraction8366(l) > 0.0 && !invertedCurrent8372(l)
            }
        } catch (_: Throwable) { false }

    /** For CortexInvariants7911. */
    fun queuedTasks(): Int = try { pool.queue.size + capturePool8171.queue.size } catch (_: Throwable) { 0 }
    fun pendingCount(): Int = pending.size + pairedPending8401.size + superseded8443.size

    /** The fresh cached assessment, or null after scheduling one (never computes inline). */
    private fun cachedOrSchedule(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis(),
                                 onMiss: ((String) -> Unit)? = null,
                                 opportunitySource8522: CortexOpportunityPolarity8522.Source? = null): Assessment? {
        fun miss(why: String): Assessment? { onMiss?.invoke(why); return null }
        if (ts.mint.isBlank() || laneRaw.isBlank()) return miss("MISSING_KEY")
        if (VOTER_GRAPH_RETIRED_8623) return miss("GRAPH_RETIRED")
        val lane = canon(laneRaw)
        val key = "${ts.mint}|$lane"
        assessCache[key]?.let {
            if (opportunitySource8522 == null) { if (nowMs - it.atMs in 0L..ASSESS_TTL_MS) return it }
            else if (CortexOpportunityPolarity8522.currentInput8522(opportunitySource8522, it, nowMs)) return it
        }
        if (!prewarmHeapAllows()) return miss("HEAP_HELD")
        // A duplicate cannot spend either quota. Roll back the exact grants on
        // failed preparation, source movement, a full queue or a displaced job.
        val attempt = prewarms.begin(key) ?: run {
            inc("ASYNC_ALREADY_SCHEDULED")
            return miss("ALREADY_QUEUED")
        }
        var handedOff = false
        try {
            val p = attempt.reservePrewarm8649()
            if (p != CortexSampleBudget8871.Claim.GRANTED) {
                if (p == CortexSampleBudget8871.Claim.WAIT) {
                    inc("CORTEX_PREWARM_QUOTA_8649")
                    return miss("PREWARM_QUOTA")
                }
                inc("CORTEX_PREWARM_CONTENTION_8649")
                return miss("PREWARM_CONTENTION")
            }
            val g = attempt.reserveSample8644()
            if (g != CortexSampleBudget8871.Claim.GRANTED) {
                if (g == CortexSampleBudget8871.Claim.WAIT) {
                    inc("CORTEX_SAMPLE_QUOTA_8644")
                    return miss("GRAPH_QUOTA")
                }
                inc("CORTEX_SAMPLE_CONTENTION_8644")
                return miss("GRAPH_CONTENTION")
            }
            val frozenPrewarm8649 = try { decisionSnapshots8522.capture(ts, nowMs) } catch (_: Throwable) {
                inc("PREWARM_SNAPSHOT_FAILED")
                return miss("SNAPSHOT_FAILED")
            }
            if (opportunitySource8522 != null &&
                operatorSource8522(frozenPrewarm8649, lane, accountMode8077(), opportunitySource8522.originalOpinions8522) != opportunitySource8522) {
                inc("PREWARM_SOURCE_CHANGED")
                return miss("SOURCE_CHANGED")
            }
            CortexVoters7885.stampLaneBrains8366(ts, nowMs)
            try {
                pool.execute(attempt.task {
                    try {
                        if (opportunitySource8522 == null)
                            assess(frozenPrewarm8649, laneRaw, nowMs, nowMs, sampleReserved8644 = true)
                        else assess(frozenPrewarm8649, laneRaw, nowMs, nowMs, opportunitySource8522, sampleReserved8644 = true)
                    } catch (_: Throwable) { inc("PREWARM_WORKER_FAILED") }
                })
                handedOff = true
            } catch (_: Throwable) {
                inc("ASYNC_REJECTED")
                return miss("QUEUE_REJECTED")
            }
            if (BOUNDED_VOTER_GRAPH_8644) {
                inc("CORTEX_PREWARM_GRANTED_8649")
                inc("CORTEX_SAMPLE_GRANTED_8644")
            }
            inc("ASYNC_ASSESS")
            return miss("QUEUED")
        } finally {
            if (!handedOff) attempt.cancel()
        }
    }

    private fun operatorSource8522(ts: TokenState, lane: String, mode: String,
                                   originalOpinions8522: Map<String, SpecialistBrainBridge7542.Opinion>? = null,
                                   atMs: Long = System.currentTimeMillis()): CortexOpportunityPolarity8522.Source? = try {
        val cached = ts.lastV3Score
        val confidence = ts.lastV3Confidence
        val verified = CortexCoinStack9287.v3(ts.mint, mode, atMs)?.takeIf {
            (it.state == "EXECUTE" || it.state == "WATCH") && it.score != null && it.score == cached &&
                (confidence == null || it.confidence?.toInt() == confidence)
        }
        val history = synchronized(ts.history) { Triple(ts.history.size, ts.history.lastOrNull()?.ts ?: 0L,
            ts.history.lastOrNull()?.priceUsd ?: Double.NaN) }
        CortexOpportunityPolarity8522.Source(ts.mint, lane, mode,
            com.lifecyclebot.engine.LaneExecutionCoordinator.candidateVersionFor(ts.mint),
            com.lifecyclebot.engine.truth.FeatureRevision8283.revision8283(ts.mint), ts.lastPriceUpdate, ts.lastPrice,
            ts.buyPressureObservedAtMs8084, ts.lastBuyPressurePct, ts.priceChangeObservedAtMs8084, ts.lastPriceChange5m,
            ts.hourChangeObservedAtMs8506, ts.lastPriceChange1h, history.first, history.second, history.third,
            cached, confidence, originalOpinions8522?.let { FrozenOpinions9645.freeze(it) },
            verified?.at ?: 0L, verified?.available ?: 0L)
    } catch (_: Throwable) { null }

    /** Cheap validation of a carried source at an entry door; never schedules, projects or grants authority. */
    fun operatorSourceCurrent8522(ts: TokenState, source: CortexOpportunityPolarity8522.Source,
                                  nowMs: Long = System.currentTimeMillis()): Boolean =
        source.priceAtMs > 0L && nowMs - source.priceAtMs in 0L..MARK_STALE_MS &&
            source == operatorSource8522(ts, source.lane, accountMode8077(), source.originalOpinions8522, nowMs)

    /** Nonblocking opportunity projection. It neither grants Cortex authority nor executes/adopts an entry. */
    fun operatorOpportunity8522(ts: TokenState, laneRaw: String, mode: String,
                                nowMs: Long = System.currentTimeMillis(),
                                originalOpinions8522: Map<String, SpecialistBrainBridge7542.Opinion>? = null): CortexOpportunityPolarity8522.Projection {
        val lane = canon(laneRaw)
        val currentMode = accountMode8077()
        val original = originalOpinions8522 ?: SpecialistBrainBridge7542.cachedSnapshot7650(ts.mint)?.originalOpinions8522
        fun unavailable() = CortexOpportunityPolarity8522.Source(ts.mint, lane, mode,
            0L, 0L, 0L, Double.NaN, 0L, Double.NaN, 0L, Double.NaN, 0L, Double.NaN, 0, 0L, Double.NaN, null, null)
        var captured: CortexOpportunityPolarity8522.Source? = null
        // V5.0.8539 — the operator's inverse opportunity is a Cortex lever too: LIVE only once the Cortex beats the main stack.
        var missing = "NO_CURRENT_ASSESSMENT"
        val assessment = when {
            mode != currentMode -> { missing = "MODE_MISMATCH"; null }
            !CortexOpportunityPolarity8522.appliesToLane8522(lane) -> { missing = "OUTSIDE_SOLANA_NATIVE_SCOPE"; null }
            else -> {
                if ((mode != "LIVE" || provenOverStack8539(lane))) {
                    // Only a schedulable assessment consumes this first observation. The
                    // second read below still validates every assessment against fresh state.
                    val source = operatorSource8522(ts, lane, mode, original, nowMs) ?: unavailable()
                    captured = source
                    try { cachedOrSchedule(ts, lane, nowMs, onMiss = { missing = it }, opportunitySource8522 = source) }
                    catch (_: Throwable) { missing = "SCHEDULE_ERROR"; null }
                } else { missing = "LIVE_STACK_UNPROVEN"; null }
            }
        }
        // A changed observation or account mode during the read cannot inherit the earlier projection.
        val latest = operatorSource8522(ts, lane, mode, original)
            ?: captured?.copy(priceAtMs = 0L, price = Double.NaN) ?: unavailable()
        val rankedEvidence8527 = if (assessment == null) null else rankCache8325.peekFresh8527(nowMs)?.get(lane)
        return CortexOpportunityPolarity8522.note8522(CortexOpportunityPolarity8522.project8522(latest, assessment,
            nowMs, accountMode8077(), rankedEvidence8527, missing))
    }

    private fun operatorDecision8522(mint: String, lane: String, token: TokenState? = null) = try {
        SpecialistBrainBridge7542.opportunityDecision8522(mint, canon(lane), token = token)
            ?.takeIf { it.action != com.lifecyclebot.engine.NativeOpportunityPolicy8522.Action.ABSTAIN }
    } catch (_: Throwable) { null }

    /**
     * 8196: the native brain identified a qualified lane BEFORE its FDG read.
     * Queue a Cortex voter assessment now, so the immutable decision-time
     * capture can reuse a warm prediction rather than opening an already-late
     * cold voter read. Strictly bounded by cachedOrSchedule's existing pool.
     */
    fun prewarmNative8196(ts: TokenState, lane: String): Boolean {
        if (VOTER_GRAPH_RETIRED_8623) return false
        try {
            if (ts.mint.isNotBlank() && lane.isNotBlank()) {
                var result = "UNKNOWN"
                val cached = cachedOrSchedule(ts, lane, onMiss = { result = it })
                inc(when {
                    cached != null -> "PREWARM_CACHE_HIT_8196"
                    result == "QUEUED" -> "PREWARM_QUEUED_8196"
                    result == "ALREADY_QUEUED" -> "PREWARM_ALREADY_QUEUED_8417"
                    else -> "PREWARM_$result"
                })
                return result == "QUEUED"
            }
        } catch (_: Throwable) { inc("PREWARM_FAILED_8196") }
        return false
    }

    /** Setup/freezing happens before queue handoff and can fail too; no unfinished owner may be stranded there. */
    private fun prepareCapture8397(ticket: CortexCaptureOwnership8397.Ticket, prepare: () -> Unit) {
        try {
            prepare()
        } catch (failure: Throwable) {
            synchronized(this) {
                if (captureOwners8397.abandon(ticket)) {
                    deferredLabels8397.remove("${ticket.key}|${ticket.atMs}")
                    inc("CAPTURE_PREPARATION_FAILED_8397")
                }
            }
            throw failure
        }
    }

    private val decisionSnapshots8522 = CortexDecisionSnapshot8522()

    /** ForwardReturnLabeler7731.observe: one graded decision opens here (1:1 with its observation). */
    fun capture(ts: TokenState, labelLane: String, admitted: Boolean, nowMs: Long = System.currentTimeMillis(), reason: String? = null, incumbent8506: Boolean? = null) {
        if (labelLane.startsWith("PLANWAIT_") || labelLane.startsWith("PLANADMIT_") ||
            com.lifecyclebot.engine.truth.ExpertSetups8692.setupCohort8692(labelLane)) return
        // V5.0.8649 — the 8647 label-time sample called the full voter graph inline
        // on the ForwardReturnLabeler / scanner decision thread (a regression of the
        // nonblocking Cortex contract). Reserve the same two-per-minute budget HERE,
        // freeze the decision inputs HERE, and run the costly read on the capture pool.
        // Late worker reads remain ineligible for authority via lateVoterRead8169;
        // never pretend the worker completed at the earlier decision timestamp.
        val key8644 = "${ts.mint}|${canon(labelLane)}"
        val hot8644 = if (BOUNDED_VOTER_GRAPH_8644)
            assessCache[key8644]?.takeIf { nowMs - it.atMs in 0L..ASSESS_TTL_MS } else null
        val coldSampleReserved8649 = BOUNDED_VOTER_GRAPH_8644 && hot8644 == null &&
            (reserveSample8644() || (admitted && reserveAdmitted8684()))   // V5.0.8684 — admitted decisions keep their own slot
        val unsampled8644 = BOUNDED_VOTER_GRAPH_8644 &&
            (if (hot8644 == null) !coldSampleReserved8649
             else !claimCapture8644(key8644, hot8644.atMs, nowMs))
        if (VOTER_GRAPH_RETIRED_8623 || unsampled8644) {
            // The playbook's decision-time setup tag and the labeler's frozen timing still belong to every decision.
            val snap = try { LanePlaybook7907.decisionSnapshot8084(ts, labelLane, nowMs) } catch (_: Throwable) { null }
            val sel = try { LanePlaybook7907.selectedSetup8094(ts, labelLane, nowMs) } catch (_: Throwable) { null }
            val timing = try { LanePlaybook7907.timingBandOf8094(ts) } catch (_: Throwable) { LanePlaybook7907.TIMING_UNKNOWN_8094 }
            try { LanePlaybook7907.capture(ts, labelLane, labelLane, nowMs, snap, sel, timing,
                independent8871 = playbookDecision8871(ts, labelLane, admitted, nowMs, reason)) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.freezeTiming8528(ts.mint, labelLane, nowMs, sel, timing) } catch (_: Throwable) {}
            if (unsampled8644) inc("CORTEX_PLAYBOOK_ONLY_UNSAMPLED_8644")
            return
        }
        val captureKey8397 = "${ts.mint}|${labelLane.trim().uppercase()}"
        val ticket8397 = synchronized(this) {
            captureOwners8397.claim(captureKey8397, nowMs, pending[captureKey8397]?.atMs ?: 0L)?.also {
                deferredLabels8397.keys.removeIf { id -> id.startsWith("$captureKey8397|") && id != "$captureKey8397|$nowMs" }
            }
        } ?: run { inc("CAPTURE_DUPLICATE_STALE_OR_FULL_8397"); return }
        prepareCapture8397(ticket8397) {
            CortexVoters7885.stampLaneBrains8366(ts, nowMs)  // V5.0.8366 — decision-time lane-brain votes for the capture read
            // V5.0.8084 — the setup classification is frozen NOW (decision time); the async job used to classify the
            // TokenState as it was whenever the queue reached it, crediting setups the decision never saw.
            val snap8084 = try { LanePlaybook7907.decisionSnapshot8084(ts, labelLane, nowMs) } catch (_: Throwable) { null }
            // V5.0.8153 — and the strategy the coin trades as (proven / valid alternative / classified), at the same instant.
            val sel8153 = try { LanePlaybook7907.selectedSetup8094(ts, labelLane, nowMs) } catch (_: Throwable) { null }
            // Playbook labels belong to the decision even when the 291-voter Cortex is not ready.
            // Freeze the tag and timing here; never classify the mutable TokenState minutes later.
            val timing8174 = try { LanePlaybook7907.timingBandOf8094(ts) } catch (_: Throwable) { LanePlaybook7907.TIMING_UNKNOWN_8094 }
            try { LanePlaybook7907.capture(ts, labelLane, labelLane, nowMs, snap8084, sel8153, timing8174) } catch (_: Throwable) {}
            com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.freezeTiming8528(ts.mint, labelLane, nowMs, sel8153, timing8174)
            val a8174 = assessCache["${ts.mint}|${canon(labelLane)}"]?.takeIf { nowMs - it.atMs in 0L..ASSESS_TTL_MS }
            if (a8174 == null) {
                // A voter read after the decision would predict a move it has already observed.
                inc("CAPTURE_VOTERS_NOT_READY_AT_DECISION_8174")
                // V5.0.8178 — 8174 dropped every cold decision (5.0.8175: 1081 dropped vs 19 captured, graded=0). The
                // voters are read now on the capture pool; captureNow audits that read against the label start, so a read
                // after the label opens is held out of authority (LABEL_HYGIENE_LATE_VOTER_READ_8169), never graded as proof.
                val ctxCold8178 = try { decisionCtx8144(ts, canon(labelLane), admitted, reason, incumbent8506) } catch (_: Throwable) { null }
                val sourceCold8178 = ts.source
                val decisionMode8196 = accountMode8077()
                // V5.0.8522 — detach the mutable chart/route/position inputs and preserve observation timestamps.
                // All native lanes in this same decision share the frozen input, allowing their lane-free voters to share work.
                val frozen8273 = decisionSnapshots8522.capture(ts, nowMs)
                inc("CAPTURE_COLD_FEATURES_FROZEN_8273")
                if (coldSampleReserved8649) inc("CORTEX_LABEL_SAMPLE_QUEUED_8649")
                submitCaptureKeyed8187(ticket8397, admitted) {
                    captureCold8178(frozen8273, labelLane, admitted, nowMs, reason, snap8084, sel8153,
                        ctxCold8178, sourceCold8178, decisionMode8196, ticket8397, coldSampleReserved8649)
                }
                return@prepareCapture8397
            }
            val ctx8174 = try { decisionCtx8144(ts, a8174.lane, admitted, reason, incumbent8506) } catch (_: Throwable) { null }
            // Timing requires the decision's price, before the asynchronous queue mutates its TokenState.
            try { CortexTiming7900.capture(ts, a8174, nowMs) } catch (_: Throwable) {}
            val source8174 = ts.source
            val decisionMode8196 = accountMode8077()
            submitCaptureKeyed8187(ticket8397, admitted) { captureNow(ts.mint, labelLane, admitted, nowMs, reason, snap8084, sel8153, a8174, ctx8174, source8174, decisionMode8196, ticket8397) }
        }
    }

    /** V5.0.8178 — a cold decision: one voter read on the capture pool (stamped with its own read time), then captureNow. */
    private fun captureCold8178(ts: TokenState, labelLane: String, admitted: Boolean, decisionAtMs: Long, reason: String?,
                                snap8084: LanePlaybook7907.Classification8084?, sel8153: String?,
                                ctx: DecisionCtx8144?, source: String, decisionMode8196: String, ticket8397: CortexCaptureOwnership8397.Ticket,
                                sampleReserved8649: Boolean = false) {
        if (!captureOwners8397.current(ticket8397)) { inc("CAPTURE_SUPERSEDED_BEFORE_READ_8397"); return }
        val a = assess(ts, labelLane, inputAtMs8522 = decisionAtMs, sampleReserved8644 = sampleReserved8649)
            ?: run { inc("CAPTURE_COLD_ASSESS_FAILED_8178"); return }
        if (sampleReserved8649 && !claimCapture8644("${ts.mint}|${canon(labelLane)}", a.atMs, decisionAtMs)) {
            inc("CORTEX_LABEL_SAMPLE_DUPLICATE_8649")
            return
        }
        if (sampleReserved8649) inc("CORTEX_LABEL_SAMPLE_WORKER_READ_8649")
        inc("CAPTURE_COLD_READ_8178")
        captureNow(ts.mint, labelLane, admitted, decisionAtMs, reason, snap8084, sel8153, a, ctx?.takeIf { a.lane == canon(labelLane) }, source, decisionMode8196, ticket8397)
        // Timing needs the decision's price: only a read that still preceded the label start opens a timing sample.
        val p = pending["${ts.mint}|${labelLane.trim().uppercase()}"]
        if (p != null && p.atMs == decisionAtMs && !p.lateRead8169) try { CortexTiming7900.capture(ts, a, decisionAtMs) } catch (_: Throwable) {}
    }

    private fun captureNow(mint: String, labelLane: String, admitted: Boolean, nowMs: Long, reason: String?,
                           snap8084: LanePlaybook7907.Classification8084?, sel8153: String?,
                           a: Assessment, frozenCtx8174: DecisionCtx8144?, frozenSource8174: String, decisionMode8196: String,
                           ticket8397: CortexCaptureOwnership8397.Ticket) {
        if (!captureOwners8397.current(ticket8397)) { inc("CAPTURE_SUPERSEDED_BEFORE_PUBLISH_8397"); return }
        // Decision-time immutable assessment. An asynchronous fresh read is NEVER evidence from an earlier decision.
        val late8169 = lateVoterRead8169(labelLane, nowMs, a.atMs)
        pruneDeadPending8144(nowMs)
        if (pending.size >= pendingCap8684()) pending.entries.removeIf { nowMs - it.value.atMs > PENDING_TTL_MS }
        if (pending.size >= pendingCap8684()) { inc("PENDING_FULL"); return }
        val veto = if (admitted || reason.isNullOrBlank()) null else vetoRuleOf(reason)
        val setup7961 = snap8084?.takeIf { it.lane == a.lane }?.consumerTag8087.orEmpty()
        // V5.0.8088 — a decision whose coin could not be classified (DATA_INCOMPLETE / MATCHES_UNRANKABLE /
        // CLASSIFIER_ERROR) carries no setup prior and opens no joint cell; the scoreboard counts how many
        // decisions ran blind so the UI shows evidence quality beside the NO_TRIGGER cohort, not pooled into it.
        if (snap8084?.tag in LanePlaybook7907.UNCLASSIFIED_8087) inc("SETUP_UNCLASSIFIED_NO_PRIOR_8087_${snap8084?.outcome?.name}")
        // V5.0.8094 — multi-strategy grading: every setup the coin fired (an unclassified coin's too) is graded in its own
        // lane x bucket x setup cell, not only the one consumer tag.
        val fired8094 = snap8084?.takeIf { it.lane == a.lane }?.matched.orEmpty()
            .filter { it.isNotBlank() && it != setup7961 && it != LanePlaybook7907.NO_TRIGGER }.distinct().take(8)
        val captureKey8372 = "$mint|${labelLane.trim().uppercase()}"
        val captured8372 = Pending(a, admitted, nowMs, veto, frozenSource8174, setup7961, fired8094).also {
            it.selected8153 = sel8153.orEmpty()
            it.lateRead8169 = late8169
            it.decisionMode8196 = decisionMode8196
            it.decisionReason8196 = reason
            it.context8372 = frozenCtx8174
        }
        val published8397 = captureOwners8397.publish(ticket8397) {
            // The owner check and both maps commit together. A prior episode is explicitly unresolved, never relabelled.
            pending[captureKey8372]?.takeIf { it.atMs != nowMs }?.let { old ->
                // superseded by V5.0.8443 — the prior episode waits for its own label (keepSuperseded8443); it is marked
                // lost only if that label never comes (evicted, or onLabelLost8187), never relabelled with the new one.
                keepSuperseded8443(captureKey8372, old, nowMs)
                inc("CAPTURE_PREVIOUS_EPISODE_SUPERSEDED_8397")
            }
            pending[captureKey8372] = captured8372
            if (frozenCtx8174 != null) pendingCtx8144[captureKey8372] = frozenCtx8174 else pendingCtx8144.remove(captureKey8372)
            val shadowId = "$mint|${a.lane}|${a.atMs}"
            val labelId = "$captureKey8372|$nowMs"
            if (!late8169 && outcomeBook8372.bind(shadowId, labelId, gradeBook8144.decision(labelId)?.executablePct?.isFinite() == true)) {
                // Preserve the exact original prediction, setup and original decision-context mode for its later exit.
                if (outcomeBook8372.shadowPlan(shadowId).action != CortexOutcomeBook8372.Action.OBSERVE_ONLY) {
                    // The label belongs to nowMs; a cached assessment/shadow may have started earlier.
                    // Keep this decision's frozen target rather than inheriting the simulator's clock.
                    shadowPending8372[shadowId] = captured8372
                    if (frozenCtx8174 != null) shadowCtx8372[shadowId] = frozenCtx8174
                }
                inc("SHADOW_LABEL_BOUND_8372")
            }
            if (com.lifecyclebot.engine.NativeDecisionEnrollment8372.executionAdmission(admitted, reason) && !late8169)
                noteEntryRead(mint, decisionMode8196 == "PAPER", a, nowMs)
            else if (admitted) inc("ENTRY_READ_LATE_NOT_BOUND_8187")
        }
        if (!published8397) { inc("CAPTURE_SUPERSEDED_BEFORE_PUBLISH_8397"); return }
        try { sweepLost8144(nowMs) } catch (_: Throwable) {}
        // Timing was already captured at decision time, never recomputed behind the queue.
        inc(if (a.bucket == CortexScoreboard7885.Bucket.REFUSE) "SEEN_REFUSE" else if (a.bucket == CortexScoreboard7885.Bucket.STRONG) "SEEN_STRONG" else "SEEN_NEUTRAL")
        synchronized(this) { deferredLabels8397.remove("$captureKey8372|$nowMs") }?.let { label ->
            onLabel(label.mint, label.lane, 60, label.net, label.gross, label.family,
                label.flat, label.witness, label.atMs, label.proof)
        }
        persistPendingMaybe(nowMs)
        try { LanePlaybook7907.persistPendingMaybe(nowMs) } catch (_: Throwable) {}
    }

    // ── V5.0.7920: pending decisions survive a restart ──
    //
    // Labels mature 60 min (240 for runner lanes) after the decision, and every
    // install or restart dropped the in-memory pending set, so a book restarted
    // more often than hourly graded nothing. The newest [PENDING_PERSIST_MAX]
    // pending decisions (finite votes only, sparse) are saved every 2 minutes
    // and restored on load; edges are rebuilt from voter ids.
    private const val PENDING_PERSIST_KEY = CortexForwardEpoch8521.PENDING
    // V5.0.8498 — 5.0.8497 held 1,242 pending against this 1,000 cap, so each restart dropped the oldest open decisions
    // (SHADOW_UNAVAILABLE_8372_EXPIRED_ON_RESTORE=1734) and their labels came back ORIGINAL_UNAVAILABLE (1,158 thrown away).
    // The per-voter numbers are now written at 6 significant digits (compactNumber8498), which roughly halves a row, so
    // covering every live pending decision costs less than the old 1,000.
    // V5.0.8597 §HEAP — was 2_000. At ~6.7K chars/decision the persisted CORTEX_PENDING_8521 reached ~12.8M chars, and
    // ForwardCheckpoint8401.unpack OOM'd rebuilding that string on a pressured 512MB heap (the largest restored state).
    // 800 keeps the blob near a third of that; selected/executed rows are persisted on top of the cap (see pendingSnapshot8076).
    private const val PENDING_PERSIST_MAX = 128
    private const val PENDING_PERSIST_EVERY_MS = 120_000L
    @Volatile private var lastPendingPersistMs = 0L

    private fun fin0(v: Double): Double = if (v.isFinite()) kotlin.math.round(v * 1e4) / 1e4 else 0.0

    private fun persistPendingMaybe(nowMs: Long) {
        // V5.0.7930 — restore before the first save, or the save erases what was pending.
        ensureLoaded()
        if (!loaded) return
        if (nowMs - lastPendingPersistMs < PENDING_PERSIST_EVERY_MS) return
        lastPendingPersistMs = nowMs
        persist()
    }

    /** Caller holds the Cortex lock: the traces and books must describe the same checkpoint. */
    private fun detachAssessment8386(a: Assessment, edgeCopies9045: CortexSnapshotArrays9045? = null, graded: Boolean = false): Assessment = Assessment(a.lane, a.runnerLane, a.raws.copyOf(), a.ids.toList(),
        a.edges.map { edgeCopies9045?.copyOf(it) ?: it.copyOf() }, a.regime, a.fused.copy(top = a.fused.top.toList()), a.calibratedEdge, a.bucket,
        a.unknownFeatures, a.staleMark, a.atMs,
        // Only the graded trace's frozen predictions are serialized on a revision.
        if (graded) null else a.prediction8076?.let { CortexLedger7885.PredictionSnapshot8076(it.preds.copyOf(), it.pWins.copyOf(), it.base, it.baseWin) },
        a.tailEv8324, a.scoreVersion8372, a.calibrationInput8372, a.inputAtMs8522, a.opportunitySource8522, a.captureMode9865)

    private fun detachPending8386(p: Pending, edgeCopies9045: CortexSnapshotArrays9045? = null, graded: Boolean = false): Pending = Pending(detachAssessment8386(p.a, edgeCopies9045, graded), p.legacyAdmitted, p.atMs,
        p.vetoRule, p.source, p.setup7961, p.fired8094.toList()).also {
        it.selected8153 = p.selected8153; it.lateRead8169 = p.lateRead8169; it.decisionMode8196 = p.decisionMode8196
        it.decisionReason8196 = p.decisionReason8196; it.context8372 = p.context8372 // immutable strings and booleans
        it.outcomeKind8394 = p.outcomeKind8394; it.outcomeDueAtMs8394 = p.outcomeDueAtMs8394
    }

    private fun detachGraded8386(g: Graded8006, edgeCopies9045: CortexSnapshotArrays9045? = null): Graded8006 = Graded8006(detachPending8386(g.p, edgeCopies9045, graded = true),
        CortexLedger7885.GradeTrace8006(g.trace.preds.copyOf(), g.trace.pWins.copyOf(), g.trace.base, g.trace.baseWin,
            g.trace.scales?.copyOf(), g.trace.scoreAt?.copyOf(), g.trace.shadowNet8404), g.net, g.gross, g.atMs,
        g.bookScales?.copyOf(), g.auxScales?.copyOf(), g.calStamp8322).also {
        it.witnessed8324 = g.witnessed8324; it.jointTrace8372 = g.jointTrace8372.toList()
    }

    /** Caller holds the monitor only while detaching state, not while encoding. */
    private fun pendingSnapshot8076(): () -> String = pendingSnapshot8076(null)

    private fun pendingSnapshot8076(episodes8401: Set<String>?): () -> String = pendingSnapshot8076(episodes8401, null)

    /**
     * A voter's frozen edges are written only when they differ from its table edges: the restore already reads the table
     * when the entry is null, and ~400 voters x 5 edges on every pending / graded row was most of CORTEX_PENDING (~41 MB).
     */
    /** Snapshot-local lookup: cross-voter edges otherwise allocate a new array for every saved row. */
    private fun edgeReference8513(id: String, cache: MutableMap<String, DoubleArray?>?): DoubleArray? {
        if (cache == null) return CortexVoters7885.edgesFor(id)
        if (cache.containsKey(id)) return cache[id]
        return CortexVoters7885.edgesFor(id).also { cache[id] = it }
    }

    private fun storedEdges(id: String, e: DoubleArray?, cache: MutableMap<String, DoubleArray?>? = null): Any =
        if (e != null && edgeReference8513(id, cache)?.contentEquals(e) == true) org.json.JSONObject.NULL else jsonNumbers(e)

    private fun pendingSnapshot8076(episodes8401: Set<String>?, generation8403: Long?): () -> String =
        pendingSnapshot8076(episodes8401, generation8403, null)

    /**
     * V5.0.9729 — with [into9729] the full checkpoint leaves the heap row by row and the encoder answers "" (the text is
     * [into9729]'s); without it a one-episode companion is a plain String as before.
     */
    private fun pendingSnapshot8076(episodes8401: Set<String>?, generation8403: Long?,
                                    into9729: com.lifecyclebot.engine.truth.NativeText9729?): () -> String {
        val now8144 = System.currentTimeMillis()
        // The memo lives only while this generation is detached. The returned
        // encoder retains detached rows, never this map or its live-array keys.
        val edgeCopies9045 = CortexSnapshotArrays9045()
        // V5.0.8597 §HEAP — cap the persisted pending blob (it OOM'd unpack), but never drop a decision the desk selected
        // or executed: persist ALL persistable selected rows, then fill with the most-recent non-selected up to the cap.
        val ordinary = if (episodes8401 == null) {
            val persistable8597 = pending.entries.filter { persistablePending8144(it.value.atMs, now8144) }
            val selected8597 = persistable8597.filter { it.value.selected8153.isNotBlank() }
            val fill8597 = persistable8597.asSequence().filter { it.value.selected8153.isBlank() }
                .sortedByDescending { it.value.atMs }.take((PENDING_PERSIST_MAX - selected8597.size).coerceAtLeast(0)).toList()
            (selected8597 + fill8597).sortedByDescending { it.value.atMs }
        } else emptyList()
        val forwardRows8401 = episodes8401?.mapNotNull { id ->
            val key = id.substringBeforeLast('|')
            val at = id.substringAfterLast('|').toLongOrNull()
            val p = pending[key]?.takeIf { it.atMs == at } ?: pairedPending8401[id] ?: superseded8443[id] ?: graded8006[id]?.p
            p?.let { Triple(key, it, false) }
        }.orEmpty()
        // V5.0.8447 — superseded episodes (8443) are saved as paired rows: a restart restores each one beside the newer
        // decision (pairedPending8401) or as the lane's pending when no newer one survived, and its own label still finds it.
        val pairedIds8417 = if (episodes8401 == null) pairedPending8401.keys.toSet() + superseded8443.keys
            else episodes8401.filterTo(HashSet()) { it in pairedPending8401.keys || it in superseded8443.keys }
        val awaitingHour8417 = if (episodes8401 == null) (pairedPending8401.entries + superseded8443.entries)
            .filter { persistablePending8144(it.value.atMs, now8144) }
            .map { Triple(it.key.substringBeforeLast('|'), it.value, false) } else emptyList()
        val rows8372 = (ordinary.map { Triple(it.key, it.value, false) } + awaitingHour8417 + forwardRows8401 +
            (if (episodes8401 == null) shadowPending8372.entries.map { Triple(it.key, it.value, true) } else emptyList()))
            .distinctBy { "${it.first}|${it.second.atMs}|${it.third}" }
            // V5.0.8513: multiple delivery-owner maps can hold the same episode.
            // Select its existing first-wins identity before cloning the voter graph under the monitor.
            .map { Triple(it.first, detachPending8386(it.second, edgeCopies9045), it.third) }
        val gradedRows = if (episodes8401 == null) graded8006.entries.sortedByDescending { it.value.atMs }.take(GRADED_PERSIST_MAX_8013)
            .map { it.key to detachGraded8386(it.value, edgeCopies9045) }
            else emptyList() // A companion preserves predictions, never imports gradients without their atomic ledger checkpoint.
        val missing8401 = if (episodes8401 == null) emptySet() else
            episodes8401 - rows8372.map { "${it.first}|${it.second.atMs}" }.toSet() - gradedRows.map { it.first }.toSet()
        val bounds = if (episodes8401 == null) positionReads8076.snapshot().map { it.copy(read = detachAssessment8386(it.read, edgeCopies9045)) } else emptyList()
        val sealRows8395 = if (episodes8401 == null) entrySeals8395.snapshot() else emptyList()
        val outcomes = if (episodes8401 == null) outcomeBook8372.detached8386() else null
        val archive = if (episodes8401 == null) traceArchive8372.detached8386(now8144) else null
        if (generation8403 != null) snapshotEdgeCopies9045 = "${edgeCopies9045.copied}/${edgeCopies9045.reused}"
        return {
            val dict = LinkedHashMap<String, Int>()
            val edgeCache8513 = HashMap<String, DoubleArray?>()
            // Write the pending rows in the final builder. Dictionary keys are read by name on restore.
            val vectors9497 = PendingVectors9497()
            val arr = into9729?.buffer() ?: StringBuilder((rows8372.size.coerceAtMost(512) * 2048) + 128)
            arr.append("{\"p\":[")
            var firstPending9497 = true
            rows8372.forEach { (k, p, shadow8372) ->
                val a = p.a
                val ctx8196 = p.context8372?.let { c ->
                    org.json.JSONObject().put("timing", c.timing).put("cost", c.costBand)
                        .put("cohort", c.cohort).put("latency", c.latencyMeasured)
                        .put("executable", c.executable).put("native8506", c.incumbent8506)
                } ?: org.json.JSONObject.NULL
                if (!firstPending9497) arr.append(',')
                firstPending9497 = false
                val metadata9497 = section8418("p",
                    org.json.JSONObject().put("k", k).put("l", a.lane).put("r", a.runnerLane).put("g", a.regime)
                        .put("b", a.bucket.ordinal).put("e", jsonNumber(a.fused.edgePct)).put("m", jsonNumber(a.fused.laneMean))
                        .put("ce", jsonNumber(a.calibratedEdge)).put("adm", p.legacyAdmitted).put("at", p.atMs)
                        .put("v", p.vetoRule.orEmpty()).put("s", p.source).put("su", p.setup7961).put("ep", PERSIST_KEY)
                        .put("base8076", jsonNumber(a.prediction8076?.base)).put("bw8076", jsonNumber(a.prediction8076?.baseWin))
                        .put("lr8169", p.lateRead8169)
                        .put("mode8196", p.decisionMode8196)
                        .put("outcomeKind8394", p.outcomeKind8394).put("outcomeDueAtMs8394", p.outcomeDueAtMs8394)
                        .put("reason8196", p.decisionReason8196.orEmpty())
                        .put("selected8196", p.selected8153)
                        .put("fired8196", org.json.JSONArray(p.fired8094))
                        .put("ctx8196", ctx8196).put("shadow8372", shadow8372)
                        .put("paired8417", "$k|${p.atMs}" in pairedIds8417)
                        .put("aat8372", a.atMs).put("sv8372", a.scoreVersion8372)
                        .put("staleMark8404", a.staleMark)
                        .put("provenance8372", provenance8372(a).encode()).toString())
                arr.append(section8418("p", vectors9497.encode(metadata9497, dict, a.ids, a.raws,
                    a.prediction8076?.preds, a.prediction8076?.pWins, a.edges) { edgeReference8513(it, edgeCache8513) }))
                into9729?.drain()
            }
            // V5.0.8013 — graded decisions held for progressive revision ride along (newest decisions first),
            // so a 5 h / 24 h / later re-grade still reaches the voters after an app restart.
            // V5.0.9729 — written straight after the pending rows; the dictionary both use follows them (members are read by name).
            arr.append("],\"g8013\":[")
            var firstGraded9729 = true
            gradedRows.forEach { (k, g) ->
                if (!firstGraded9729) arr.append(',')
                firstGraded9729 = false
                val a = g.p.a
                val header = section8418("gradedMetadata9498", gradedMetadata9498(k, g).toString())
                val revision = PendingVectors9497.Revision(g.trace.scales, g.trace.scoreAt)
                arr.append(section8418("g8013", vectors9497.encode(header, dict, a.ids, a.raws,
                    g.trace.preds, g.trace.pWins, a.edges, revision) { edgeReference8513(it, edgeCache8513) }))
                into9729?.drain()
            }
            arr.apply {
                append("],\"dict\":").append(org.json.JSONArray(dict.keys.toList()))
                append(",\"forwardEpoch8521\":").append(CortexForwardEpoch8521.EPOCH)
                // Exact bound and sealed reads can be thousands of graph rows. Write each
                // to the same native destination as p/g8013; never assemble two large
                // Java builders and then copy them into the final buffer.
                append(",\"bound8076\":")
                into9729?.drain()
                CortexSnapshotArray9866.append(this, bounds, { into9729?.drain() }) { b ->
                    section8418("bound8076", encodeEntryRead8076(b.read).put("pid", b.positionId)
                        .put("mint", b.mint).put("mode", b.mode).toString())
                }
                append(",\"seal8395\":")
                CortexSnapshotArray9866.append(this, sealRows8395, { into9729?.drain() }) { (rk, e, v) ->
                    val o = e.read?.let { encodeEntryRead8076(it) } ?: org.json.JSONObject()
                    section8418("seal8395", o.put("rk", rk).put("v", v).put("sat", e.sealedAtMs).toString())
                }
                // V5.0.8418 §PENDING_SECTIONS_VALIDATED — every spliced section is a complete JSON value before it is committed:
                // Android's JSONObject.toString() returns null on failure, which spliced as "null" and silently committed a blob
                // without its outcomes / cold archive beside a matching model generation (9aeeaf044 dropped the check).
                append(",\"outcomes8372\":").append(if (outcomes == null) "null" else section8418("outcomes8372", outcomes.encode().toString()))
                into9729?.drain()
                append(",\"cold8372\":").append(if (archive == null) "null" else section8418("cold8372", archive.snapshot(now8144).toString()))
                into9729?.drain()
                append(",\"unpaired8401\":").append(org.json.JSONArray(missing8401.toList()))
                generation8403?.let { append(",\"snapshotGeneration8386\":").append(it) }
                append('}')
            }
            if (into9729 == null) arr.toString() else { into9729.close(); "" }
        }
    }

    /**
     * Pure (V5.0.8418): [raw] is one complete JSON object or array (balanced outside strings, nothing after it); else the
     * checkpoint THROWS, so it is not committed and the prior generation stays (never a partial blob).
     */
    internal fun section8418(name: String, raw: String?): String {
        if (!completeJson8418(raw)) throw IllegalStateException("CORTEX_PENDING_SECTION_INVALID_8418:$name")
        return raw!!
    }

    internal fun completeJson8418(raw: String?): Boolean {
        if (raw.isNullOrEmpty()) return false
        val open = raw[0]
        if (open != '{' && open != '[') return false
        var depth = 0; var inStr = false; var esc = false
        for (i in raw.indices) {
            val c = raw[i]
            if (inStr) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false; continue }
            when (c) {
                '"' -> inStr = true
                '{', '[' -> depth++
                '}', ']' -> { depth--; if (depth < 0) return false; if (depth == 0 && i != raw.length - 1) return false }
            }
        }
        return depth == 0 && !inStr
    }

    private val pairedPending8401 = java.util.concurrent.ConcurrentHashMap<String, Pending>()

    /** The labeler stores this exact episode subset in the same transaction as its observations. */
    fun checkpointForward8401(episodes: Set<String>): String {
        ensureLoaded()
        check(loaded) { "Cortex not restored; retain prior paired checkpoint" }
        val encode = synchronized(this) { pendingSnapshot8076(episodes) }
        return ForwardCheckpoint8401.pack(encode())
    }

    fun restoreForward8401(raw: String): Boolean {
        if (VOTER_GRAPH_RETIRED_8623) return true  // V5.0.8623 — the companion checkpoint holds voter-graph predictions only
        // Old unbounded companion checkpoints may exceed 26 MB; never inflate those in the
        // new bounded shadow epoch. Such decisions had already lost their predictive grade.
        if (BOUNDED_VOTER_GRAPH_8644 && raw.length > 1_500_000) {
            inc("CORTEX_LEGACY_COMPANION_RETIRED_8644")
            return true
        }
        ensureLoaded()
        if (!loaded) return false
        val unpacked = ForwardCheckpoint8401.unpack(raw)
        val sec = PendingStreamJson9659.scanTopLevel(unpacked, CortexForwardEpoch8521.FIELD)
        if (sec != null) {
            if (sec.epoch != CortexForwardEpoch8521.EPOCH) {
                inc("FORWARD_CHECKPOINT_ARCHIVED_EPOCH_8521")
                return true // Retire the old companion checkpoint; it cannot seed the corrected forward model.
            }
            synchronized(this) { restorePending(unpacked, System.currentTimeMillis(), paired8401 = true) }
            if (sec.unpairedStart >= 0) {
                var missingCount = 0L
                PendingStreamJson9659.forEachArrayElement(unpacked, sec.unpairedStart, sec.unpairedEnd) { _, _ -> missingCount++ }
                if (missingCount > 0L) counters.computeIfAbsent("FORWARD_CHECKPOINT_ORIGINAL_UNAVAILABLE_8401") { AtomicLong(0) }.addAndGet(missingCount)
            }
            return true
        }
        val parsed = org.json.JSONObject(unpacked)
        if (!CortexForwardEpoch8521.current(parsed)) {
            inc("FORWARD_CHECKPOINT_ARCHIVED_EPOCH_8521")
            return true // Retire the old companion checkpoint; it cannot seed the corrected forward model.
        }
        synchronized(this) { restorePending(unpacked, System.currentTimeMillis(), paired8401 = true) }
        val missing = parsed.optJSONArray("unpaired8401")
        if (missing != null && missing.length() > 0) counters.computeIfAbsent("FORWARD_CHECKPOINT_ORIGINAL_UNAVAILABLE_8401") { AtomicLong(0) }.addAndGet(missing.length().toLong())
        return true
    }

    /** Exact sparse prediction/weight provenance, shared by hot checkpoints and the bounded compressed archive. */
    private fun encodeGraded8372(key: String, g: Graded8006, dict: MutableMap<String, Int>): org.json.JSONObject =
        encodeGradedCached8513(key, g, dict, null)

    /** V5.0.8513 — same codec; the snapshot passes one edge cache so cross-voter edges are not rebuilt per row. */
    private fun encodeGradedCached8513(key: String, g: Graded8006, dict: MutableMap<String, Int>, edgeCache8513: MutableMap<String, DoubleArray?>?): org.json.JSONObject {
        val a = g.p.a
        val ids = org.json.JSONArray(); val xs = org.json.JSONArray(); val pr = org.json.JSONArray(); val pw = org.json.JSONArray()
        val rs = org.json.JSONArray(); val sc = org.json.JSONArray(); val ee = org.json.JSONArray()
        for (i in a.ids.indices) {
            val raw = a.raws.getOrNull(i) ?: continue
            if (!raw.isFinite()) continue
            ids.put(dict.getOrPut(a.ids[i]) { dict.size }); xs.put(jsonNumber(raw)); ee.put(storedEdges(a.ids[i], a.edges.getOrNull(i), edgeCache8513))
            pr.put(jsonNumber(g.trace.preds.getOrNull(i))); pw.put(jsonNumber(g.trace.pWins.getOrNull(i)))
            sc.put(g.trace.scoreAt?.getOrNull(i) ?: -1)
            repeat(4) { rs.put(jsonNumber(g.trace.scales?.getOrNull(i * 4 + it))) }
        }
        repeat(3) { rs.put(jsonNumber(g.trace.scales?.getOrNull(a.ids.size * 4 + it))) }
        return gradedMetadata9498(key, g)
            .put("i", ids).put("x", xs).put("ee8372", ee).put("pr", pr).put("pw", pw)
            .put("rs", rs).put("sc", sc)
    }

    private fun gradedMetadata9498(key: String, g: Graded8006): org.json.JSONObject {
        val a = g.p.a
        return org.json.JSONObject().put("k", key).put("l", a.lane).put("g", a.regime).put("b", a.bucket.ordinal)
            .put("adm", g.p.legacyAdmitted).put("at", g.atMs).put("v", g.p.vetoRule.orEmpty()).put("su", g.p.setup7961)
            .put("outcomeKind8394", g.p.outcomeKind8394).put("outcomeDueAtMs8394", g.p.outcomeDueAtMs8394)
            .put("s", g.p.source).put("mode8372", g.p.decisionMode8196).put("reason8372", g.p.decisionReason8196.orEmpty())
            .put("selected8372", g.p.selected8153).put("fired8372", org.json.JSONArray(g.p.fired8094))
            .put("base", jsonNumber(g.trace.base)).put("bw", jsonNumber(g.trace.baseWin)).put("n", jsonNumber(g.net)).put("gr", jsonNumber(g.gross))
            .put("r", a.runnerLane).put("e", jsonNumber(a.fused.edgePct)).put("m", jsonNumber(a.fused.laneMean))
            .put("ce8372", jsonNumber(a.calibratedEdge)).put("sv8372", a.scoreVersion8372).put("aat8372", a.atMs)
            .put("provenance8372", provenance8372(a).encode())
            .put("cal", jsonNumber(g.calStamp8322)).put("w", g.witnessed8324).put("shadowNet8404", g.trace.shadowNet8404)
            .put("jointTrace8372", org.json.JSONArray().also { rows -> g.jointTrace8372.forEach { c ->
                rows.put(org.json.JSONArray().put(c.key).put(c.generation).put(jsonNumber(c.scale)))
            } })
            .put("bs", jsonNumbers(g.bookScales)).put("aux", jsonNumbers(g.auxScales))
    }

    private fun jsonNumber(value: Double?): Any = value?.takeIf { it.isFinite() } ?: org.json.JSONObject.NULL

    /**
     * V5.0.8498 — a per-voter feature / prediction / bin edge at 6 significant digits (relative error <= 5e-7, far inside
     * any voter bin or calibration step). Only OPEN (pending) decisions' per-voter arrays use it; counts, sums and ledger books keep full
     * precision. The decoder is unchanged (it reads any JSON number).
     */
    internal fun compactNumber8498(value: Double?): Any {
        val v = value?.takeIf { it.isFinite() } ?: return org.json.JSONObject.NULL
        return PendingVectors9497.compact(v)
    }
    private fun jsonNumbers(values: DoubleArray?): org.json.JSONArray = org.json.JSONArray().also { a ->
        values?.forEach { a.put(jsonNumber(it)) }
    }
    private fun readNumbers(o: org.json.JSONObject, key: String): DoubleArray? = o.optJSONArray(key)?.let { a ->
        if (a.length() == 0) null else DoubleArray(a.length()) { a.optDouble(it, Double.NaN) }
    }

    /** Caller holds the lock (ensureLoaded). */
    private fun restorePending(raw: String?, nowMs: Long) = restorePending(raw, nowMs, false)

    private val MAX_PENDING_RAW_CHARS_9651 = 32 * 1024 * 1024

    private fun restorePending(raw: String?, nowMs: Long, paired8401: Boolean) {
        if (raw == null || raw.isEmpty()) return
        if (raw.length > MAX_PENDING_RAW_CHARS_9651) {
            inc("PENDING_RESTORE_TOO_LARGE_9651")
            return
        }
        // V5.0.9659 — zero-DOM top-level scan: never build a 32 MB JSONObject DOM tree on the 512 MB heap.
        val sec = PendingStreamJson9659.scanTopLevel(raw, CortexForwardEpoch8521.FIELD)
        if (sec != null) {
            if (sec.epoch != CortexForwardEpoch8521.EPOCH) { inc("PENDING_ARCHIVED_EPOCH_8521"); return }
            if (sec.dictStart < 0 || sec.pStart < 0) return
            val jd = try { org.json.JSONArray(raw.substring(sec.dictStart, sec.dictEnd)) } catch (_: OutOfMemoryError) {
                inc("CORTEX_RESTORE_PENDING_OOM_9651"); return
            }
            val dict = ArrayList<String>(jd.length()).also { list -> for (i in 0 until jd.length()) list.add(jd.optString(i)) }
            val buckets = CortexScoreboard7885.Bucket.values()
            PendingStreamJson9659.forEachArrayElement(raw, sec.pStart, sec.pEnd) { s, e ->
                val o = try { org.json.JSONObject(raw.substring(s, e)) } catch (_: Throwable) { return@forEachArrayElement }
                restorePendingEntry9659(o, dict, buckets, nowMs, paired8401)
            }
            if (sec.outcomesStart >= 0) try {
                outcomeBook8372.decode(org.json.JSONObject(raw.substring(sec.outcomesStart, sec.outcomesEnd)))
            } catch (_: OutOfMemoryError) { inc("CORTEX_RESTORE_PENDING_OOM_9651") }
            if (sec.coldStart >= 0) try {
                traceArchive8372.restore(org.json.JSONObject(raw.substring(sec.coldStart, sec.coldEnd)), nowMs)
            } catch (_: OutOfMemoryError) { inc("CORTEX_RESTORE_PENDING_OOM_9651") }
            if (sec.g8013Start >= 0) {
                PendingStreamJson9659.forEachArrayElement(raw, sec.g8013Start, sec.g8013End) { s, e ->
                    val o = try { org.json.JSONObject(raw.substring(s, e)) } catch (_: Throwable) { return@forEachArrayElement }
                    restoreGradedEntry9659(o, dict, nowMs)
                }
            }
            if (sec.sealStart >= 0) {
                PendingStreamJson9659.forEachArrayElement(raw, sec.sealStart, sec.sealEnd) { s, e ->
                    val o = try { org.json.JSONObject(raw.substring(s, e)) } catch (_: Throwable) { return@forEachArrayElement }
                    val rk = o.optString("rk"); val v = o.optLong("v"); val sat = o.optLong("sat")
                    if (rk.isBlank() || v <= 0L || nowMs - sat > SEAL_MAX_AGE_MS_8395) return@forEachArrayElement
                    entrySeals8395.restore(rk, v, if (o.has("ids")) decodeEntryRead8076(o) else null, sat)
                }
            }
            if (sec.boundStart >= 0) {
                PendingStreamJson9659.forEachArrayElement(raw, sec.boundStart, sec.boundEnd) { s, e ->
                    val o = try { org.json.JSONObject(raw.substring(s, e)) } catch (_: Throwable) { return@forEachArrayElement }
                    val a = decodeEntryRead8076(o) ?: return@forEachArrayElement
                    positionReads8076.bind(o.optString("pid"), o.optString("mint"), o.optString("mode"), a)
                }
            }
            return
        }
        val root = try {
            org.json.JSONObject(raw)
        } catch (_: OutOfMemoryError) {
            inc("CORTEX_RESTORE_PENDING_OOM_9651")
            return
        }
        if (!CortexForwardEpoch8521.current(root)) { inc("PENDING_ARCHIVED_EPOCH_8521"); return }
        val jd = root.optJSONArray("dict") ?: return
        val dict = List(jd.length()) { jd.optString(it) }
        val arr = root.optJSONArray("p") ?: return
        val buckets = CortexScoreboard7885.Bucket.values()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            restorePendingEntry9659(o, dict, buckets, nowMs, paired8401)
        }
        root.optJSONObject("outcomes8372")?.let { outcomeBook8372.decode(it) }
        root.optJSONObject("cold8372")?.let { traceArchive8372.restore(it, nowMs) }
        restoreGraded8013(root, dict, nowMs)
        root.optJSONArray("seal8395")?.let { sealArr ->
            for (i in 0 until sealArr.length()) {
                val o = sealArr.optJSONObject(i) ?: continue
                val rk = o.optString("rk"); val v = o.optLong("v"); val sat = o.optLong("sat")
                if (rk.isBlank() || v <= 0L || nowMs - sat > SEAL_MAX_AGE_MS_8395) continue
                entrySeals8395.restore(rk, v, if (o.has("ids")) decodeEntryRead8076(o) else null, sat)
            }
        }
        root.optJSONArray("bound8076")?.let { bound ->
            for (i in 0 until bound.length()) {
                val o = bound.optJSONObject(i) ?: continue
                val a = decodeEntryRead8076(o) ?: continue
                positionReads8076.bind(o.optString("pid"), o.optString("mint"), o.optString("mode"), a)
            }
        }
    }

    private fun restorePendingEntry9659(
        o: org.json.JSONObject, dict: List<String>, buckets: Array<CortexScoreboard7885.Bucket>,
        nowMs: Long, paired8401: Boolean,
    ) {
        val k = o.optString("k")
        val at = o.optLong("at")
        val shadow8372 = o.optBoolean("shadow8372", false)
        val pairedEntry8417 = paired8401 || o.optBoolean("paired8417", false)
        if (k.isBlank() || (if (shadow8372) shadowPending8372.containsKey(k)
            else if (pairedEntry8417) pending[k]?.atMs == at || pairedPending8401.containsKey("$k|$at") else pending.containsKey(k)) ||
            nowMs - at > (if (shadow8372) GRADED_KEEP_MS_8013 else PENDING_TTL_MS) || at > nowMs) return
        // V5.0.8187 — a decision past the labeler's reach (it keeps an observation 70 min at most) cannot be graded: it is
        // not restored as "pending" (5.0.8175 counted 626 restored, 608 of them pruned unlabelled within a minute).
        if (!shadow8372 && !persistablePending8144(at, nowMs)) { inc("PENDING_RESTORE_PAST_LABEL_8187"); return }
        // V5.0.7948 — a decision's bucket was assigned by the ledger of its build. One
        // saved before the 7947 label epoch was bucketed on 60/240-minute, spike-blind
        // grades and would be filed into books graded on the 5-minute read.
        if (o.optString("ep") != PERSIST_KEY) { inc("PENDING_EPOCH_DROPPED_7948"); return }
        val ji = o.optJSONArray("i") ?: return
        val jx = o.optJSONArray("x") ?: return
        val jp = o.optJSONArray("pr8076"); val jw = o.optJSONArray("pw8076")
        val eeArr = o.optJSONArray("ee8372")
        val maxLen = minOf(ji.length(), jx.length())
        val ids = ArrayList<String>(maxLen)
        val edges = ArrayList<DoubleArray>(maxLen)
        val tmpRaws = DoubleArray(maxLen)
        val tmpPreds = DoubleArray(maxLen)
        val tmpWins = DoubleArray(maxLen)
        var kept = 0
        for (j in 0 until maxLen) {
            val id = dict.getOrNull(ji.optInt(j, -1)) ?: continue
            val frozenEdges = eeArr?.optJSONArray(j)
            val e = frozenEdges?.let { DoubleArray(it.length()) { n -> it.optDouble(n) } } ?: CortexVoters7885.edgesFor(id) ?: continue
            ids.add(id); edges.add(e)
            tmpRaws[kept] = jx.optDouble(j)
            tmpPreds[kept] = jp?.optDouble(j, Double.NaN) ?: Double.NaN
            tmpWins[kept] = jw?.optDouble(j, Double.NaN) ?: Double.NaN
            kept++
        }
        val rawsArr = if (kept == maxLen) tmpRaws else tmpRaws.copyOf(kept)
        val predsArr = if (kept == maxLen) tmpPreds else tmpPreds.copyOf(kept)
        val winsArr = if (kept == maxLen) tmpWins else tmpWins.copyOf(kept)
        val b = buckets.getOrNull(o.optInt("b", 1)) ?: CortexScoreboard7885.Bucket.NEUTRAL
        val pv8372 = CortexAssessmentProvenance8372.decode(o.optJSONObject("provenance8372"))
        val fused = CortexLedger7885.Fused(pv8372?.rawEdge ?: o.optDouble("e", 0.0), 0.0, pv8372?.laneMean ?: o.optDouble("m", 0.0), 0.0, 0.0, 0.0, 0.0, emptyList(), laneMeanAll8325 = pv8372?.laneMeanAll ?: Double.NaN)
        val a = Assessment(o.optString("l"), o.optBoolean("r", false), rawsArr, ids, edges, o.optString("g"),
            fused, o.optDouble("ce", 0.0), b, 0, o.optBoolean("staleMark8404", false), o.optLong("aat8372", at),
            CortexLedger7885.PredictionSnapshot8076(predsArr, winsArr,
                o.optDouble("base8076", Double.NaN), o.optDouble("bw8076", Double.NaN)), scoreVersion8372 = pv8372?.scoreVersion ?: o.optInt("sv8372", 0),
                calibrationInput8372 = pv8372?.calibrationInput ?: Double.NaN)
        val fired8196 = o.optJSONArray("fired8196")?.let { arr8196 ->
            val list = ArrayList<String>(arr8196.length())
            for (fi in 0 until arr8196.length()) {
                val s = arr8196.optString(fi)
                if (s.isNotBlank()) list.add(s)
            }
            list
        } ?: emptyList()
        val restored8372 = Pending(a, o.optBoolean("adm"), at, o.optString("v").ifBlank { null }, o.optString("s"), o.optString("su"), fired8196).also {
            it.lateRead8169 = o.optBoolean("lr8169", false)
            it.decisionMode8196 = o.optString("mode8196", "UNKNOWN").takeIf { m -> m == "LIVE" || m == "PAPER" } ?: "UNKNOWN"
            it.decisionReason8196 = o.optString("reason8196").ifBlank { null }
            it.selected8153 = o.optString("selected8196")
            it.outcomeKind8394 = o.optString("outcomeKind8394", "FORWARD")
            it.outcomeDueAtMs8394 = o.optLong("outcomeDueAtMs8394", at + 5 * 60_000L)
        }
        if (a.scoreVersion8372 != CortexForwardEpoch8521.SCORE_VERSION ||
            !CortexForwardEpoch8521.frozenTarget(restored8372.outcomeKind8394) ||
            restored8372.outcomeDueAtMs8394 != at + CortexForwardEpoch8521.targetHorizon(restored8372.outcomeKind8394)) {
            inc("PENDING_FROZEN_TARGET_INVALID_8521"); return
        }
        if (shadow8372) shadowPending8372[k] = restored8372
        else if (pairedEntry8417 && pending.containsKey(k)) pairedPending8401["$k|$at"] = restored8372
        else pending[k] = restored8372
        o.optJSONObject("ctx8196")?.let { c ->
            val ctx = DecisionCtx8144(c.optString("timing"), c.optString("cost"), c.optString("cohort"), c.optBoolean("latency"), c.optBoolean("executable"), c.opt("native8506") as? Boolean)
            restored8372.context8372 = ctx
            if (shadow8372) shadowCtx8372[k] = ctx else if (pending[k] === restored8372) pendingCtx8144[k] = ctx
        }
        if (pending[k]?.decisionMode8196 == "UNKNOWN") inc("PENDING_RESTORED_UNVERIFIED_MODE_8196")
        inc("PENDING_RESTORED")
    }

    /** V5.0.8013 — graded decisions still on the progressive schedule, back after a restart. */
    private fun restoreGraded8013(root: org.json.JSONObject, dict: List<String>, nowMs: Long) {
        val garr = root.optJSONArray("g8013") ?: return
        for (i in 0 until garr.length()) {
            val o = garr.optJSONObject(i) ?: continue
            restoreGradedEntry9659(o, dict, nowMs)
        }
    }

    private fun restoreGradedEntry9659(o: org.json.JSONObject, dict: List<String>, nowMs: Long) {
        val (id, g) = decodeGraded8372(o, dict, nowMs) ?: return
        if (g.p.a.scoreVersion8372 != CortexForwardEpoch8521.SCORE_VERSION) {
            inc("GRADED_TRACE_ARCHIVED_EPOCH_8521"); return
        }
        if (graded8006.containsKey(id)) return
        graded8006[id] = g
        inc("GRADED_RESTORED_8013")
    }

    private fun decodeGraded8372(o: org.json.JSONObject, dict: List<String>, nowMs: Long): Pair<String, Graded8006>? {
        val key = o.optString("k"); val at = o.optLong("at")
        if (key.isBlank() || at <= 0L || nowMs - at !in 0L..GRADED_KEEP_MS_8013) return null
        val rs = o.optJSONArray("rs"); val sc = o.optJSONArray("sc")
        val ji = o.optJSONArray("i") ?: return null; val jx = o.optJSONArray("x") ?: return null
        val jp = o.optJSONArray("pr") ?: return null; val jw = o.optJSONArray("pw") ?: return null
        val eeArr = o.optJSONArray("ee8372")
        val maxLen = minOf(ji.length(), jx.length(), jp.length(), jw.length())
        val ids = ArrayList<String>(maxLen); val edges = ArrayList<DoubleArray>(maxLen)
        val tmpRaws = DoubleArray(maxLen); val tmpPreds = DoubleArray(maxLen); val tmpPws = DoubleArray(maxLen)
        val tmpCounts = if (sc != null) IntArray(maxLen) else null
        val tmpScales = if (rs != null) DoubleArray(maxLen * 4 + 3) { Double.NaN } else null
        var kept = 0
        for (j in 0 until maxLen) {
            val id = dict.getOrNull(ji.optInt(j, -1)) ?: continue
            val frozenEdges = eeArr?.optJSONArray(j)
            val e = frozenEdges?.let { DoubleArray(it.length()) { n -> it.optDouble(n) } } ?: CortexVoters7885.edgesFor(id) ?: continue
            ids.add(id); edges.add(e)
            tmpRaws[kept] = jx.optDouble(j)
            tmpPreds[kept] = jp.optDouble(j)
            tmpPws[kept] = jw.optDouble(j)
            if (tmpCounts != null) tmpCounts[kept] = sc!!.optInt(j, -1)
            if (tmpScales != null) {
                val base = kept * 4
                val srcBase = j * 4
                for (si in 0 until 4) tmpScales[base + si] = rs!!.optDouble(srcBase + si, Double.NaN)
            }
            kept++
        }
        val rawsArr = if (kept == maxLen) tmpRaws else tmpRaws.copyOf(kept)
        val predsArr = if (kept == maxLen) tmpPreds else tmpPreds.copyOf(kept)
        val pwsArr = if (kept == maxLen) tmpPws else tmpPws.copyOf(kept)
        val countsArr = tmpCounts?.let { if (kept == maxLen) it else it.copyOf(kept) }
        val scalesArr = tmpScales?.let { arr ->
            val tailBase = ji.length() * 4
            val out = if (kept == maxLen) arr else arr.copyOf(kept * 4 + 3)
            for (ti in 0 until 3) out[kept * 4 + ti] = rs!!.optDouble(tailBase + ti, Double.NaN)
            out
        }
        val b = CortexScoreboard7885.Bucket.values().getOrNull(o.optInt("b", 1)) ?: CortexScoreboard7885.Bucket.NEUTRAL
        val pv8372 = CortexAssessmentProvenance8372.decode(o.optJSONObject("provenance8372"))
        val fused = CortexLedger7885.Fused(pv8372?.rawEdge ?: o.optDouble("e", 0.0), 0.0, pv8372?.laneMean ?: o.optDouble("m", 0.0), 0.0, 0.0, 0.0, 0.0, emptyList(), laneMeanAll8325 = pv8372?.laneMeanAll ?: Double.NaN)
        val a = Assessment(o.optString("l"), o.optBoolean("r", false), rawsArr, ids, edges, o.optString("g"),
            fused, pv8372?.calibratedEdge ?: o.optDouble("ce8372", 0.0), b, 0, false, o.optLong("aat8372", at), scoreVersion8372 = pv8372?.scoreVersion ?: o.optInt("sv8372", 0),
            calibrationInput8372 = pv8372?.calibrationInput ?: Double.NaN)
        val fired = o.optJSONArray("fired8372")?.let { f ->
            val list = ArrayList<String>(f.length())
            for (fi in 0 until f.length()) { val s = f.optString(fi); if (s.isNotBlank()) list.add(s) }
            list
        }.orEmpty()
        val p = Pending(a, o.optBoolean("adm"), at, o.optString("v").ifBlank { null }, o.optString("s"), o.optString("su"), fired).also {
            it.decisionMode8196 = o.optString("mode8372", "UNKNOWN")
            it.decisionReason8196 = o.optString("reason8372").ifBlank { null }
            it.selected8153 = o.optString("selected8372")
            it.outcomeKind8394 = o.optString("outcomeKind8394", "FORWARD")
            it.outcomeDueAtMs8394 = o.optLong("outcomeDueAtMs8394", at + 5 * 60_000L)
        }
        val trace = CortexLedger7885.GradeTrace8006(predsArr, pwsArr, o.optDouble("base", 0.0), o.optDouble("bw", 0.5),
            scalesArr, countsArr, o.optBoolean("shadowNet8404", false))
        val id = if (key.endsWith("|$at")) key else "$key|$at"
        return id to Graded8006(p, trace, o.optDouble("n", Double.NaN), o.optDouble("gr", Double.NaN), at,
            readNumbers(o, "bs"), readNumbers(o, "aux"), o.optDouble("cal", Double.NaN)).also {
            it.witnessed8324 = o.optBoolean("w", false)
            it.jointTrace8372 = o.optJSONArray("jointTrace8372")?.let { rows ->
                (0 until rows.length()).mapNotNull { index ->
                    val row = rows.optJSONArray(index) ?: return@mapNotNull null
                    val key8372 = row.optString(0); val generation = row.optLong(1); val scale = row.optDouble(2, Double.NaN)
                    if (key8372.isBlank() || generation <= 0L || !scale.isFinite()) null else JointContribution8372(key8372, generation, scale)
                }
            }.orEmpty()
        }
    }

    /**
     * V5.0.8187 — ForwardReturnLabeler7731: the 5-minute label of (mint, labelLane) will never come (no mark inside its window,
     * or the observation was dropped as a basis error). The decision is filed unresolved in its cohort NOW and leaves the
     * pending set (it used to linger unlabelled until the 90-minute prune, invisible to every counter).
     */
    fun onLabelLost8187(mint: String, labelLane: String, reason: String, decisionAtMs8371: Long = 0L) {
        ensureLoaded()
        val key = "$mint|${labelLane.trim().uppercase()}"
        if (decisionAtMs8371 > 0L) synchronized(this) {
            captureOwners8397.terminal(key, decisionAtMs8371)
            deferredLabels8397.remove("$key|$decisionAtMs8371")
        }
        // V5.0.8510 §EXACT_EPISODE_ONLY — a timed terminal resolves only its own episode. The fallback to the newest pending
        // decision for the mint/lane then counted the mismatch under LABEL_LOST_ (8508: 211 of 601 "lost") and returned
        // without resolving the named episode; when that episode was still in the grade book it stayed open forever.
        val p = if (decisionAtMs8371 > 0L)
            pending[key]?.takeIf { it.atMs == decisionAtMs8371 } ?: pairedPending8401["$key|$decisionAtMs8371"] ?: superseded8443["$key|$decisionAtMs8371"]
        else pending[key]
        if (p == null) {
            if (decisionAtMs8371 > 0L) {
                val id = "$key|$decisionAtMs8371"
                val marked = synchronized(this) { gradeBook8144.markLost(id) }
                try { LanePlaybook7907.dropPending8144(mint, labelLane, decisionAtMs8372 = decisionAtMs8371) } catch (_: Throwable) {}
                // A graded-book decision no longer held in memory is a real terminal loss of THAT episode; one the Cortex
                // never held (already graded, evicted or never captured) is not a loss and is counted apart from LABEL_LOST_.
                inc(if (marked) "LABEL_LOST_${lostKey8441(reason)}_8187" else "LABEL_TERMINAL_EPISODE_NOT_HELD_8510")
            }
            return
        }
        if (!pending.remove(key, p) && !pairedPending8401.remove("$key|${p.atMs}", p) && !superseded8443.remove("$key|${p.atMs}", p)) return
        synchronized(this) {
            captureOwners8397.terminal(key, p.atMs)
            val id = "$key|${p.atMs}"
            val ctx = p.context8372
            if (ctx != null) pendingCtx8144.remove(key, ctx)
            if (gradeBook8144.decision(id) == null) gradeBook8144.addDecision(newDecision8144(id, key, p, ctx, verdict8144(key, p, ctx)))
            gradeBook8144.markLost(id)
        }
        try { LanePlaybook7907.dropPending8144(mint, labelLane, decisionAtMs8372 = p.atMs) } catch (_: Throwable) {}
        inc("LABEL_LOST_${lostKey8441(reason)}_8187")
    }

    /**
     * Pure (V5.0.8441): the counter key for a lost label. take(24) cut every deadline reason to "OBSERVATION_DEADLINE_OBS" /
     * "_VAL" (8439: 1438 / 373), so which evidence status was missing could not be read.
     */
    fun lostKey8441(reason: String): String =
        reason.replace("OBSERVATION_DEADLINE_", "DEADLINE_").replace("OBSERVED_ONLY_", "").take(32)

    private val observationTerminals8395 = java.util.concurrent.ConcurrentHashMap<String,String>()
    private const val OBSERVATION_TERMINAL_PREFIX_8395 = "CORTEX_OBSERVATION_TERMINAL_8395|"

    /** Durable labeler outbox retries this exact episode until its missing-coverage receipt is checkpointed. */
    fun observationUnavailable8395(mint: String, lane: String, atMs: Long, reason: String): Boolean {
        ensureLoaded()
        if (!loaded || !LearningPersistence.ready() || atMs <= 0L) return false
        val id = "$mint|${canon(lane)}|$atMs"
        val receipt = OBSERVATION_TERMINAL_PREFIX_8395 + id
        val savedTerminal8521 = LearningPersistence.load(receipt)
        if (LearningPersistence.readFailed8086(receipt)) return false
        if (savedTerminal8521 != null) return true
        // V5.0.8419 (TerminalReceipt8419) — does acknowledging this terminal change Cortex state? Only an episode the Cortex still
        // HOLDS (pending at this decision time, or paired) is removed by onLabelLost8187, and that mutation and its receipt must
        // ride one snapshot. An episode it does not hold has no mutation: its receipt is one small verified row written here, not
        // behind the multi-MB shadow checkpoint that left 5,000+ terminals unacknowledged while the labeler refused capacity
        // (8418b: terminal8401 queued=5015 ack=0 capacity=68669). Read BEFORE onLabelLost8187, which removes a held episode.
        val held8419 = TerminalReceipt8419.needsSnapshot8419(pending["$mint|${canon(lane)}"]?.atMs, atMs, pairedPending8401.containsKey(id) || superseded8443.containsKey(id))
        onLabelLost8187(mint,lane,reason,atMs)
        // superseded by V5.0.8445 — a HELD episode's receipt is written on its own too (was: only behind the multi-MB shadow
        // checkpoint). 8439: terminal8401 queued=5947 oldest 3.7 h, capacity refusals 1035 — the outbox sat at its 6,000 cap,
        // so every expiring observation stayed pending and new ones were refused. onLabelLost8187 has already applied the
        // removal in memory; the Cortex's next regular save carries it. A crash in between leaves only a restored pending
        // decision with no label coming, which ages out like any other unlabelled one — no outcome is invented or relabelled.
        if (!observationTerminals8395.containsKey(receipt)) {
            val direct = try { LearningPersistence.saveTogetherVerified8386(mapOf(receipt to TerminalReceipt8419.directReceipt8419(id, reason, atMs, held8419))) } catch (_: Throwable) { false }
            inc(if (direct) "OBSERVATION_TERMINAL_DIRECT_RECEIPT_8419" else "OBSERVATION_TERMINAL_DIRECT_RECEIPT_DEFERRED_8419")
            if (direct) return true   // durable before the answer is true; a refused write (main thread / open transaction) takes the snapshot path below
        }
        synchronized(this) {
            val original = gradeBook8144.decision(id)
            val disposition = if (original == null) "ORIGINAL_PREDICTION_UNAVAILABLE"
                else if (original.executablePct.isFinite()) "EARLIER_ACCEPTED_OUTCOME_PRESERVED" else "UNAVAILABLE_COVERAGE_RETAINED"
            observationTerminals8395.putIfAbsent(receipt, org.json.JSONObject().put("decisionId",id).put("reason",reason)
                .put("disposition",disposition).put("at",atMs).toString())
        }
        return false
    }

    private const val FORWARD_RECEIPT_8404 = "CORTEX_FORWARD_RECEIPT_8404|"

    /** No original prediction means no model, calibration or grade mutation. This
     * explicit disposition is safe to persist separately from the 35MB graph
     * checkpoint; a false/throwing saver must never ACK an outbox item. */
    internal fun durableUnpairedForward8649(
        receipt: String, disposition: String, write: (Map<String, String>) -> Boolean
    ): Boolean {
        val missing = try {
            org.json.JSONObject(disposition).optString("disposition") == "ORIGINAL_PREDICTION_UNAVAILABLE"
        } catch (_: Throwable) { false }
        if (!missing) return false
        return try { write(mapOf(receipt to disposition)) } catch (_: Throwable) { false }
    }

    private val forwardReady8404 = ConcurrentHashMap<String, String>()
    private val forwardLearned8404 = ConcurrentHashMap.newKeySet<String>()
    private val forwardDelivering8404 = ConcurrentHashMap.newKeySet<String>()

    private val retiredForwardWitness by lazy { ForwardCheckpoint8401.pack(
            "{\"forwardEpoch8521\":${CortexForwardEpoch8521.EPOCH},\"p\":[]}") }

    /** Null means capture is still in flight; a durable outcome must not freeze a temporary cache miss. */
    fun freezeForwardOutcome8404(mint: String, lane: String, atMs: Long): String? {
        // The disabled graph has no admissible original prediction. Publish a tiny durable
        // no-graph witness so the label clock can progress and ACK without reviving old blobs.
        if (VOTER_GRAPH_RETIRED_8623) return retiredForwardWitness
        ensureLoaded()
        if (!loaded) return null
        val key = "$mint|${lane.trim().uppercase()}"
        val id8575 = "$key|$atMs"
        val encode = synchronized(this) {
            if (captureOwners8397.awaiting(key, atMs)) return null
            // V5.0.8575 — the live original is gone (pressure eviction): serve its frozen copy.
            val live8575 = pending[key]?.atMs == atMs || pairedPending8401.containsKey(id8575) || superseded8443.containsKey(id8575) ||
                graded8006.containsKey(id8575)
            if (!live8575) takeSpilled8575(id8575)?.let { return it }
            pendingSnapshot8076(setOf(id8575))
        }
        return ForwardCheckpoint8401.pack(encode())
    }

    /** Called from the producer's durable outbox. A scheduling/in-memory grade is never an acknowledgement. */
    fun deliverForwardOutcome8404(d: ForwardOutcomeDelivery8404): Boolean {
        // The independently captured setup has its own original and durable book receipt. Sampling the voter graph
        // must not discard that qualified outcome, and an in-memory setup mutation is not an outbox acknowledgement.
        if (!LanePlaybook7907.deliverIndependent8871(d)) return false
        if (VOTER_GRAPH_RETIRED_8623) {
            // Old outbox items can contain >26 MB frozen predictions. Never decode them to
            // discover that the voter graph was explicitly retired: ACK only after a durable
            // no-model disposition, without training or inventing a priced result.
            if (!LearningPersistence.ready()) return false
            val receipt = FORWARD_RECEIPT_8404 + d.deliveryId
            val existing = LearningPersistence.load(receipt)
            if (LearningPersistence.readFailed8086(receipt)) return false
            if (existing != null) return true
            val archived = org.json.JSONObject().put("id", d.id)
                .put("disposition", "VOTER_GRAPH_RETIRED_NO_MODEL_8659").toString()
            val saved = LearningPersistence.saveTogetherVerified8386(mapOf(receipt to archived))
            if (saved) inc("FORWARD_RETIRED_GRAPH_DURABLE_ACK_8659")
            return saved
        }
        ensureLoaded()
        if (!loaded || !LearningPersistence.ready()) return false
        val id = d.id; val receipt = FORWARD_RECEIPT_8404 + d.deliveryId
        val savedReceipt8521 = LearningPersistence.load(receipt)
        if (LearningPersistence.readFailed8086(receipt)) return false
        if (savedReceipt8521 != null) return true
        val frozenEpoch8521 = try { CortexForwardEpoch8521.current(org.json.JSONObject(ForwardCheckpoint8401.unpack(d.frozenPrediction))) }
            catch (_: Exception) { false }
        if (!frozenEpoch8521) {
            // Acknowledge this old producer item only after its explicit disposition is durable. No current books mutate.
            val archived = org.json.JSONObject().put("id", id).put("disposition", "ARCHIVED_FORWARD_EPOCH_8521").toString()
            val saved = LearningPersistence.saveTogetherVerified8386(mapOf(receipt to archived))
            if (saved) inc("FORWARD_DELIVERY_ARCHIVED_EPOCH_8521")
            return saved
        }
        // Earlier attempts may have already queued a missing-original disposition
        // for the slow whole-Cortex checkpoint. Complete only that no-mutation
        // receipt directly, leaving LEARNED/OBSERVED_ONLY behind their atomic snapshot.
        forwardReady8404[receipt]?.let { staged ->
            if (!durableUnpairedForward8649(receipt, staged, LearningPersistence::saveTogetherVerified8386)) return false
            forwardReady8404.remove(receipt, staged)
            inc("FORWARD_UNPAIRED_DIRECT_ACK_8649")
            return true
        }
        if (!forwardDelivering8404.add(id)) return false
        try {
            val key = "${d.mint}|${d.lane}"
            val original = synchronized(this) {
                val existing = pending[key]?.takeIf { it.atMs == d.atMs } ?: pairedPending8401[id] ?: superseded8443[id]
                if (existing == null) {
                    // This frozen prediction was already owned by a durable outcome. Delivery delay must not
                    // expire it as ordinary pending work; the embedded proof retains the real observation time.
                    restorePending(ForwardCheckpoint8401.unpack(d.frozenPrediction), d.atMs, paired8401 = true)
                }
                pending[key]?.takeIf { it.atMs == d.atMs } ?: pairedPending8401[id] ?: superseded8443[id] ?: gradedTrace8372(id)?.p
            }
            val firstHourRead8521 = d.revision && original?.outcomeKind8394 == CortexForwardEpoch8521.HOUR_KIND &&
                synchronized(this) { gradeBook8144.decision(id) == null }
            if (original == null) {
                val missing = org.json.JSONObject().put("id", id)
                    .put("disposition", "ORIGINAL_PREDICTION_UNAVAILABLE").toString()
                inc("FORWARD_ORIGINAL_UNAVAILABLE_8404")
                if (durableUnpairedForward8649(receipt, missing, LearningPersistence::saveTogetherVerified8386)) {
                    inc("FORWARD_UNPAIRED_DIRECT_ACK_8649")
                    return true
                }
                // A busy/closed store still owns the outcome in its durable
                // producer outbox. The checkpoint path may save it later.
                forwardReady8404[receipt] = missing
                inc("FORWARD_UNPAIRED_DIRECT_DEFER_8649")
                return false
            }
            if (d.revision && !firstHourRead8521 && synchronized(this) { gradeBook8144.decision(id) == null } &&
                LearningPersistence.load(FORWARD_RECEIPT_8404 + id) == null) return false // first label still in delivery
            if (d.revision && !firstHourRead8521) reviseLabel8006(d.mint, d.lane, d.previousNet, d.net, d.previousGross, d.gross, d.witness, d.atMs, d.proof)
            else onLabel(d.mint, d.lane, 60, d.net, d.gross, d.family, d.flat, d.witness, d.atMs, d.proof)
            val record = synchronized(this) { gradeBook8144.decision(id)?.detached8386() }
            if (record == null) {
                if (durableTrainingKind8372("$key|${original.a.atMs}") != "SHADOW_EXIT") return false
                forwardReady8404[receipt] = org.json.JSONObject().put("id", id)
                    .put("disposition", "ALREADY_TRAINED_SHADOW").toString()
                return false
            }
            val learned = record.modelContribution8395 == id
            // A shadow contribution owns its own source acknowledgement. Never replace that reward
            // with the older forward value when the forward delivery arrives after the shadow exit.
            val sourceNet = synchronized(this) { gradedTrace8372(id)?.net } ?: record.observedNetPct
            if (learned && record.outcomeSource8372 != "SHADOW_EXIT" && !sourceOutcome8372(key, original, sourceNet, revision = true)) {
                inc("FORWARD_SOURCE_ACK_WAIT_8404")
                return false
            }
            synchronized(this) {
                forwardReady8404[receipt] = org.json.JSONObject().put("id", id)
                    .put("disposition", if (learned) "LEARNED" else "OBSERVED_ONLY")
                    .put("source", record.outcomeSource8372).toString()
                if (learned) forwardLearned8404.add(receipt)
                pending.remove(key, original)
                superseded8443.remove(id, original)
                // The five-minute/15-minute receipt is complete, but an hour lane still owns its frozen prediction.
                // The labeler's next checkpoint must find it, including when another episode now owns mint|lane.
                if (awaitsHourGrade8417(id, record) && !learned) pairedPending8401[id] = original
                else pairedPending8401.remove(id, original)
            }
            return false
        } finally { forwardDelivering8404.remove(id) }
    }

    /** ForwardReturnLabeler7731.tick: a horizon label booked for (mint, labelLane). */
    fun onLabel(mint: String, labelLane: String, horizonMin: Int, netPct: Double, grossPct: Double, fam8080: DoubleArray? = null,
                flat8322: Boolean = false, witness8324: Boolean = false, decisionAtMs8371: Long = 0L,
                proof8395: CortexOutcomeProof8395? = null) {
        if (horizonMin != 60 || !netPct.isFinite()) return
        ensureLoaded()
        val key = "$mint|${labelLane.trim().uppercase()}"
        val p = synchronized(this) {
            // V5.0.8510 §EXACT_EPISODE_ONLY — a timed label is delivered only to its own episode (no newest-pending fallback).
            val captured = if (decisionAtMs8371 > 0L)
                pending[key]?.takeIf { it.atMs == decisionAtMs8371 } ?: pairedPending8401["$key|$decisionAtMs8371"] ?: superseded8443["$key|$decisionAtMs8371"]
            else pending[key]
            if (decisionAtMs8371 > 0L && captured == null && captureOwners8397.awaiting(key, decisionAtMs8371)) {
                val id = "$key|$decisionAtMs8371"
                if (deferredLabels8397.containsKey(id) || deferredLabels8397.size < CAPTURE_QUEUE_HARD_8187 + 32) {
                    deferredLabels8397.putIfAbsent(id, DeferredLabel8397(mint, labelLane, decisionAtMs8371, netPct, grossPct,
                        fam8080?.copyOf(), flat8322, witness8324, proof8395))
                    inc("LABEL_WAITING_FOR_EXACT_CAPTURE_8397")
                } else inc("LABEL_CAPTURE_WAIT_FULL_8397")
                return
            }
            if (captured == null) {
                // V5.0.8510 — its episode is no longer held in memory (restart, eviction) but its grade record is still open:
                // the label is booked on THAT record as observed-only (no voter / calibration update without its context;
                // never onto a newer decision). Otherwise the original capture is genuinely missing.
                val id8510 = "$key|$decisionAtMs8371"
                val open8510 = decisionAtMs8371 > 0L && gradeBook8144.decision(id8510)?.let { !it.observedNetPct.isFinite() && !it.lost } == true
                if (open8510 && gradeBook8144.label(id8510, netPct, grossPct, Double.NaN, false)) inc("LABEL_BOOKED_OBSERVED_ONLY_UNHELD_8510")
                else inc("LABEL_ORIGINAL_CAPTURE_MISSING_8397")
                return
            }
            if (!pending.remove(key, captured) && !pairedPending8401.remove("$key|${captured.atMs}", captured) &&
                !superseded8443.remove("$key|${captured.atMs}", captured)) return
            captureOwners8397.terminal(key, captured.atMs)
            captured
        }
        // Slot 60 is the producer's original delivery channel. The frozen target and source proof decide whether
        // this is a provisional five-minute read or the one model grade at the lane's five-minute/hour horizon.
        val id8372 = "$key|${p.atMs}"
        if (!gradingForward8372.add(id8372)) return
        try {
        if (durableTrainingKind8372(id8372) != null || durableTrainingKind8372("$key|${p.a.atMs}") == "SHADOW_EXIT" ||
            synchronized(this) { outcomeBook8372.forwardPlan(id8372).action == CortexOutcomeBook8372.Action.OBSERVE_ONLY ||
                gradeBook8144.decision(id8372)?.modelContribution8395 == id8372 || gradedTrace8372(id8372) != null }) {
            p.context8372?.let { pendingCtx8144.remove(key, it) }
            inc("FORWARD_AFTER_SHADOW_OBSERVED_ONLY_8372")
            return
        }
        // V5.0.8144 — every label is a grade record; only an executable decision, first of its coin's episode in this lane,
        // grades the voters, the bucket / setup / veto books and calibration (CortexLabelHygiene8144).
        val lat8144 = latencyMeasured8144(p.a.lane)
        val (validation8395, cap8187) = synchronized(this) {
            recordLabel8144(key, p, netPct, grossPct, lat8144, proof8395) to labelCapFor8187(key, p)
        }
        val hyg8144 = validation8395.first
        val accepted8395 = validation8395.second.accepted
        val witnessed8395 = proof8395?.witnessed8395() == true
        // V5.0.8153 — a label first priced after the fill-latency window kept the unbuyable decision price: observed only.
        val late8153 = lateFirstPrice8153(mint, labelLane, key, p.atMs)
        // V5.0.8169 — voters read after the label started saw part of the graded move: observed record only, no books.
        val lateRead8169 = p.lateRead8169 && hyg8144.authority && !late8153
        // V5.0.8187 — a late voter read is observed only but not "unresolved" (its label came): own flag, episode reopened.
        if (lateRead8169) synchronized(this) { gradeBook8144.markLateRead8187("$key|${p.atMs}") }
        // V5.0.8322 — a flat five-minute mark (no price other than the entry ever seen) is observed only: it taught every
        // voter and cohort "lost the round trip" on a frozen / repeated mark (the 8319 rebase down=859 vs up=99 split).
        // V5.0.8415 — an hour-graded lane (runner / momentum / dip / quality mandate, LaneGradeHorizon8406) does not train its
        // models on the 5-minute read. 8406 moved the grade to the hour by REVISING the 5-minute contribution, but the
        // revision can only reach the books through the hot 600-trace store, which turns over in ~15 minutes at 2,000+
        // grades/h: 5.0.8412 revisions were OBSERVED_ONLY=170, GRADE_ONLY=41, VOTER_TRACE_MISSING=37, model-revised=1.
        // Every hour-lane book was therefore the 5-minute mark net of a full round trip (refuse -10..-19% in every lane,
        // STRONG empty), and a flat 5-minute mark (the quiet base before ignition) disqualified the coin permanently. Now the
        // 5-minute label files the observed record only and the hour outcome makes the ONE original model contribution.
        val observedForHour8521 = validation8395.second == CortexOutcomeDisposition8395.OBSERVED_ONLY &&
            p.outcomeKind8394 == CortexForwardEpoch8521.HOUR_KIND && netPct.isFinite() && grossPct.isFinite()
        val targetReached8521 = proof8395?.let {
            CortexForwardEpoch8521.matchesTarget(p.outcomeKind8394, p.atMs, it.horizonMs, it.observedAtMs)
        } == true
        val deferHour8415 = !targetReached8521 &&
            hourDeferred8415(p, accepted8395 || observedForHour8521, hyg8144.authority, late8153, lateRead8169)
        if (deferHour8415) {
            synchronized(this) {
                deferredHour8415.add(id8372)
                pairedPending8401[id8372] = p
                if (deferredHour8415.size > DEFERRED_HOUR_MAX_8415) deferredHour8415.clear()
            }
            inc("CORTEX_GRADE_DEFERRED_TO_HOUR_8415")
            return
        }
        val flat = CortexFlatMark8322.observedOnly8322(flat8322, hyg8144.authority, late8153, lateRead8169)
        if (flat) synchronized(this) { gradeBook8144.markFlat8322("$key|${p.atMs}") }
        if (!accepted8395 || !hyg8144.authority || late8153 || lateRead8169 || flat) {
            try { LanePlaybook7907.dropPending8144(mint, labelLane, decisionAtMs8372 = p.atMs) } catch (_: Throwable) {}
            if (p.a.staleMark) inc("LABEL_HYGIENE_STALE_MARK_8404")
            else if (flat) inc("LABEL_HYGIENE_FLAT_MARK_8322")
            else if (lateRead8169) inc("LABEL_HYGIENE_LATE_VOTER_READ_8169")
            else if (late8153 && hyg8144.authority) inc("LABEL_HYGIENE_LATE_FIRST_PRICE_8153") else inc("LABEL_HYGIENE_${hyg8144.tag}_8144")
            synchronized(this) { noteObservedOnly8153(key, p.atMs) }
            return
        }
        // V5.0.8322 — every book below takes the RAW label (owner directive 8072: no win caps). 8187 clamped it to the cohort's
        // per-label cap here, so the runner tail the pond pays on (+744..+1342% runners) never reached a book. A label above
        // the plausibility cap is only flagged (LABEL_ABOVE_CAP_8322); the robust reads remain as diagnostics.
        val net8187 = netPct
        val gross8187 = grossPct
        val fam8187 = fam8080
        if (netPct > cap8187) inc("LABEL_ABOVE_CAP_8322")
        try { LanePlaybook7907.onLabel(mint, labelLane, net8187, gross8187, fam8187, p.setup7961, decisionAtMs8372 = p.atMs, admitted8871 = p.legacyAdmitted) } catch (_: Throwable) {}
        gradeDecision8372(key, p, net8187, gross8187, witnessed8395)
        } finally { gradingForward8372.remove(id8372) }
    }

    /** Every gradeable YES and NO teaches discovery; each source contribution has one token-episode owner. */
    private fun sourceOutcome8372(key: String, p: Pending, netPct: Double, revision: Boolean): Boolean {
        if (p.source.isBlank() || !netPct.isFinite()) return true
        val mint = key.substringBeforeLast('|')
        val tokenEpisode = "$mint|${Math.floorDiv(p.atMs, CortexLabelHygiene8144.EPISODE_MS_8144)}"
        val decisionId = "$key|${p.atMs}"
        return try {
            // Replayed delivery may have committed the model before the separate source book. Insertion is idempotent.
            com.lifecyclebot.engine.ScannerSourceBrain.recordDecisionOutcome8372(
                p.source, tokenEpisode, decisionId, p.decisionMode8196, netPct.coerceAtLeast(-100.0), p.atMs)
            if (revision) com.lifecyclebot.engine.ScannerSourceBrain.reviseDecisionOutcome8372(
                p.source, tokenEpisode, decisionId, p.decisionMode8196, netPct.coerceAtLeast(-100.0), p.atMs)
            com.lifecyclebot.engine.ScannerSourceBrain.decisionDeliveryAcknowledged8372(
                p.source, tokenEpisode, decisionId, p.decisionMode8196, netPct.coerceAtLeast(-100.0), p.atMs)
        } catch (_: Throwable) { inc("SOURCE_OUTCOME_RETRY_NEEDED_8372"); false }
    }

    /** Shared learner mutation: no canonical trade, wallet, or realised-money book is touched. */
    private fun gradeDecision8372(key: String, p: Pending, net8187: Double, gross8187: Double, witness8324: Boolean) {
        sourceOutcome8372(key, p, net8187, revision = false)
        synchronized(this) { gradeModelsLocked8372(key, p, net8187, gross8187, witness8324) }
        afterGrade8372()
    }

    private fun afterGrade8372() {
        refreshExecutable8187(System.currentTimeMillis())
        graded.incrementAndGet()
        if (sincePersist.incrementAndGet() >= PERSIST_EVERY) { sincePersist.set(0); persist() }
    }

    /** A real admission may share a native-learning observation; it still needs its own exact immutable entry read. */
    fun noteExecutionAdmission8372(ts: TokenState, laneRaw: String, nowMs: Long): Boolean {
        val a = assessCache["${ts.mint}|${canon(laneRaw)}"]?.takeIf { nowMs - it.atMs in 0L..ASSESS_TTL_MS } ?: return false
        noteEntryRead(ts.mint, accountMode8077() == "PAPER", a, nowMs)
        return true
    }

    /**
     * V5.0.8653 — LIVE FDG winners have a priority *passive* learning capture.
     * The full voter graph NEVER runs on the buy/FDG thread: it was previously
     * a multi-second last-mile choke. An actual FDG winner freezes input now,
     * queues a bounded worker, and seals/trades immediately. A voter read that
     * finishes after the fill is not pre-entry evidence (bindPosition8076 and
     * retryDeferredBinds8187 enforce the completed-read timestamp).
     */
    private val priorityPool8653: java.util.concurrent.ThreadPoolExecutor = java.util.concurrent.ThreadPoolExecutor(
        1, 1, 30L, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue(16),
        { r -> Thread(r, "cortex-live-entry-8653").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } },   // V5.0.9729 — it has to finish before the fill (was MIN_PRIORITY)
        java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
    ).also { com.lifecyclebot.util.IdleThreads9728.release(it) }
    private val priorityQueued8653 = ConcurrentHashMap.newKeySet<String>()

    /** Pure (V5.0.9729): does a completed read from [readAtMs] still stand for a buy decided at [nowMs]? Never one from the future. */
    internal fun hotRead9729(readAtMs: Long, nowMs: Long): Boolean = nowMs - readAtMs in 0L..CANDIDATE_READ_MAX_AGE_MS_8654

    fun scheduleLiveExecutionRead8653(ts: TokenState, laneRaw: String, candidateVersion: Long, nowMs: Long): Boolean {
        if (VOTER_GRAPH_RETIRED_8623 || ts.mint.isBlank() || candidateVersion <= 0L) return false
        val lane = canon(laneRaw)
        val key = "${ts.mint}|$lane"
        // V5.0.9729 — an opinion the coin's lanes are still acting on ([CANDIDATE_READ_MAX_AGE_MS_8654], well inside ASSESS_TTL_MS)
        // is this buy's own pre-entry read. Only one 5 s old counted, so 104 buys queued a new one and 2 used what stood; 9 of the
        // 14 closed trades then had a read finished after their fill, refused, and taught no voter anything (5.0.9728).
        val hot = assessCache[key]?.takeIf { it.captureMode9865 == "LIVE" && hotRead9729(it.atMs, nowMs) }
        if (hot != null) {
            registerCandidateRead8654(ts.mint, "LIVE", lane, candidateVersion, hot)
            noteEntryRead(ts.mint, false, hot, nowMs)
            inc("LIVE_ENTRY_PRIORITY_REUSED_8653")
            return true
        }
        val ticket = "$key|v$candidateVersion"
        if (!priorityQueued8653.add(ticket)) return true
        val frozen = try { decisionSnapshots8522.capture(ts, nowMs) } catch (_: Throwable) {
            priorityQueued8653.remove(ticket); inc("LIVE_ENTRY_PRIORITY_FREEZE_FAILED_8653"); return false
        }
        return try {
            priorityPool8653.execute {
                try {
                    val a = assess(frozen, lane, nowMs, inputAtMs8522 = nowMs,
                        sampleReserved8644 = true, maxCacheAgeMs8653 = 5_000L)
                    if (a != null && a.captureMode9865 == "LIVE") {
                        // The model cannot claim the earlier FDG timestamp;
                        // only the completed read can enter the versioned seal.
                        registerCandidateRead8654(frozen.mint, "LIVE", lane, candidateVersion, a)
                        noteEntryRead(frozen.mint, false, a, a.atMs)
                        inc("LIVE_ENTRY_PRIORITY_READ_READY_8653")
                    } else inc("LIVE_ENTRY_PRIORITY_READ_UNAVAILABLE_8653")
                } catch (_: Throwable) { inc("LIVE_ENTRY_PRIORITY_WORKER_FAILED_8653") }
                finally { priorityQueued8653.remove(ticket) }
            }
            inc("LIVE_ENTRY_PRIORITY_QUEUED_8653")
            true
        } catch (_: Throwable) {
            priorityQueued8653.remove(ticket)
            inc("LIVE_ENTRY_PRIORITY_QUEUE_FULL_8653")
            false
        }
    }

    /**
     * V5.0.8418 §SHADOW_LEDGER_ISOLATED — a selected, model-filled exit books ONLY [shadowLedger8418]. It never grades the
     * voter seats, bucket books, calibration, grade book, joint/veto books, source learning or the playbook's setup
     * records (8372 / 8412 did: shadow results then admitted, refused and sized live trades). The episode finishes
     * learned = false, so the decision's own forward label still owns its single live contribution.
     * superseded by V5.0.8418 — 8372 "learns the ORIGINAL token/lane prediction once" / 8412 "non-executable shadow rows train".
     */
    fun onShadowOutcome8372(mint: String, lane: String, assessmentAtMs: Long, netPct: Double, grossPct: Double,
                            setup: String, nowMs: Long, executable: Boolean): Boolean {
        if (!netPct.isFinite() || !grossPct.isFinite() || nowMs <= assessmentAtMs)
            return onShadowUnavailable8372(mint, lane, assessmentAtMs, "INVALID_SHADOW_OUTCOME")
        ensureLoaded()
        if (!loaded || !LearningPersistence.ready()) return false
        val shadowId = "$mint|${canon(lane)}|$assessmentAtMs"
        val receipt = "CORTEX_SHADOW_RECEIPT_8372|$shadowId"
        val savedShadow8521 = LearningPersistence.load(receipt)
        if (LearningPersistence.readFailed8086(receipt)) return false
        if (savedShadow8521 != null) {
            synchronized(this) {
                shadowPending8372.remove(shadowId); shadowCtx8372.remove(shadowId)
                outcomeBook8372.retireAcknowledged8372(shadowId, trainingOwnershipDurable = true)
            }
            return true
        }
        var missingOriginal8372 = false
        synchronized(this) {
            val plan = outcomeBook8372.shadowPlan(shadowId)
            if (gradingForward8372.contains(plan.decisionId)) return false
            if (plan.action == CortexOutcomeBook8372.Action.RETRY) {
                inc("SHADOW_ORIGINAL_PREDICTION_MISSING_8372")
                missingOriginal8372 = true
                return@synchronized
            }
            if (plan.action != CortexOutcomeBook8372.Action.OBSERVE_ONLY) {
                val original = shadowPending8372[shadowId]
                val ctxExecutable = (original?.context8372 ?: shadowCtx8372[shadowId])?.executable == true && executable
                shadowOutcomeIsolated8418(shadowLedger8418, canon(lane), original?.a?.bucket?.name.orEmpty(), ctxExecutable, netPct, grossPct)
                // V5.0.8420 — operator: the Cortex shadow-learns every YES and NO it evaluates. 8418 made shadow exits
                // report-only, which switched shadow learning off entirely (the operator's complaint: "its like the entire
                // shadow learning for the Cortex is turned off"). A clean shadow exit trains the Cortex MODELS (voters, board,
                // cells) marked shadowNet8404, once, in place of the forward label for that decision. It is still NOT graded
                // authority evidence (8418 SHADOW_EXIT rows stay out of bucketStats / rank / coverage) and calibration still
                // refuses shadow pairs, so a shadow result cannot by itself earn live authority or raise live size.
                val targetId8420 = plan.decisionId
                val decisionAt8420 = targetId8420.substringAfterLast('|').toLongOrNull()
                if (original != null && decisionAt8420 != null && shadowLearnable8420(original.lateRead8169, original.a.staleMark, netPct, grossPct)) {
                    val key8420 = targetId8420.substringBeforeLast('|')
                    val p8420 = if (original.atMs == decisionAt8420) original else Pending(original.a, original.legacyAdmitted,
                        decisionAt8420, original.vetoRule, original.source, original.setup7961.ifBlank { setup }, original.fired8094).also {
                        it.selected8153 = original.selected8153.ifBlank { setup }; it.lateRead8169 = original.lateRead8169
                        it.decisionMode8196 = original.decisionMode8196; it.decisionReason8196 = original.decisionReason8196
                        it.context8372 = original.context8372
                    }
                    gradeModelsLocked8372(key8420, p8420, netPct, grossPct, false, shadowExit8372 = true)
                    outcomeBook8372.finishedShadow(shadowId, learned = true, trainedId = targetId8420)
                    inc(if (ctxExecutable) "SHADOW_MODEL_LEARNED_8420" else "SHADOW_MODEL_LEARNED_NON_EXECUTABLE_8420")
                } else {
                    outcomeBook8372.finishedShadow(shadowId, learned = false)
                    inc(if (setup.isBlank()) "SHADOW_OUTCOME_ISOLATED_8418" else "SHADOW_OUTCOME_ISOLATED_SETUP_8418")
                }
            }
        }
        if (missingOriginal8372) return onShadowUnavailable8372(mint, lane, assessmentAtMs, "ORIGINAL_PREDICTION_MISSING")
        synchronized(this) { outcomeBook8372.terminal8372(shadowId)?.let { shadowReady8372[shadowId] = it } }
        // ExploreShadow flushes once after the whole tick. No full model snapshot for every individual exit.
        return false
    }

    /** Pure (V5.0.8420): a shadow exit trains the models only when its read was on time, its mark fresh and its values finite. */
    internal fun shadowLearnable8420(lateRead: Boolean, staleMark: Boolean, netPct: Double, grossPct: Double): Boolean =
        !lateRead && !staleMark && netPct.isFinite() && grossPct.isFinite()

    /** V5.0.8418 — the shadow ledger the isolated shadow outcomes go to (report / shadow trader only; never assess()). */
    private val shadowLedger8418 = CortexShadowLedger8418()

    /**
     * Pure (V5.0.8418): book one shadow exit into [book] and nothing else. The test seam for "a shadow outcome leaves the
     * ledger, board, calibration, grade book and playbook unchanged": there is no other book in its signature.
     */
    internal fun shadowOutcomeIsolated8418(book: CortexShadowLedger8418, lane: String, bucket: String, executable: Boolean,
                                           netPct: Double, grossPct: Double): Boolean = book.record(lane, bucket, executable, netPct, grossPct)

    /** V5.0.8418 — the shadow ledger line (report). */
    fun shadowLedgerLine8418(): String = synchronized(this) { shadowLedger8418.line() }

    /** A failed model fill or missing mark is missing evidence, never a fabricated win/loss or canonical trade. */
    fun onShadowUnavailable8372(mint: String, lane: String, assessmentAtMs: Long, reason: String): Boolean {
        ensureLoaded()
        if (!loaded || !LearningPersistence.ready()) return false
        val id = "$mint|${canon(lane)}|$assessmentAtMs"
        synchronized(this) {
            // Unavailable executable predictions must survive the receipt retiring their pending trace.
            shadowPending8372[id]?.let { p ->
                val target = outcomeBook8372.shadowPlan(id).decisionId.ifBlank { id }
                val key = target.substringBeforeLast('|')
                val v = verdict8144(key,p,p.context8372)
                if (v.authority && !p.lateRead8169 && !p.a.staleMark) {
                    if (gradeBook8144.decision(target)==null) gradeBook8144.addDecision(newDecision8144(target,key,p,p.context8372,v))
                    val awaitingForward8404 = pending[key]?.atMs == p.atMs || pairedPending8401.containsKey(target)
                    if (!awaitingForward8404 && gradeBook8144.markLost(target)) {
                        val unavailableAt8394 = System.currentTimeMillis()
                        if (!CortexForwardEpoch8521.frozenTarget(p.outcomeKind8394)) {
                            p.outcomeDueAtMs8394 = minOf(p.outcomeDueAtMs8394, unavailableAt8394)
                            gradeBook8144.decision(target)?.let { it.outcomeKind8394 = "UNAVAILABLE"; it.outcomeDueAtMs8394 = p.outcomeDueAtMs8394 }
                        }
                    } // never overwrites an already observed outcome
                }
            }
            outcomeBook8372.finishedShadow(id, learned = false)
            inc("SHADOW_UNAVAILABLE_8372_${reason.take(32)}")
        }
        if (LearningPersistence.load("CORTEX_SHADOW_RECEIPT_8372|$id") != null) {
            synchronized(this) {
                shadowPending8372.remove(id); shadowCtx8372.remove(id)
                outcomeBook8372.retireAcknowledged8372(id, trainingOwnershipDurable = true)
            }
            return true
        }
        synchronized(this) {
            // A simulator ticket can survive an unsaved original prediction. Record missing evidence, never a reward.
            shadowReady8372[id] = outcomeBook8372.terminal8372(id)
                ?: CortexOutcomeBook8372.Terminal8372(id, "", "", false)
        }
        return false
    }

    /** A durable ownership marker is separate from an unavailable simulation receipt. Missing marks never become losses. */
    private fun durableTrainingKind8372(id: String): String? {
        durableTraining8372[id]?.let { return it }
        val raw = try { LearningPersistence.load(TRAINING_RECEIPT_8372 + id) } catch (_: Throwable) { null } ?: return null
        val kind = try { org.json.JSONObject(raw).optString("kind").takeIf { it == "SHADOW_EXIT" || it == "FORWARD" } } catch (_: Throwable) { null } ?: return null
        if (durableTraining8372.size >= 16_000) durableTraining8372.clear() // cache only; the exact receipt remains durable
        durableTraining8372[id] = kind
        return kind
    }

    /** One atomic model/ownership checkpoint per shadow tick; no trade, wallet or live-authority mutation. */
    // V5.0.8377 — every checkpoint re-encodes the WHOLE Cortex snapshot (ledger/board/calibration/real/vetoes/joint/grades,
    // ~20 MB resident) into JSON strings. 8376 did that on every shadow tick with any ready outcome, and died OOM at 512 MiB
    // after 3 h 47 m. A checkpoint now waits for SHADOW_FLUSH_MIN_BATCH_8377 ready outcomes or SHADOW_FLUSH_MAX_WAIT_MS_8377,
    // whichever is first. Receipts stay staged (not ACKed) until the checkpoint commits, so durability order is unchanged.
    internal const val SHADOW_FLUSH_MIN_BATCH_8377 = 64
    internal const val SHADOW_FLUSH_MAX_WAIT_MS_8377 = 10_000L
    @Volatile private var shadowFlushedAtMs8377 = 0L

    /** Pure: is a shadow checkpoint due for [ready] staged outcomes, [sinceMs] after the last one? */
    internal fun shadowFlushDue8377(ready: Int, sinceMs: Long, lastSaveCostMs8497: Long = 0L): Boolean {
        if (ready <= 0) return false
        // V5.0.8497 — a checkpoint rewrites the WHOLE Cortex (5.0.8492: books 12 MB + pending 22.5 MB + grades 3.6 MB,
        // encode 2.9 s + db 0.8 s), so its cost scales with the state, not the batch. 293 full saves in 1,821 s (one per
        // 6 s) kept a core busy and ~6 MB/s of JSON garbage on a 512 MB heap at 86 %. Saves are spaced by their own
        // measured cost (x [SAVE_COST_GAP_MULT_8497], at most [SAVE_GAP_CAP_MS_8497]); a very large batch still goes now.
        // Nothing is acknowledged before it is durable; outcomes only wait longer in the durable outbox.
        val gap = maxOf(SHADOW_FLUSH_MAX_WAIT_MS_8377, minOf(SAVE_GAP_CAP_MS_8497, lastSaveCostMs8497 * SAVE_COST_GAP_MULT_8497))
        val batchNow = if (lastSaveCostMs8497 * SAVE_COST_GAP_MULT_8497 > SHADOW_FLUSH_MAX_WAIT_MS_8377) LARGE_BATCH_8497 else SHADOW_FLUSH_MIN_BATCH_8377
        return ready >= batchNow || sinceMs >= gap
    }
    internal const val SAVE_COST_GAP_MULT_8497 = 20L
    internal const val SAVE_GAP_CAP_MS_8497 = 90_000L
    internal const val LARGE_BATCH_8497 = 512
    private fun lastSaveCostMs8497(): Long = snapshotEncodeMs8386 + snapshotDbMs8386

    internal const val UNAVAILABLE_FLUSH_MIN_BATCH_8396 = 256
    internal const val UNAVAILABLE_FLUSH_MAX_WAIT_MS_8396 = 120_000L

    /**
     * V5.0.8396 — pure: every shadow checkpoint encodes the WHOLE Cortex snapshot (~35 MB of ledger/board/grade-book/
     * pending JSON). 8395's observation deadlines (R2) made "no outcome" terminals a continuous trickle, so the 10 s
     * learned-outcome cadence fired on them alone: heap 490/512 MB CRITICAL, 40 hard trims (16 ineffective), 19.5 %
     * main-thread stall. An unavailable terminal teaches nothing and is already durable in the labeler's outbox
     * (redelivered after a crash), so on its own it waits for a large batch or two minutes. A learned outcome keeps the
     * 8377 cadence and carries any staged unavailable terminals with it.
     */
    internal fun shadowFlushDue8396(learned: Int, unavailable: Int, sinceMs: Long): Boolean =
        if (learned > 0) shadowFlushDue8377(learned + unavailable, sinceMs, lastSaveCostMs8497())
        else unavailable > 0 && (unavailable >= UNAVAILABLE_FLUSH_MIN_BATCH_8396 || sinceMs >= UNAVAILABLE_FLUSH_MAX_WAIT_MS_8396)

    /** Unavailable simulation receipts are not learned outcomes and must use the unavailable cadence. */
    internal fun shadowFlushDue8402(terminals: Collection<CortexOutcomeBook8372.Terminal8372>,
                                   observationTerminals: Int, sinceMs: Long,
                                   forwardLearned: Int = 0, forwardReady: Int = 0): Boolean {
        val shadowLearned = terminals.count { it.learned }
        return shadowFlushDue8396(shadowLearned + forwardLearned,
            terminals.size - shadowLearned + observationTerminals + (forwardReady - forwardLearned).coerceAtLeast(0), sinceMs)
    }

    fun flushShadowOutcomes8372(): Boolean {
        if (shadowReady8372.isEmpty() && observationTerminals8395.isEmpty() && forwardReady8404.isEmpty()) return true
        val now8377 = System.currentTimeMillis()
        if (!shadowFlushDue8402(shadowReady8372.values.toList(), observationTerminals8395.size, now8377 - shadowFlushedAtMs8377,
                forwardLearned8404.size, forwardReady8404.size)) { inc("CORTEX_SHADOW_FLUSH_COALESCED_8377"); return true }
        if (!loaded || !LearningPersistence.ready()) return false
        // A label/shadow tick must keep observing prices while a multi-MB checkpoint runs.
        // Scheduling is not a durable ACK: producers still consult their exact stored receipt.
        enqueueCheckpoint8403(persistPool8094, shadowFlushRunning8372) {
            try { flushShadowOutcomesBlocking8403() }
            catch (_: Throwable) { inc("SHADOW_CHECKPOINT_WORKER_RETRY_8403") } // no ACK; next tick retries
        }
        return false
    }

    internal fun enqueueCheckpoint8403(executor: java.util.concurrent.Executor, running: java.util.concurrent.atomic.AtomicBoolean,
                                       checkpoint: () -> Unit): Boolean {
        if (!running.compareAndSet(false, true)) return false
        return try {
            executor.execute { try { checkpoint() } finally { running.set(false) } }
            true
        } catch (_: java.util.concurrent.RejectedExecutionException) { running.set(false); false }
    }

    private fun flushShadowOutcomesBlocking8403(): Boolean {
        shadowFlushedAtMs8377 = System.currentTimeMillis()
            val batch = shadowReady8372.entries.map { it.key to it.value }
            val unavailable8395 = observationTerminals8395.toMap()
            val forward8404 = forwardReady8404.toMap()
            if (batch.isEmpty() && unavailable8395.isEmpty() && forward8404.isEmpty()) return true
            val receipts = HashMap<String, String>(unavailable8395)
            receipts.putAll(forward8404)
            val trained = HashMap<String, String>()
            for ((id, terminal) in batch) {
                receipts["CORTEX_SHADOW_RECEIPT_8372|$id"] = "{\"committed\":true}"
                if (terminal.learned) {
                    listOf(terminal.shadowId, terminal.labelId, terminal.trainedId).filter { it.isNotBlank() }.forEach { trained[it] = "SHADOW_EXIT" }
                } else if (terminal.trainedId.isNotBlank()) trained[terminal.trainedId] = "FORWARD"
            }
            trained.forEach { (id, kind) -> receipts[TRAINING_RECEIPT_8372 + id] = org.json.JSONObject().put("kind", kind).toString() }
            val started = System.nanoTime()
            val durable = durableCloseCommit8198("CORTEX_SHADOW_BATCH_8372|${java.util.UUID.randomUUID()}", receipts)
            if (!durable) return false
            unavailable8395.forEach { (key,value) -> observationTerminals8395.remove(key,value) }
            forward8404.forEach { (key,value) ->
                if (forwardReady8404.remove(key,value)) forwardLearned8404.remove(key)
            }
            val duration8386 = (System.nanoTime() - started) / 1_000_000L
            counters.computeIfAbsent("SHADOW_CHECKPOINT_MS_8372") { AtomicLong(0) }.set(duration8386)
            counters.computeIfAbsent("SHADOW_CHECKPOINT_MAX_MS_8386") { AtomicLong(0) }.updateAndGet { maxOf(it, duration8386) }
            if (durableTraining8372.size + trained.size >= 16_000) durableTraining8372.clear()
            durableTraining8372.putAll(trained)
            synchronized(this) {
                for ((id, terminal) in batch) if (shadowReady8372.remove(id, terminal)) {
                    shadowPending8372.remove(id); shadowCtx8372.remove(id)
                    outcomeBook8372.retireAcknowledged8372(id, trainingOwnershipDurable = true)
                }
            }
            return true
    }

    /** Caller holds the model lock. All external delivery and checkpoint I/O are outside this section. */
    private fun gradeModelsLocked8372(key: String, p: Pending, net8187: Double, gross8187: Double, witness8324: Boolean,
                                      shadowExit8372: Boolean = false) {
            if (p.a.scoreVersion8372 != CortexForwardEpoch8521.SCORE_VERSION) { inc("FORWARD_GRADE_ARCHIVED_EPOCH_8521"); return }
            // V5.0.8324 §PROVENANCE — a chain-witnessed runner label is counted as such in every book (its tail reads raw).
            val trace8006 = ledger.grade(p.a.lane, p.a.ids, p.a.edges, p.a.raws, net8187, gross8187, p.a.regime, predictionForGrade8076(p.a), witness8324, shadowNet8404 = shadowExit8372)
            val bookScales = board.record(p.a.lane, p.a.bucket, p.legacyAdmitted, net8187, gross8187, witness8324, shadowNet8404 = shadowExit8372)
            val auxScales = DoubleArray(3) { Double.NaN }
            val calStamp8322 = calibration.learn(p.a.lane, p.a.fused.edgePct, p.a.fused.laneMean, net8187.coerceIn(CortexLedger7885.Y_MIN, CortexLedger7885.Y_MAX), calibrationScore8372(p.a),
                targetBasis8372 = if (shadowExit8372) CortexCalibration7901.TARGET_SHADOW_NET_8372 else CortexCalibration7901.TARGET_FORWARD_NET_8372)
            gradeBook8144.decision("$key|${p.atMs}")?.let { r ->
                r.rawEdge8371 = p.a.fused.edgePct
                r.laneMean8371 = p.a.fused.laneMean
                r.calStamp8371 = calStamp8322
            }
            // Each selected/also-fired setup gets one original contribution. Keep its own decay stamp and
            // cell generation so later horizons replace it without double-counting or touching a recreated cell.
            val jointTrace = ArrayList<JointContribution8372>()
            for (setup in (listOf(p.setup7961) + p.fired8094).filter { it.isNotBlank() }.distinct()) {
                val jk = jointKey7961(p.a.lane, p.a.bucket, setup)
                val st = jointStatForGrade8372(jk, allowEvict = setup == p.setup7961) ?: continue
                st.scale(CortexScoreboard7885.BOOK_DECAY)
                val stamp = st.add(net8187.coerceIn(CortexLedger7885.Y_MIN, CortexLedger7885.Y_MAX),
                    gross8187 >= CortexLedger7885.RUNNER_GROSS_PCT, witness8324, shadowNet8404 = shadowExit8372)
                if (setup == p.setup7961) auxScales[0] = stamp
                jointTrace.add(JointContribution8372(jk, jointGenerations8372.getValue(jk), stamp))
            }
            if (p.fired8094.isNotEmpty()) inc("SETUP_FIRED_GRADED_8094")
            p.vetoRule?.let { r ->
                auxScales[1] = vetoBook.getOrPut(r) { CortexLedger7885.labelStat8187() }
                    .add(net8187.coerceIn(CortexLedger7885.Y_MIN, CortexLedger7885.Y_MAX), gross8187 >= CortexLedger7885.RUNNER_GROSS_PCT, witness8324, shadowNet8404 = shadowExit8372)
                // V5.0.8006 — the same rule per lane: a rule can refuse winners in one lane and losers in another.
                auxScales[2] = vetoBook.getOrPut(vetoLaneKey8006(r, p.a.lane)) { CortexLedger7885.labelStat8187() }
                    .add(net8187.coerceIn(CortexLedger7885.Y_MIN, CortexLedger7885.Y_MAX), gross8187 >= CortexLedger7885.RUNNER_GROSS_PCT, witness8324, shadowNet8404 = shadowExit8372)
            }
            if (trace8006 != null) retain8006("$key|${p.atMs}", p, trace8006, net8187, gross8187, bookScales, auxScales, calStamp8322)
            graded8006["$key|${p.atMs}"]?.jointTrace8372 = jointTrace
            graded8006["$key|${p.atMs}"]?.witnessed8324 = witness8324  // V5.0.8324
            gradeBook8144.decision("$key|${p.atMs}")?.modelContribution8395 = "$key|${p.atMs}"
            outcomeBook8372.learnedForward("$key|${p.atMs}")
    }

    // ── V5.0.8144 — grade records, label hygiene, walk-forward promotion, outcome to owner ──
    //
    // Every graded decision is a CortexGradeRecord8144 (prediction / observed / executable kept apart; exact key lane |
    // setup | regime | timing | cost band | cohort); every Cortex-bound trade one more, closed by the strategy that owned
    // it. Only executable, first-of-episode labels grade the books (CortexLabelHygiene8144: the MOONSHOT REFUSE +213%
    // artefact), and STRONG-side authority needs walk-forward validation on these records as well as the realised cap.
    private const val GRADES_KEY_8144 = CortexForwardEpoch8521.GRADES

    // ── 8198 — durable, replay-safe close delivery (the Cortex close hold) ──
    /** One durable receipt row per graded canonical close: its existence in the store means the graded state was
     *  committed in the SAME transaction (LearningPersistence.commitOnce8090), so a restart can reach the receipt
     *  check before touching any book/voter/strategy mutation. */
    private const val CLOSE_RECEIPT_KEY_8198 = "CORTEX_CLOSE_RECEIPT_8198|"

    /** Result of one canonical close delivery through FinalizedBusConsumerBridge6465. ACKED only on an accepted
     *  durable outcome (or an explicit no-mutation disposition); RETRY leaves the envelope unacked for redelivery. */
    enum class CloseDelivery8198 { ACKED, RETRY }

    /** tradeId -> grade committed durably (this process saw commitOnce8090 COMMITTED/ALREADY_COMMITTED). */
    private val closeReceipts8198 = ConcurrentHashMap.newKeySet<String>()
    /** tradeId -> grade applied in memory but its durable receipt commit is still pending (DB refused/busy/off-thread).
     *  The gate is set BEFORE any mutation, so a redelivery in this process never grades the same close twice. */
    private val uncommittedCloseGrades8198 = ConcurrentHashMap.newKeySet<String>()

    /** Test seam: the close-path diagnostic counters. */
    internal fun counter8198(name: String): Long = counters[name]?.get() ?: 0L

    private fun closeReceipt8198(tradeId: String): String = CLOSE_RECEIPT_KEY_8198 + tradeId

    /**
     * 8198 — the durability barrier. Captures ledger books + grade book + pending reads + the tradeId receipt in ONE
     *  transaction (commitOnce8090). Returns true only when the outcome is durable (COMMITTED or ALREADY_COMMITTED);
     *  a refused row, a Main-thread caller, an open transaction or a closed store returns false and the close
     *  delivery must NOT acknowledge. Never a bare async-persist-then-ack.
     */
    private fun durableCloseCommit8198(receipt: String, additionalBlobs8372: Map<String, String> = emptyMap()): Boolean =
        synchronized(persistLock8325) { durableCloseCommitLocked8325(receipt, additionalBlobs8372) }

    /** V5.0.8325 — [durableCloseCommit8198]'s body; the caller holds [persistLock8325] (never the Cortex lock). */
    @Volatile private var snapshotGeneration8386 = 0L
    @Volatile private var snapshotWaitMs8386 = 0L
    @Volatile private var snapshotHoldMs8386 = 0L
    @Volatile private var snapshotCaptureCpuMs9045 = -1L   // -1 when platform thread CPU time is unavailable
    @Volatile private var snapshotEdgeCopies9045 = "0/0"
    @Volatile private var snapshotEncodeMs8386 = 0L
    @Volatile private var snapshotDbMs8386 = 0L
    @Volatile private var snapshotParts8491 = "-"
    @Volatile private var closeCommitsJoined8818 = 0L    // written under persistLock8325
    @Volatile private var closeCommitsEncoded8818 = 0L

    // ── V5.0.9031 §A_CLOSE_COMMIT_WAITS_ITS_TURN — the 26 Nov 21:03 report (13 min up): 13 close commits and 4 periodic
    //    snapshots, each a whole-graph encode of 25 MB taking 50-62 s on that phone (encode=50448ms: books 10.7 MB, pending
    //    11.0 MB, grades 3.9 MB), so the encoder ran without a pause, 51 MB of its buffers sat on thread frames in the heap
    //    map, an assessment waited up to 32 s for the lock (assessLockWait8324 max=32046ms) and the finalized-trade bus thread
    //    was held for the whole encode on every close. The periodic save (8652) and the shadow batch (8497) already wait a
    //    multiple of the last save's cost; the close commit was the one path that did not.
    //    A close commit that arrives inside [closeCommitGapMs9031] of the last whole-graph encode is not encoded on the bus
    //    thread: its delivery answers RETRY at once (its grade is already in memory behind the uncommitted gate, exactly as
    //    after a refused store), and the persist thread commits every waiting close together once the gap has passed — one
    //    encode, one transaction, the same three blobs and every waiting receipt (commitOnce8090), so a receipt still exists
    //    only with the state that holds its grade. An encode under [CLOSE_PACE_MIN_COST_MS_9031] is not paced at all.
    //    V5.0.9045 also queues the first/unpaced close: no canonical delivery encodes or waits for the persistence lock.
    //    A forced (shutdown) flush still commits the waiting closes at once. ──
    internal const val CLOSE_PACE_MIN_COST_MS_9031 = 1_000L
    internal const val CLOSE_PACE_MULT_9031 = 4L
    internal const val CLOSE_PACE_CAP_MS_9031 = 5L * 60_000L
    @Volatile private var lastFullEncodeEndNanos9045 = 0L
    @Volatile private var closeCommitsPaced9031 = 0L
    @Volatile private var closeBatches9031 = 0L
    @Volatile private var closesInBatches9031 = 0L
    /** tradeId -> committed by a batch (9031) and not yet acknowledged to the bus: its redelivery is an ACK, not a duplicate. */
    private val batchCommitted9031 = ConcurrentHashMap.newKeySet<String>()

    /** Pure: how long after a whole-graph encode of [lastCostMs] a close commit waits before starting the next one. */
    internal fun closeCommitGapMs9031(lastCostMs: Long): Long =
        if (lastCostMs < CLOSE_PACE_MIN_COST_MS_9031) 0L else minOf(CLOSE_PACE_CAP_MS_9031, lastCostMs * CLOSE_PACE_MULT_9031)

    /** Pure: is a close commit [sinceLastEncodeMs] after the last whole-graph encode still inside its gap? */
    internal fun closeCommitPaced9031(lastCostMs: Long, sinceLastEncodeMs: Long): Boolean =
        sinceLastEncodeMs >= 0L && sinceLastEncodeMs < closeCommitGapMs9031(lastCostMs)

    // ── V5.0.9218 §A_WHOLE_GRAPH_WRITE_KEEPS_ITS_DISTANCE_IN_A_FULL_HEAP — owner's phone, 3 Dec (DATA_MAP §324). Every
    //    snapshot and close commit encodes the whole graph: 22 MB of text (books 7.7 MB, pending 10.5 MB, grades 3.6 MB)
    //    from a detached copy of the ledgers, pending graph and grade book. Measured alone on a quiet phone (5.0.9216,
    //    12:50): 337 MB allocated in 1,472 ms and 472 MB in 1,464 ms. 10:11 (5.0.9215): 9 snapshots and 16 close commits
    //    in 27 minutes, one about every 65 s, and three heap maps taken under pressure (30 Nov, 2 Dec x2) each caught an
    //    encode on its thread holding 30-66 MB (its buffers, the grades text, the pending rows). The pace was only the
    //    last encode's cost times four, so a fast encode on a full heap came straight back. While the heap's floor (the
    //    lowest use across the last ~25 min of samples) is at or over half its limit, the next whole-graph encode now
    //    starts no sooner than [WHOLE_GRAPH_GAP_MS_9218] after the last one ended. A close waiting for its receipt is
    //    already graded in memory behind the uncommitted gate and is committed with the next batch, as under the cost
    //    pace; a forced (shutdown) flush is not held; below half, and before five heap samples, nothing changes. ──
    internal const val WHOLE_GRAPH_GAP_MS_9218 = 120_000L

    // ── V5.0.9407 §THE_WHOLE_GRAPH_IS_WRITTEN_AT_MOST_EVERY_FIVE_MINUTES — owner, 11 Dec 04:14: "address all of this now properly";
    //    04:08 report (5.0.9402, 33 min): gc9246 blockedSinceStart=75 %; 03:43: cortexCloseCommit runs=8 own=217 MB per encode,
    //    10 whole-graph encodes (22 MB of text each, 217-472 MB allocated per encode) in 8.6 minutes — one about every 50 s,
    //    because the 120 s floor gap only applied once the heap's 25-minute floor reached half its limit. A close waiting for its
    //    receipt is graded in memory behind the uncommitted gate (its redelivery is an ACK, 9031) and is committed with the next
    //    batch, so durability is kept; the shutdown flush is never held. Every whole-graph encode (close batch or periodic) now
    //    waits at least this long after the last one ended, whatever the heap. No grade, ledger or decision changes. ──
    internal const val WRITE_GAP_MIN_MS_9407 = 300_000L
    internal const val HEAP_FLOOR_FRAC_9218 = 0.50
    @Volatile private var wholeGraphHeld9218 = 0L

    /** Pure: the wait after a whole-graph encode: the cost pace [costGapMs], and the floor gap while the heap floor is high. */
    internal fun wholeGraphGapMs9218(costGapMs: Long, heapFloorFrac: Double?): Long =
        if (heapFloorFrac != null && heapFloorFrac >= HEAP_FLOOR_FRAC_9218) maxOf(costGapMs, WHOLE_GRAPH_GAP_MS_9218) else costGapMs

    private fun heapFloorFrac9218(): Double? = try { com.lifecyclebot.engine.HeapLog8618.floorFracNow9218() } catch (_: Throwable) { null }

    /** Pure (V5.0.9419): a close batch's minimum gap: 9407's 5 minutes while the heap floor is at or over [HEAP_FLOOR_FRAC_9218], else none. */
    internal fun closeGapFloorFor9419(heapFloorFrac: Double?): Long =
        if (heapFloorFrac != null && heapFloorFrac >= HEAP_FLOOR_FRAC_9218) WRITE_GAP_MIN_MS_9407 else 0L

    private fun closeGapFloor9419(): Long = closeGapFloorFor9419(heapFloorFrac9218())

    /** A periodic snapshot inside the floor gap of the last whole-graph encode (counted). */
    private fun periodicHeldByHeapFloor9218(nowNanos: Long = System.nanoTime()): Boolean {
        val ended = lastFullEncodeEndNanos9045
        if (ended == 0L) return false
        val elapsedMs = ((nowNanos - ended) / 1_000_000L).coerceAtLeast(0L)
        if (elapsedMs >= maxOf(wholeGraphGapMs9218(0L, heapFloorFrac9218()), WRITE_GAP_MIN_MS_9407)) return false   // V5.0.9407
        wholeGraphHeld9218++
        return true
    }

    /** Runtime deadlines use a monotonic clock; changing wall time cannot strand a close retry. */
    private fun closeCommitRemainingMs9045(nowNanos: Long = System.nanoTime()): Long {
        val ended = lastFullEncodeEndNanos9045
        if (ended == 0L) return 0L
        val elapsedMs = ((nowNanos - ended) / 1_000_000L).coerceAtLeast(0L)
        // superseded by V5.0.9419 — `maxOf(..., WRITE_GAP_MIN_MS_9407)` held every close commit 5 min whatever the heap, so a
        // rolled-back or late-captured close waited 5 min for its receipt (Aate9045 failed on 9407/9408 CI). A close batch takes
        // the 5-minute floor only while the heap's floor is high (closeGapFloor9419); periodic snapshots keep it always.
        return (maxOf(wholeGraphGapMs9218(closeCommitGapMs9031(lastSaveCostMs8497()), heapFloorFrac9218()), closeGapFloor9419()) - elapsedMs).coerceAtLeast(0L)   // V5.0.9419
    }

    private fun closeCommitPacedNow9031(): Boolean = closeCommitRemainingMs9045() > 0L

    /**
     * V5.0.9031 — every close graded in memory and waiting for its receipt, committed together. The caller holds
     * [persistLock8325]. Only ids present in the captured snapshot's receipt map are marked committed, after the
     * atomic transaction succeeds. A close that arrives after capture stays pending for the following drain.
     */
    private fun commitWaitingCloses9031(): Boolean {
        if (!loaded) return false
        val ids = synchronized(this) { uncommittedCloseGrades8198.toList() }
        if (ids.isEmpty()) return true
        val encode = snapshotEncoder8386(periodic = false) ?: return false
        val snapshot9031 = encode()
        // A close can arrive between the initial pending check and capture. Mark
        // only the identities actually carried by this generation's receipt map.
        val capturedIds9045 = snapshot9031.keys.asSequence()
            .filter { it.startsWith(CLOSE_RECEIPT_KEY_8198) }
            .map { it.removePrefix(CLOSE_RECEIPT_KEY_8198) }.toList()
        val dbAt = System.nanoTime()
        val committed = LearningPersistence.commitOnce8090("CORTEX_CLOSE_BATCH_9031|${java.util.UUID.randomUUID()}", snapshot9031)
        snapshotDbMs8386 = (System.nanoTime() - dbAt) / 1_000_000
        lastFullEncodeEndNanos9045 = System.nanoTime()
        if (committed == LearningPersistence.Commit8090.RETRY) { inc("CORTEX_CLOSE_BATCH_RETRY_9031"); return false }
        // ALREADY_COMMITTED writes no blobs. It is only sufficient if this
        // capture's exact close receipts are independently durable as well.
        if (committed == LearningPersistence.Commit8090.ALREADY_COMMITTED &&
            capturedIds9045.any { !LearningPersistence.receiptCommitted8818(closeReceipt8198(it)) }) {
            inc("CORTEX_CLOSE_BATCH_RECEIPTS_UNPROVEN_9045")
            return false
        }
        synchronized(this) { for (id in capturedIds9045) { closeReceipts8198.add(id); uncommittedCloseGrades8198.remove(id); batchCommitted9031.add(id) } }
        if (batchCommitted9031.size > 4096) batchCommitted9031.clear()
        closeBatches9031++; closesInBatches9031 += capturedIds9045.size
        inc("CORTEX_CLOSE_BATCH_COMMITTED_9031")
        return true
    }

    private fun snapshotEncoder8386(periodic: Boolean): (() -> MutableMap<String, CharSequence>)? {
        val started = System.nanoTime()
        return synchronized(this) {
            val acquired = System.nanoTime()
            val captureCpuAt9045 = try { android.os.Debug.threadCpuTimeNanos() } catch (_: Throwable) { 0L }
            snapshotWaitMs8386 = (acquired - started) / 1_000_000
            if (periodic && uncommittedCloseGrades8198.isNotEmpty()) return@synchronized null
            val generation = ++snapshotGeneration8386
            // V5.0.9729 — under memory pressure the ledger is written out of the heap under this lock (as the grade book is
            // encoded below) instead of being copied whole first; at NORMAL pressure the detached copy keeps the lock short.
            val books9729 = com.lifecyclebot.engine.truth.NativeText9729()
            val l: CortexLedger7885? = if (snapshotEncodesInLock8418(memoryPressure8418())) { CortexLedger7885.ledgerInto9729("ledger", ledger, books9729); null }
                else ledger.detached8386()
            val b = board.detached8386(); val c = calibration.detached8386()
            val real = realLedgers.mapValues { it.value.detached8386() }
            val veto = vetoBook.mapValues { it.value.detached8386() }; val joint = jointBook7961.mapValues { it.value.detached8386() }
            val generations = jointGenerations8372.toMap(); val next = jointNextGeneration8372
            val shadowLedger8418Json = shadowLedger8418.encode().toString()   // V5.0.8418 — small; encoded under the lock
            val pending9729 = com.lifecyclebot.engine.truth.NativeText9729()
            val pend = pendingSnapshot8076(null, generation, pending9729)
            // V5.0.8418 §NO_DOUBLE_COPY_UNDER_PRESSURE — ed394a086 deep-copied the grade book (8,000 rows x ~40 fields) on every
            // checkpoint and then encoded the copy: two resident copies at the peak. Under memory pressure it is encoded straight
            // to its string here (one copy; the lock is held for the encode); at NORMAL pressure the detached copy keeps the
            // lock short as before.
            val encodeInLock8418 = snapshotEncodesInLock8418(memoryPressure8418())
            val gradesEncoded8418: String? = if (encodeInLock8418) gradeBook8144.encode() else null
            val grades = if (encodeInLock8418) null else gradeBook8144.detached8386()
            val receipts = HashMap<String, String>()
            receipts.putAll(forwardReady8404)
            uncommittedCloseGrades8198.forEach { receipts[closeReceipt8198(it)] = "{\"committed\":true}" }
            shadowReady8372.forEach { (id, terminal) ->
                receipts["CORTEX_SHADOW_RECEIPT_8372|$id"] = "{\"committed\":true}"
                val kind = if (terminal.learned) "SHADOW_EXIT" else "FORWARD"
                val ids = if (terminal.learned) listOf(terminal.shadowId, terminal.labelId, terminal.trainedId) else listOf(terminal.trainedId)
                ids.filter { it.isNotBlank() }.forEach { receipts[TRAINING_RECEIPT_8372 + it] = "{\"kind\":\"$kind\"}" }
            }
            snapshotHoldMs8386 = (System.nanoTime() - acquired) / 1_000_000
            val captureCpuEnd9045 = try { android.os.Debug.threadCpuTimeNanos() } catch (_: Throwable) { 0L }
            snapshotCaptureCpuMs9045 = if (captureCpuAt9045 > 0L && captureCpuEnd9045 >= captureCpuAt9045)
                (captureCpuEnd9045 - captureCpuAt9045) / 1_000_000L else -1L
            val encode: () -> MutableMap<String, CharSequence> = { com.lifecyclebot.engine.JobCost8813.measure8813(if (periodic) "cortexSnapshot" else "cortexCloseCommit") {
                val encodeAt = System.nanoTime()
                val out = HashMap<String, CharSequence>()
                // V5.0.9028 — the ledger (most of the blob's 18.5 MB) is written straight into one buffer sized from the last
                // snapshot; only the small members go through a JSONObject (CortexLedger7885.appendJson9028).
                val rest9028 = org.json.JSONObject().put("board", b.encode()).put("calibration", c.encode())
                    .put(CortexForwardEpoch8521.FIELD, CortexForwardEpoch8521.EPOCH)
                    .put("real", org.json.JSONObject().also { j -> real.forEach { (k, v) -> j.put(k, v.encode()) } })
                    .put("vetoes", org.json.JSONObject().also { j -> veto.forEach { (k, v) -> j.put(k, v.encode()) } })
                    .put("joint7961", org.json.JSONObject().also { j -> joint.forEach { (k, v) -> j.put(k, v.encode()) } })
                    .put("jointGeneration8372", org.json.JSONObject(generations as Map<*, *>)).put("jointNext8372", next)
                    .put("snapshotGeneration8386", generation)
                    .put("shadowLedger8418", org.json.JSONObject(shadowLedger8418Json))
                out[PERSIST_KEY] = CortexLedger7885.withLedger9028("ledger", l, rest9028,
                    books9729)
                // The typed streaming builder emits p/g8013 and the generation directly.
                // Do not inflate the entire pending graph three times merely to add/check keys.
                // JSON objects validate each row when constructed; round-trip tests pin the full wire contract.
                val booksAt8491 = System.nanoTime()
                pend(); out[PENDING_PERSIST_KEY] = pending9729
                val pendAt8491 = System.nanoTime()
                out[GRADES_KEY_8144] = gradesEncoded8418 ?: grades?.encode().orEmpty()
                val gradesAt8491 = System.nanoTime()
                out.putAll(receipts)
                snapshotEncodeMs8386 = (System.nanoTime() - encodeAt) / 1_000_000
                // V5.0.8491 — where the encode time and bytes go (5.0.8490 device: encode=168,394 ms; field: 221 s), so the
                // dominant part is fixed at its source instead of guessed: books / pending graph / grade book, ms and KB.
                snapshotParts8491 = "books=${(booksAt8491 - encodeAt) / 1_000_000}ms/${(out[PERSIST_KEY]?.length ?: 0) / 1024}KB " +
                    "pending=${(pendAt8491 - booksAt8491) / 1_000_000}ms/${(out[PENDING_PERSIST_KEY]?.length ?: 0) / 1024}KB " +
                    "grades=${(gradesAt8491 - pendAt8491) / 1_000_000}ms/${(out[GRADES_KEY_8144]?.length ?: 0) / 1024}KB${if (gradesEncoded8418 != null) "(inLock)" else ""} " +
                    "receipts=${receipts.size} captureCpuMs9045=$snapshotCaptureCpuMs9045 edgeArrays9045(copied/reused)=$snapshotEdgeCopies9045"
                out
            } }   // V5.0.8813 — measured (JobCost8813)
            encode
        }
    }

    private fun memoryPressure8418(): String = try { com.lifecyclebot.engine.MemoryGuard7977.pressure8144().name } catch (_: Throwable) { "NORMAL" }

    /** Pure (V5.0.8418): encode the grade book under the lock (one copy) rather than detach-then-encode (two)? */
    internal fun snapshotEncodesInLock8418(pressure: String): Boolean = !pressure.equals("NORMAL", true)

    private fun durableCloseCommitLocked8325(receipt: String, additionalBlobs8372: Map<String, CharSequence> = emptyMap()): Boolean {
        // V5.0.8324 — never commit a snapshot of books that were not read from the store: a boot-replayed close racing the
        // store opening wrote the EMPTY ledger over the stored one (loaded is false until ensureLoaded has read it).
        if (!loaded) { inc("CORTEX_CLOSE_COMMIT_UNLOADED_REFUSED_8324"); return false }
        // V5.0.8818 §A_CLOSE_ALREADY_CARRIED_JOINS_IT — 494b46bb: 59 close commits in 65 min, each re-encoding the whole graph
        // (pending 9.9 MB, encode up to 240 s on a starved thread, 46.6 GB allocated while they ran), serialised on this lock.
        // Every snapshot already writes the receipt of every close graded in memory but not yet committed
        // (uncommittedCloseGrades8198), in the same transaction as the books holding its grade. A close that waited here
        // while the commit before it ran is usually already durable: commitOnce8090 would answer ALREADY_COMMITTED after a
        // full encode. Ask the store first (one indexed read) and skip the encode; a caller batch of extra blobs still commits.
        if (additionalBlobs8372.isEmpty() && LearningPersistence.receiptCommitted8818(receipt)) {
            closeCommitsJoined8818++
            inc("CORTEX_CLOSE_COMMIT_JOINED_8818")
            return true
        }
        closeCommitsEncoded8818++
        val encode = snapshotEncoder8386(periodic = false) ?: return false
        val blobs = HashMap(additionalBlobs8372)
        blobs.putAll(encode()) // the captured generation's receipts win over an older caller batch
        val dbAt = System.nanoTime()
        val committed = LearningPersistence.commitOnce8090(receipt, blobs)
        snapshotDbMs8386 = (System.nanoTime() - dbAt) / 1_000_000
        lastFullEncodeEndNanos9045 = System.nanoTime()   // V5.0.9045 — monotonic retry deadline
        return when (committed) {
            LearningPersistence.Commit8090.COMMITTED, LearningPersistence.Commit8090.ALREADY_COMMITTED -> true
            LearningPersistence.Commit8090.RETRY -> { inc("CORTEX_CLOSE_DURABLE_RETRY_8198"); false }
        }
    }
    private const val WF_REFRESH_MS_8144 = 30_000L
    private const val LOST_SWEEP_EVERY_MS_8144 = 120_000L
    private val gradeBook8144 = CortexGradeBook8144().also { b ->
        b.execOffset8187 = { l -> execOffsetByLane8187[l] ?: 0.0 }  // V5.0.8187
        b.runnerLane8322 = { false } // Legacy rows retain their original first-read objective; v2 uses each frozen target.
    }
    private val wfCache8144 = HashMap<String, Pair<Long, CortexWalkForward8144.Result8144>>()
    private val pendingCtx8144 = ConcurrentHashMap<String, DecisionCtx8144>()
    @Volatile private var lastLostSweepMs8144 = 0L

    /** The decision-time context of a grade key, frozen with the decision. */
    private class DecisionCtx8144(val timing: String, val costBand: String, val cohort: String, val latencyMeasured: Boolean, val executable: Boolean, val incumbent8506: Boolean? = null)

    private fun latencyMeasured8144(lane: String): Boolean =
        try { com.lifecyclebot.engine.truth.EntryChase7961.laneLatencyMs8094(lane) > 0L } catch (_: Throwable) { false }

    private fun runnerHorizon8144(lane: String): Boolean =
        (try { com.lifecyclebot.engine.TradeExitContract8077.runnerFromEntryLane8104(lane, false) } catch (_: Throwable) { false }) || isRunner(lane) ||
            LaneGradeHorizon8406.hourGraded8406(lane)   // V5.0.8406

    /** Cached decision facts only: an unsampled setup must not run or invent a Cortex voter prediction. */
    private fun playbookDecision8871(ts: TokenState, labelLane: String, admitted: Boolean, nowMs: Long,
                                     reason: String?): LanePlaybookDecision8871 {
        val lane = canon(labelLane)
        val opinion = try { SpecialistBrainBridge7542.cachedSnapshot7650(ts.mint)?.originalOpinions8522?.get(lane)
            ?.takeIf { it.authoritative } } catch (_: Throwable) { null }
        val executable = CortexLabelHygiene8144.counterfactualExecutable8372(admitted, reason,
            opinion?.eligible, opinion?.gradeable, opinion?.reason) &&
            CortexLabelHygiene8144.executableDecision8144(admitted, reason)
        val price = ts.lastPrice
        val registry = try { com.lifecyclebot.engine.truth.CanonicalPriceMarkRegistry6522.get(ts.mint) } catch (_: Throwable) { null }
        val priceAt = com.lifecyclebot.engine.ObservedPriceIdentity8871.observedAt(
            com.lifecyclebot.engine.ObservedPriceIdentity8871.Observation(ts.mint, price, ts.lastPriceUpdate), nowMs,
            registry?.let { com.lifecyclebot.engine.ObservedPriceIdentity8871.Observation(
                it.mint, it.priceUsd.value.toDouble(), it.timestampMs) })
        val stale = priceAt <= 0L || nowMs - priceAt !in 0L..MARK_STALE_MS
        val cohort = try { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.mcapBand(
            com.lifecyclebot.engine.truth.TrustedMcap8019.mcap8019(ts)) } catch (_: Throwable) { "UNK" }
        return LanePlaybookDecision8871("${ts.mint}|${labelLane.trim().uppercase()}|$nowMs", admitted, executable,
            stale, latencyMeasured8144(lane), cohort, CortexForwardEpoch8521.targetKind(lane), price, priceAt)
    }

    private fun decisionCtx8144(ts: TokenState, lane: String, admitted: Boolean, reason: String?, incumbent8506: Boolean? = null): DecisionCtx8144 {
        val timing = try { LanePlaybook7907.timingBandOf8094(ts) } catch (_: Throwable) { LanePlaybook7907.TIMING_UNKNOWN_8094 }
        val liq = if (ts.lastLiquidityUsd.isFinite() && ts.lastLiquidityUsd > 0.0) ts.lastLiquidityUsd else 0.0
        val cost = try {
            com.lifecyclebot.engine.truth.CostLedger7962.costOr7962(lane, Double.NaN, com.lifecyclebot.engine.truth.FieldManual7715.labelCostPct8534(5.0, liq, ts.mint).first) +   // V5.0.8534 — a label cost, never the unknown-depth guard
                com.lifecyclebot.engine.truth.EntryChase7961.lanePenaltyPct7961(lane)
        } catch (_: Throwable) { Double.NaN }
        val cohort = try {
            com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.mcapBand(com.lifecyclebot.engine.truth.TrustedMcap8019.mcap8019(ts))
        } catch (_: Throwable) { "UNK" }
        val native = try { SpecialistBrainBridge7542.cachedSnapshot7650(ts.mint)?.originalOpinions8522?.get(lane) } catch (_: Throwable) { null }
        val opinion8372 = native?.takeIf { it.authoritative }
        val nativeEligible8196 = opinion8372?.eligible
        // A specialist's judgement NO is an outcome we must learn from, not proof of an impossible fill.
        // Mandate, safety and missing-data refusals still cannot manufacture executable evidence.
        val executable8196 = CortexLabelHygiene8144.counterfactualExecutable8372(
            admitted, reason, nativeEligible8196, opinion8372?.gradeable, opinion8372?.reason,
        )
        com.lifecyclebot.engine.BotImprovementReport8168.noteCortex(lane, admitted, executable8196, reason)
        if (!executable8196) CortexLabelHygiene8144.unexecClass8291(admitted, reason, nativeEligible8196)?.let { inc("LABEL_UNEXEC_CLASS_8291_$it") }
        if (!admitted && nativeEligible8196 == false) inc(if (executable8196) "LABEL_NATIVE_NO_LEARNABLE_8372" else "LABEL_NATIVE_INELIGIBLE_OBSERVED_ONLY_8196")
        if (!admitted && nativeEligible8196 == null) inc("LABEL_NATIVE_ELIGIBILITY_UNVERIFIED_8196")
        return DecisionCtx8144(timing, CortexLabelHygiene8144.costBand8144(cost), cohort, latencyMeasured8144(lane), executable8196, incumbent8506)
    }

    /** Caller holds the lock. */
    private fun verdict8144(key: String, p: Pending, ctx: DecisionCtx8144?): CortexLabelHygiene8144.Verdict8144 =
        CortexLabelHygiene8144.Verdict8144(
            !p.a.staleMark && (ctx?.executable ?: (p.decisionReason8196 != null &&
                CortexLabelHygiene8144.executableDecision8144(p.legacyAdmitted, p.decisionReason8196))) &&
                CortexLabelHygiene8144.executableDecision8144(p.legacyAdmitted, p.decisionReason8196),
            CortexLabelHygiene8144.repeatInEpisode8144(p.legacyAdmitted, gradeBook8144.lastGradedAt(key), p.atMs),
        )

    private fun newDecision8144(id: String, key: String, p: Pending, ctx: DecisionCtx8144?, v: CortexLabelHygiene8144.Verdict8144) =
        CortexGradeRecord8144('D', id, key, p.atMs, p.a.lane, p.selected8153.ifBlank { p.setup7961 }.ifBlank { "-" }, p.a.regime.ifBlank { "-" },
            ctx?.timing ?: LanePlaybook7907.TIMING_UNKNOWN_8094, ctx?.costBand ?: "CUNK", ctx?.cohort ?: "UNK",
            p.a.bucket.ordinal, p.a.calibratedEdge, p.legacyAdmitted, v.executable, v.repeat)
            .also {
                it.incumbent8506 = ctx?.incumbent8506
                it.mode = p.decisionMode8196; it.lateRead8187 = p.lateRead8169; it.tailEv8324 = p.a.tailEv8324
                it.scoreVersion8372 = p.a.scoreVersion8372
                it.outcomeKind8394 = p.outcomeKind8394; it.outcomeDueAtMs8394 = p.outcomeDueAtMs8394
            }

    /** Caller holds the lock. File the original prediction and this source-stamped outcome; return its hygiene verdict. */
    private fun recordLabel8144(key: String, p: Pending, netPct: Double, grossPct: Double, latencyMeasured: Boolean,
                                proof8395: CortexOutcomeProof8395? = null): Pair<CortexLabelHygiene8144.Verdict8144, CortexOutcomeDisposition8395> {
        val ctx = p.context8372
        if (ctx != null) pendingCtx8144.remove(key, ctx)
        val id = "$key|${p.atMs}"
        // A decision swept as unresolved and labelled late keeps the verdict it was filed with.
        val existing = gradeBook8144.decision(id)
        val v = existing?.let { CortexLabelHygiene8144.Verdict8144(it.executable, it.repeat) } ?: verdict8144(key, p, ctx)
        if (existing == null) gradeBook8144.addDecision(newDecision8144(id, key, p, ctx, v))
        val now8395 = System.currentTimeMillis()
        val result = gradeBook8144.labelOutcome8395(id, netPct, grossPct,
            CortexLabelHygiene8144.executablePct8144(netPct, ctx?.latencyMeasured ?: latencyMeasured), true,
            proof8395?.horizonMs ?: 5 * 60_000L, proof8395?.observedAtMs ?: now8395, now8395, proof8395)
        return v to result
    }

    // ── V5.0.8153 — late first prices, observed-only revisions ──
    private const val OBSERVED_ONLY_MAX_8153 = 3_000
    /** "mint|LANE" -> decision time of the newest decision whose label was kept out of the books (observed record only). */
    private val observedOnly8153 = HashMap<String, Long>()

    /** Was the label of decision ([key], [atMs]) first priced late? Consumes the labeler's flag and files it on the record. */
    private fun lateFirstPrice8153(mint: String, labelLane: String, key: String, atMs: Long): Boolean {
        val late = try { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.lateFirstPrice8153(mint, labelLane, atMs) } catch (_: Throwable) { false }
        if (!late) return false
        synchronized(this) { gradeBook8144.markLateEntry8153("$key|$atMs") }
        return true
    }

    /** Caller holds the lock. */
    private fun noteObservedOnly8153(key: String, atMs: Long) {
        if (observedOnly8153.size >= OBSERVED_ONLY_MAX_8153) {
            val cutoff = System.currentTimeMillis() - GRADED_KEEP_MS_8013
            observedOnly8153.entries.removeIf { it.value < cutoff }
            if (observedOnly8153.size >= OBSERVED_ONLY_MAX_8153) observedOnly8153.entries.minByOrNull { it.value }?.key?.let { observedOnly8153.remove(it) }
        }
        observedOnly8153[key] = atMs
    }

    /**
     * Caller holds the lock. The labeler revises the observation it holds for [key] — after a hygiene-excluded label that
     * is the excluded decision, NOT the older graded decision still retained under the same key. Until 8153 its revisions
     * (a repeat refusal's run) re-graded that older decision's books; now they move the excluded decision's observed record.
     */
    private fun observedOnlyNewer8153(key: String): Boolean {
        val at = observedOnly8153[key] ?: return false
        return at > (graded8006[key]?.atMs ?: Long.MIN_VALUE)
    }

    /** Caller holds the lock. */
    private fun reviseObservedOnly8153(key: String, newNet: Double, newGross: Double) {
        val at = observedOnly8153[key] ?: return
        if (gradeBook8144.label("$key|$at", newNet, newGross, Double.NaN, false)) inc("REVISION_OBSERVED_ONLY_8153")
    }

    /** Missing outcomes become unresolved only after this decision's frozen horizon and source-mark grace. */
    private fun sweepLost8144(nowMs: Long) {
        if (nowMs - lastLostSweepMs8144 < LOST_SWEEP_EVERY_MS_8144) return
        lastLostSweepMs8144 = nowMs
        synchronized(this) {
            for ((k, p) in pending.entries) {
                val lostAfter8521 = maxOf(p.atMs + CortexLabelHygiene8144.LOST_AFTER_MS_8144,
                    CortexForwardEpoch8521.targetDeadlineMs(p.outcomeKind8394, p.atMs))
                if (nowMs < lostAfter8521) continue
                val id = "$k|${p.atMs}"
                if (gradeBook8144.decision(id) != null) continue
                val ctx = p.context8372
                if (gradeBook8144.addDecision(newDecision8144(id, k, p, ctx, verdict8144(k, p, ctx))) && gradeBook8144.markLost(id)) inc("LABEL_UNRESOLVED_8144")
            }
            if (pendingCtx8144.size > MAX_PENDING) pendingCtx8144.keys.removeIf { !pending.containsKey(it) }
        }
    }

    /** Caller holds the lock. Walk-forward result of [lane] (x [setup]) STRONG executable records, refreshed every 30 s. */
    private fun walkForward8144(lane: String, setup: String?): CortexWalkForward8144.Result8144 {
        val ck = "$lane|${setup ?: "*"}"
        val now = System.currentTimeMillis()
        wfCache8144[ck]?.let { (at, cached) -> if (now - at in 0L until WF_REFRESH_MS_8144) return cached }
        val strong = CortexScoreboard7885.Bucket.STRONG.ordinal
        val rivals = listOf(CortexScoreboard7885.Bucket.NEUTRAL.ordinal, CortexScoreboard7885.Bucket.REFUSE.ordinal).map { b ->
            gradeBook8144.executableTimed8196(lane, setup, b) to gradeBook8144.resolvedShare(lane, b, setup)
        }
        val result = CortexWalkForward8144.promoteTimed8196(gradeBook8144.executableTimed8196(lane, setup, strong), rivals, gradeBook8144.resolvedShare(lane, strong, setup))
        if (wfCache8144.size > 400) wfCache8144.clear()
        wfCache8144[ck] = now to result
        return result
    }

    /** V5.0.8188 — the walk-forward result of [lane] (x [setup]) for LiveRiskPolicy7807's size-up proof; null on a fault. */
    fun walkForwardResult8188(lane: String, setup: String? = null): CortexWalkForward8144.Result8144? =
        try { ensureLoaded(); synchronized(this) { walkForward8144(canon(lane), setup) } } catch (_: Throwable) { null }

    /**
     * Caller holds the lock. [labelFraction] after its realised cap ([realisedCapped], CortexRealisedAuthority8136) and the
     * walk-forward cap of this lane (or lane x [setup], whose own realised closes cap it too). Only lowers.
     */
    private fun walkForwardCapped8144(lane: String, setup: String?, labelFraction: Double, realisedCapped: Double): Double {
        if (!(realisedCapped > 0.0)) return 0.0
        val wf = walkForward8144(lane, setup)
        // V5.0.8153 — the lane (not only a setup cell) answers to its owner-routed realised STRONG closes in this mode, and a
        // cohort whose closes shrink a staked wallet holds nothing (LearningEntryTruth8153.realisedEvidenceCap8153).
        val cellRealised = ownerRealisedCap8153(lane, setup)
        val out = CortexWalkForward8144.compose8144(labelFraction, realisedCapped, minOf(CortexWalkForward8144.authorityCap8144(wf), cellRealised))
        if (out < realisedCapped) inc(if (out <= 0.0) "AUTHORITY_DENIED_8144_${wf.verdict.name}" else "AUTHORITY_CAPPED_8144_${wf.verdict.name}")
        return out
    }

    /** Caller holds the lock. V5.0.8153 — the realised-evidence ceiling of [lane] (x [setup]) STRONG closes, owner-routed, this mode only. */
    private fun ownerRealisedCap8153(lane: String, setup: String?): Double =
        LearningEntryTruth8153.realisedEvidenceCap8153(gradeBook8144.realisedSeries(lane, setup, CortexScoreboard7885.Bucket.STRONG.ordinal, accountMode8077()))

    /**
     * Caller holds the lock. V5.0.8153 — the STRONG-side authority this lane actually holds (label fraction x realised cap x
     * walk-forward x owner-routed realised evidence), computed without touching the action counters: what the screens show.
     */
    private fun heldFraction8153(lane: String): Double = authorityFraction8366(lane)  // V5.0.8366 — the one walk-forward test

    /** Caller holds the lock. The pre-8366 held fraction (label x realised x walk-forward x owner-realised): display only. */
    private fun heldFractionLegacy8366(lane: String): Double {
        val f = board.fractionFor7955(lane, accountMode8077())
        if (!(f > 0.0) || calibration.suspends8372(lane, MIN_CONSISTENT_SLOPE, executableOffset8187(lane))) return 0.0
        val s = board.realized["${accountMode8077()}|$lane"]?.getOrNull(CortexScoreboard7885.Bucket.STRONG.ordinal)
        val rc = CortexRealisedAuthority8136.cappedFraction8136(f, s?.n ?: 0.0, s?.mean() ?: 0.0,
            if (s != null && s.n > 1.0) kotlin.math.sqrt(s.variance() / s.n) else Double.POSITIVE_INFINITY)
        if (!(rc > 0.0)) return 0.0
        return CortexWalkForward8144.compose8144(f, rc, minOf(CortexWalkForward8144.authorityCap8144(walkForward8144(lane, null)), ownerRealisedCap8153(lane, null)))
    }

    /** Caller holds the lock. First sight never fires on a lane whose STRONG closes lost, or whose STRONG reads trail a rival. */
    private fun firstSightBarred8144(lane: String): Boolean {
        // The same completed current-verdict proof governs a probe and an overrule. An insufficient sample can still
        // use FirstSight's existing bounded exploration, but a completed losing / inverted proof cannot be bypassed.
        val (rn, rm) = realisedStrong8366(lane)
        val r = authorityTest8366(lane)
        return CortexAuthority8366.revokes8366(rn, rm) ||
            (r.verdict != CortexAuthority8366.Verdict8366.INSUFFICIENT_OOS && r.verdict != CortexAuthority8366.Verdict8366.GRANTED &&
                r.verdict != CortexAuthority8366.Verdict8366.RAMP_8399)   // V5.0.8399 — a ramping lane is not a completed losing proof
    }

    /** Caller holds the lock. The pre-8366 first-sight bar (8136 realised denial or 8144 INVERTED_OOS): display only. */
    private fun firstSightBarredLegacy8366(lane: String): Boolean {
        val s = board.realized["${accountMode8077()}|$lane"]?.getOrNull(CortexScoreboard7885.Bucket.STRONG.ordinal)
        val denied = s != null && CortexRealisedAuthority8136.verdict8136(s.n, s.mean(),
            if (s.n > 1.0) kotlin.math.sqrt(s.variance() / s.n) else Double.POSITIVE_INFINITY) == CortexRealisedAuthority8136.Verdict8136.DENIED_REALISED_NEGATIVE
        return denied || walkForward8144(lane, null).verdict == CortexWalkForward8144.Verdict8144.INVERTED_OOS
    }

    /**
     * V5.0.8200 §THE_LOCKED_DOOR. 5.0.8199 live (40 min): FDG 0 allowed / 7,004 refused, 3,849 of them on lane-wide or
     * cell loss records (STAGE_PROVEN_LOSING 2,251) while this lane's STRONG reads graded positive on executable-net labels
     * (MOONSHOT n91 +37%, SHITCOIN n93 +26%, EXPRESS n99 +21%). The overrule authority waits for realised STRONG closes,
     * which a book that never trades can never earn. The STRONG read on THIS candidate is candidate-specific evidence:
     * returned as the lane's STRONG executable-net record for CandidateAdmission8136 to weigh at its own margins.
     * Null unless the read is fresh STRONG, the coin is not hard-blocked or a Mayhem coin, and the lane is calibrated,
     * not inverted and not barred (STRONG closes lost or STRONG trails a rival out of sample).
     */
    fun strongCohortEvidence8200(ts: TokenState, laneRaw: String): com.lifecyclebot.engine.truth.CandidateAdmission8136.Evidence8136? {
        if (operatorDecision8522(ts.mint, laneRaw, ts) != null) return nullWhy8201("OPERATOR_OVERRIDE_8522")
        try {
            CortexAudit8169.call("STRONG_COHORT_8200")
            val a = cachedOrSchedule(ts, laneRaw) ?: return nullWhy8201("NO_ASSESSMENT")
            if (a.bucket != CortexScoreboard7885.Bucket.STRONG) return nullWhy8201("NOT_STRONG")
            if (a.staleMark) return nullWhy8201("STALE_MARK")
            if (ts.safety.tier == com.lifecyclebot.engine.SafetyTier.HARD_BLOCK) return nullWhy8201("HARD_BLOCK")
            if (com.lifecyclebot.engine.MayhemMode7943.liveRefusal(ts) != null) return nullWhy8201("MAYHEM")
            // V5.0.8366 §ONE_AUTHORITY_TEST — the door opens on the one walk-forward test (calibrated, OOS rank IC > 0, OOS top
            // minus bottom > cost, top > 0, 100+ OOS rows, not revoked by 20+ losing realised closes); the evidence offered is
            // the OOS TOP-bucket record (net executable, out of sample). The pre-8366 doors are counted for display.
            val st = synchronized(this) {
                strongDoorLegacy8366(a)?.let { inc("STRONG_COHORT_LEGACY_8366_$it") }
                if (!(authorityFraction8366(a.lane) > 0.0)) nullWhy8201<CortexWalkForward8144.Stat8144>("AUTHORITY_8366_${authorityCode8366(a.lane)}")
                else authorityTest8366(a.lane).let { r -> CortexWalkForward8144.Stat8144(r.topN, r.topMean, r.topSe) }
            } ?: return null
            if (st.n <= 0 || !st.mean.isFinite()) return nullWhy8201("NO_EXECUTABLE_COHORT")
            inc("STRONG_COHORT_OFFERED_8200")
            return com.lifecyclebot.engine.truth.CandidateAdmission8136.Evidence8136(
                com.lifecyclebot.engine.truth.CandidateAdmission8136.KIND_CORTEX_8200, "STRONG@${a.lane}", st.n, st.mean, st.se, netOfCost = true,
            )
        } catch (_: Throwable) { return nullWhy8201("EXCEPTION") }
    }

    /** Caller holds the lock. V5.0.8366 — which pre-8366 door would have shut [a]'s STRONG cohort (null = open): display only. */
    private fun strongDoorLegacy8366(a: Assessment): String? {
        if (calibration.suspends8322(a.lane, MIN_CONSISTENT_SLOPE)) return "UNCALIBRATED"
        if (board.inverted7948(a.lane, accountMode8077())) return "INVERTED"
        if (firstSightBarredLegacy8366(a.lane)) return "BARRED"
        val series = gradeBook8144.executableSeries(a.lane, null, CortexScoreboard7885.Bucket.STRONG.ordinal)
        val wf = walkForward8144(a.lane, null)
        if (!wf.validated) return "NOT_WALK_FORWARD_VALIDATED_${wf.verdict.name}"
        val tail8322 = if (runnerHorizon8144(a.lane)) CortexTailDoor8322.read8322(series) else null
        if (tail8322 != null) return if (tail8322.open) null else "TAIL_${tail8322.why}_8322"
        return if (!(CortexWalkForward8144.median8238(series) > 0.0)) "MEDIAN_NOT_POSITIVE" else null
    }

    /**
     * V5.0.8201 — why a STRONG cohort read was NOT offered as admission evidence, by name (STRONG_COHORT_NULL_8201_<why>):
     * 5.0.8200 shipped the read and still allowed nothing, with no record of which door was shut. Returns null.
     */
    private fun <T> nullWhy8201(why: String): T? {
        inc("STRONG_COHORT_NULL_8201_$why")
        return null
    }

    /** Async (pool): a Cortex-bound position opens its trade record under the entry's exact grade key. */
    private fun openTrade8144(positionId: String, mint: String, mode: String, a: Assessment, openedAtMs: Long) {
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[mint] } catch (_: Throwable) { null }
        val ctx = ts?.let { decisionCtx8144(it, a.lane, true, null) }
        // V5.0.8153 — the sealed entry identity's setup, else the decision's selected setup, else the classifier now: a later
        // relabel of the token never re-keys the trade.
        val sealed8153 = try { com.lifecyclebot.engine.truth.AateEntryIdentityBook8136.identity8136(positionId) } catch (_: Throwable) { null }
        val (setup, src8153) = LearningEntryTruth8153.entrySetup8153(
            sealed8153?.takeIf { it.mode.equals(mode, true) && it.mint == mint }?.exactSetup, pending["$mint|${a.lane}"]?.selected8153
        ) { ts?.let { t -> try { LanePlaybook7907.selectedSetup8094(t, a.lane, System.currentTimeMillis()) } catch (_: Throwable) { null } } }
        inc("TRADE_SETUP_FROM_${src8153.name}_8153")
        val r = CortexGradeRecord8144('T', positionId, "$mint|${a.lane}", openedAtMs, a.lane, setup, a.regime.ifBlank { "-" },
            ctx?.timing ?: LanePlaybook7907.TIMING_UNKNOWN_8094, ctx?.costBand ?: "CUNK", ctx?.cohort ?: "UNK",
            a.bucket.ordinal, a.calibratedEdge, true, true, false)
        r.mode = mode
        r.scoreVersion8372 = a.scoreVersion8372
        synchronized(this) { if (gradeBook8144.openTrade(r)) inc("TRADE_RECORD_OPENED_8144_$mode") }
    }

    /** Caller holds the lock. The close returns to the strategy that owned the trade (sealed identity first). */
    private fun routeRealised8144(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope, mode: String, a: Assessment,
                                  sealed: com.lifecyclebot.engine.truth.AateEntryIdentity8136?, snapshotTag: String?) {
        val trade = gradeBook8144.trade(env.positionId) ?: run {
            inc("REALISED_NO_TRADE_RECORD_8144")
            // V5.0.8153 — the trade record never opened (dropped async job, pre-8146 position): file it from the entry read
            // so the sealed owner still gets its whole-position outcome.
            val r = CortexGradeRecord8144('T', env.positionId, "${env.mint}|${a.lane}", a.atMs, a.lane, "", a.regime.ifBlank { "-" },
                LanePlaybook7907.TIMING_UNKNOWN_8094, "CUNK", "UNK", a.bucket.ordinal, a.calibratedEdge, true, true, false)
            r.mode = mode
            r.scoreVersion8372 = a.scoreVersion8372
            if (!gradeBook8144.openTrade(r)) return
            inc("TRADE_RECORD_FILED_AT_CLOSE_8153")
            r
        }
        val owner = CortexOutcomeRoute8144.owner8144(mode, env.mint, sealed?.mode, sealed?.mint, sealed?.ownerLane, sealed?.exactSetup,
            snapshotTag, trade.lane.ifBlank { a.lane }, trade.setup)
        if (gradeBook8144.closeTrade(env.positionId, owner, env.realizedReturnPct) == null) return
        inc("REALISED_ROUTED_8144_${owner.attribution.name}")
        if (owner.mismatch) inc("REALISED_OWNER_DIFFERS_FROM_ENTRY_8144")
    }

    /**
     * Caller holds the lock. V5.0.8153 — an eligible close with no bound entry read: its sealed owner (else the entry
     * snapshot's setup on the close lane) gets the whole-position outcome on the realised book, under no verdict bucket.
     */
    private fun fileUnboundClose8153(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope, mode: String,
                                     sealed: com.lifecyclebot.engine.truth.AateEntryIdentity8136?, snapshotTag: String?): Boolean {
        gradeBook8144.trade(env.positionId)?.let { stored ->
            val owner = LearningEntryTruth8153.restoredTradeOwner8521(stored, env.positionId, env.mint, mode,
                sealed?.mode, sealed?.mint, sealed?.ownerLane, sealed?.exactSetup, snapshotTag) ?: return false
            if (gradeBook8144.closeTrade(env.positionId, owner, env.realizedReturnPct) == null) return false
            if (stored.bucket in CortexScoreboard7885.Bucket.values().indices) {
                board.recordRealized(mode, stored.lane, CortexScoreboard7885.Bucket.values()[stored.bucket], env.realizedReturnPct)
            }
            inc("REALIZED_RESTORED_TRADE_CLOSED_8521")
            return true
        }
        // V5.0.8169 — a close finalized before this process (the bootstrap replays every historical close: 8168 filed 1,345
        // in 9 minutes) is counted apart; the book takes it only if it is newer than the book's oldest trade (openTrade).
        if (env.atMs in 1 until loadedAtMs8169) inc("REALIZED_REPLAYED_8169")
        val (r, owner) = LearningEntryTruth8153.unboundTrade8153(env.positionId, env.mint, mode, env.atMs - env.holdingTimeMs.coerceAtLeast(0L),
            canon(env.lane), sealed?.mode, sealed?.mint, sealed?.ownerLane, sealed?.exactSetup, snapshotTag) ?: run { inc("REALIZED_UNBOUND_NO_OWNER_8153"); return false }
        if (!gradeBook8144.openTrade(r)) { inc("REALIZED_UNBOUND_OLDER_THAN_BOOK_8169"); return false }
        if (gradeBook8144.closeTrade(env.positionId, owner, env.realizedReturnPct) != null) { inc("REALIZED_UNBOUND_FILED_8153_${owner.attribution.name}"); return true }
        return false
    }

    /** Caller holds the lock. V5.0.8187 — "~raw+X%" when a tradeable cohort's stored mean differs from its capped read. */
    private fun rawExec8187(lane: String, bucket: Int, robustMean: Double): String {
        if (!robustMean.isFinite()) return ""
        val raw = CortexWalkForward8144.stat8144(gradeBook8144.executableSeriesRaw8187(lane, bucket))
        return if (raw.n > 0 && kotlin.math.abs(raw.mean - robustMean) > 0.05) "~raw${"%+.1f".format(raw.mean)}%" else ""
    }

    /** Caller holds the lock. V5.0.8187 — an observed cohort read through the label cap, with the raw mean beside when they differ. */
    private fun fObs8187(lane: String, bucket: Int): String {
        val robust = CortexWalkForward8144.stat8144(gradeBook8144.observedSeries(lane, bucket))
        if (robust.n == 0) return "-"
        val raw = CortexWalkForward8144.stat8144(gradeBook8144.observedSeriesRaw8187(lane, bucket))
        return "n${robust.n}/${"%+.1f".format(robust.mean)}%" + if (kotlin.math.abs(raw.mean - robust.mean) > 0.05) "~raw${"%+.1f".format(raw.mean)}%" else ""
    }

    /** Caller holds the lock. Per lane: observed (raw) vs executable (hygiene) STRONG / REFUSE means, resolved shares, verdict. */
    private fun gradeLine8144(): String {
        val s = CortexScoreboard7885.Bucket.STRONG.ordinal; val r = CortexScoreboard7885.Bucket.REFUSE.ordinal
        fun f(xs: List<Double>): String = CortexWalkForward8144.stat8144(xs).let { if (it.n == 0) "-" else "n${it.n}/${"%+.1f".format(it.mean)}%" }
        val lanes = board.books.entries.sortedByDescending { it.value.byBucket.sumOf { b -> b.n } }.take(5).map { it.key }
        return "decisions=${gradeBook8144.size()} trades=${gradeBook8144.tradeCount()} " +
            "objective8322[runner lanes graded on hold-window revision, raw] clampedLegacy8322=${gradeBook8144.clampedLegacy8322()} flat8322=${gradeBook8144.flat8322()} " +
            lanes.joinToString(" · ") { lane ->
            "$lane obs[S=${fObs8187(lane, s)} R=${fObs8187(lane, r)}] " +
                "exec[S=${f(gradeBook8144.executableSeries(lane, null, s))} R=${f(gradeBook8144.executableSeries(lane, null, r))}] " +
                "resolved[S=${"%.2f".format(gradeBook8144.resolvedShare(lane, s))} R=${"%.2f".format(gradeBook8144.resolvedShare(lane, r))}] " +
                "realised8153[S=${f(gradeBook8144.realisedSeries(lane, null, s, accountMode8077()))} all=${f(gradeBook8144.realisedSeries(lane, null, null, accountMode8077()))} " +
                "obj=${LearningObjective8153.score8153(gradeBook8144.realisedSeries(lane, null, null, accountMode8077())).compact()}] " +
                "wf=${walkForward8144(lane, null).compact()}"
        }
    }

    // ── veto audit (Constitution Phase 3): every existing refusal, graded ──
    //
    // The stack's scattered vetoes each name a reason; the forward label of the
    // candidate they refused shows whether that rule refused losers or winners.
    // A rule whose refused set is PROVEN positive (n >= 40, mean - SE > +2%) is
    // flagged as refusing winners. Nothing is relaxed automatically: this is the
    // evidence for moving each veto into the Constitution or retiring it.
    private val vetoBook = HashMap<String, CortexLedger7885.Stat>()

    /**
     * V5.0.7961 — verdict x setup. Each graded decision also books its 5-minute net into
     * "lane|bucket|setup" (setup = LanePlaybook7907 at the decision). 5.0.7958: MOONSHOT's
     * refuse bucket read n63 -5.0% while its LAUNCH_LADDER_PROVEN setup read n109 +12.9%;
     * C3 refused every candidate in the bucket whatever setup fired. The joint cell decides.
     */
    private val jointBook7961 = HashMap<String, CortexLedger7885.Stat>()
    private val jointGenerations8372 = HashMap<String, Long>()
    private var jointNextGeneration8372 = 1L
    private data class JointContribution8372(val key: String, val generation: Long, val scale: Double)

    /** A delayed revision belongs to the original cell instance, not a new cell under the same name. */
    private fun jointStatForGrade8372(key: String, allowEvict: Boolean): CortexLedger7885.Stat? {
        jointBook7961[key]?.let { st ->
            jointGenerations8372.getOrPut(key) { jointNextGeneration8372++ }
            return st
        }
        if (jointBook7961.size >= 600) {
            if (!allowEvict) return null
            jointBook7961.entries.minByOrNull { it.value.n }?.key?.let { old ->
                jointBook7961.remove(old); jointGenerations8372.remove(old)
            }
        }
        return CortexLedger7885.labelStat8187().also {
            jointBook7961[key] = it; jointGenerations8372[key] = jointNextGeneration8372++
        }
    }

    private fun restoreJointGenerations8372(root: org.json.JSONObject) {
        root.optJSONObject("jointGeneration8372")?.let { generations ->
            for (key in generations.keys()) {
                val generation = generations.optLong(key)
                if (generation > 0L && jointBook7961.containsKey(key)) jointGenerations8372.putIfAbsent(key, generation)
            }
        }
        jointNextGeneration8372 = maxOf(jointNextGeneration8372, root.optLong("jointNext8372", 1L),
            (jointGenerations8372.values.maxOrNull() ?: 0L) + 1L)
    }
    private const val JOINT_MIN_N_7961 = 30.0
    private const val JOINT_MARGIN_PCT_7961 = 2.0

    fun jointKey7961(lane: String, bucket: CortexScoreboard7885.Bucket, setup: String): String = "$lane|${bucket.name}|$setup"

    /** V5.0.8083 — the Cortex's graduated authority on one lane x setup cell, with its evidence. */
    data class CellAuthority8083(val fraction: Double, val n: Double, val mean: Double, val se: Double, val baseline: Double)

    /**
     * V5.0.8372 — the same current-verdict authority test, scoped to this candidate's lane x setup. The historical
     * joint book remains diagnostic; it cannot grant an alternative exception when the frozen STRONG cohort loses.
     * A setup alone retains the existing partial-authority ceiling. Caller holds the lock.
     */
    private fun setupCellAuthority8083(lane: String, setup: String): CellAuthority8083? {
        val proof = authorityTest8366(lane, setup)
        val (n, mean) = realisedStrong8366(lane)
        val f = CortexAuthority8366.authority8366(proof,
            calibration.uncalibrated8372(lane, executableOffset8187(lane)), n, mean)
        if (!(f > 0.0)) return null
        return CellAuthority8083(f.coerceAtMost(CortexScoreboard7885.GRAD_PARTIAL_CAP_7955),
            proof.topN.toDouble(), proof.topMean, proof.topSe, proof.bottomMean)
    }

    /** Pure: a joint cell proven to pay (n >= 30, mean - SE > +2% net). */
    fun jointProvenPositive7961(st: CortexLedger7885.Stat?): Boolean {
        if (st == null || st.n < JOINT_MIN_N_7961) return false
        val se = kotlin.math.sqrt(st.variance() / st.n)
        return st.mean() - se > JOINT_MARGIN_PCT_7961
    }

    /**
     * V5.0.8082 §SETUP_DEAD_EARLY (operator: stop flogging a dead horse). A lane's setup whose OWN recent record under
     * this verdict is proven losing (n >= 12 of its last ~100 grades, mean + SE < -2% net) is refused for this lane:
     * the lane keeps trading its other setups (an inner-lane pivot, not a lane switch, not a smaller bet). Refused
     * candidates are still forward-graded into the same cell, so a setup that starts paying again lifts itself.
     */
    private const val JOINT_DEAD_MIN_N_8082 = 12.0

    fun jointProvenDead8082(st: CortexLedger7885.Stat?): Boolean {
        if (st == null || st.n < JOINT_DEAD_MIN_N_8082) return false
        val se = kotlin.math.sqrt(st.variance() / st.n)
        return se.isFinite() && st.mean() + se < -JOINT_MARGIN_PCT_7961
    }

    /** "lane|bucket|setup n/mean" for the scoreboard: the strongest proven cells. */
    private fun jointLine7961(): String = synchronized(this) {
        jointBook7961.entries.filter { it.value.n >= 10.0 }.sortedByDescending { it.value.mean() }.take(6)
            .joinToString(" · ") { (k, st) -> "$k ${CortexLedger7885.fmt8187(st)}${if (jointProvenPositive7961(st)) " PROVEN" else ""}" }  // V5.0.8187 — robust (raw beside)
            .ifBlank { "-" }
    }

    /**
     * V5.0.7953 — a refusal rule whose own refused candidates are proven to win
     * (veto audit: 40+ graded, mean minus one standard error above +2% net) stops
     * refusing live. 5.0.7951: PLAYBOOK_SETUP_PROVEN_LOSING refused 252 SHITCOIN
     * launch-ladder candidates whose forward return was +16.7% (n=40) — the audit
     * printed REFUSING_WINNERS and nothing acted on it.
     */
    private fun vetoRefusesWinners7953(reason: String): Boolean {
        ensureLoaded()
        CortexAudit8169.call("VETO_AUDIT")  // V5.0.8169
        val st = synchronized(this) { vetoBook[vetoRuleOf(reason)] } ?: return false
        if (st.n < 40.0) return false
        val se = kotlin.math.sqrt(st.variance() / st.n)
        val retired = st.mean() - se > 2.0 && vetoRobustProof8185(st)  // V5.0.8185
        if (retired) inc("VETO_RETIRED_7953_${vetoRuleOf(reason)}")
        return retired
    }

    /**
     * V5.0.8006 — [vetoRefusesWinners7953] read in the lane the refusal is about: the lane's own
     * record of the rule decides once it has 40 graded refusals, the all-lane record before that.
     */
    fun vetoRefusesWinners8006(reason: String, lane: String): Boolean {
        if (lane.isBlank() || nativeOwnsSelection8506(lane)) return false
        ensureLoaded()
        CortexAudit8169.call("VETO_AUDIT")  // V5.0.8169
        val rule = vetoRuleOf(reason)
        val l = canon(lane)
        val own = synchronized(this) { vetoBook[vetoLaneKey8006(rule, l)] }
        if (own != null && own.n >= 40.0) {
            val retired = vetoProvenWinners8006(own)
            if (retired) inc("VETO_RETIRED_8006_${rule}@$l")
            return retired
        }
        return l !in LanePlaybook7907.menuLanes8383() && vetoRefusesWinners7953(reason)
    }

    /**
     * V5.0.8365 — FdgGate8365: an 8114 evidence door is demoted to advisory when its own lane record of refused candidates
     * holds 100+ graded refusals that proved winners (vetoProvenWinners8006: mean - SE above +2 % net, robust read).
     */
    fun vetoRetiresAt100_8365(reason: String, lane: String): Boolean {
        if (lane.isBlank() || nativeOwnsSelection8506(lane)) return false
        ensureLoaded()
        return synchronized(this) {
            val st = vetoBook[vetoLaneKey8006(vetoRuleOf(reason), canon(lane))] ?: return@synchronized false
            com.lifecyclebot.engine.truth.FdgGate8365.vetoDemotes8365(st.n, vetoProvenWinners8006(st))
        }
    }

    /** A lane-specific refusal can retire only on that lane's own consistent outcome book. */
    fun ownLaneVetoRefusesWinners8076(reason: String, lane: String): Boolean {
        if (lane.isBlank() || nativeOwnsSelection8506(lane)) return false
        ensureLoaded()
        CortexAudit8169.call("VETO_AUDIT")  // V5.0.8169
        return synchronized(this) {
            val st = vetoBook[vetoLaneKey8006(vetoRuleOf(reason), canon(lane))] ?: return@synchronized false
            CortexLedger7885.validHiveBin8076(doubleArrayOf(st.n, st.sum, st.sumSq, st.wins, st.runners)) &&
                vetoProvenWinners8006(st)
        }
    }

    /** Pure. V5.0.8006 — refused candidates proven to win: 40+ graded, mean minus one SE above +2% net. */
    fun vetoProvenWinners8006(st: CortexLedger7885.Stat?): Boolean {
        if (st == null || st.n < 40.0) return false
        return st.mean() - kotlin.math.sqrt(st.variance() / st.n) > 2.0 && vetoRobustProof8185(st)  // V5.0.8185
    }

    /**
     * Pure. V5.0.8185 §ROBUST_LABEL_READ — the veto book's refused winners must also be proven on a winsorised read:
     * 5.0.8175's NATIVE_MCAP_TOO_HIGH n141 / +802.9% rested on $1M+ coins labelled at 100x+ inside minutes (a basis
     * error 8180 stopped booking). Stored aggregates are kept; only the read is robust (RobustLabelRead8185).
     */
    fun vetoRobustProof8185(st: CortexLedger7885.Stat?): Boolean {
        if (st == null) return false
        // V5.0.8324 §TAIL_AWARE_VETO_AUDIT — a refused set whose winners are a REAL tail (3+ runners, plausible or chain-witnessed:
        // CortexLedger7885.Stat.tailReal8322) is proven on its raw read: the winsorised lower bound of a tail pond is far below
        // its mean by construction (5.0.8321 NATIVE_THRESHOLD_FAIL_SCORE@SHITCOIN n20 +60.0%~raw+667.7% could never retire).
        // The caller still needs n >= 40 and mean - SE > +2% on that same read; the 8175 basis-error shape stays bounded.
        // V5.0.8325 — withdrawn: a veto retired on a raw tail read admitted live entries on tail evidence alone. The winsorised
        // proof binds again (the raw tail is shown in the veto audit line; it supports nothing live by itself).
        return com.lifecyclebot.engine.truth.RobustLabelRead8185.robustWinnersProven8185(st.n, st.sum, st.sumSq, st.wins, st.variance())
    }

    private fun vetoLaneKey8006(rule: String, lane: String) = "$rule@$lane"

    /**
     * Caller holds the lock. V5.0.8187 — the per-label cap of decision [p] under [key]: its grade record's cap band
     * (RobustLabelRead8185.capForKey8185: the $1M+ band reads at a 4x, every other cohort at an 11x).
     */
    private fun labelCapFor8187(key: String, p: Pending): Double =
        com.lifecyclebot.engine.truth.RobustLabelRead8185.capForKey8185(gradeBook8144.decision("$key|${p.atMs}")?.cohort.orEmpty())

    // ── V5.0.8006 — progressive revision of graded decisions ──
    //
    // The forward labeler revises a 5-minute label at 15 m, 30 m, 1 h, 4 h, 8 h, 12 h and 24 h
    // while the coin lives (7997). The Cortex graded once at 5 minutes and never heard again, so
    // every voter, the scoreboard buckets, the veto audit and the setup×verdict book learned what
    // a coin did in its first five minutes. Graded decisions are kept (bounded; the weakest
    // decisions age out without selecting by outcome) and revisions retain their original weight.
    private class Graded8006(
        val p: Pending, val trace: CortexLedger7885.GradeTrace8006, var net: Double, var gross: Double, val atMs: Long,
        val bookScales: DoubleArray? = null, val auxScales: DoubleArray? = null,
        /** V5.0.8322 — the calibration grade's decay stamp, so a runner lane's hold-window revision re-calibrates it. */
        val calStamp8322: Double = Double.NaN,
    ) {
        /** V5.0.8324 — the booked label was chain-witnessed (the revision replaces it with its own provenance). */
        @Volatile var witnessed8324: Boolean = false
        var jointTrace8372: List<JointContribution8372> = emptyList()
    }
    private val graded8006 = HashMap<String, Graded8006>()
    private val traceArchive8372 = CortexTraceArchive8372()
    private const val MAX_GRADED_8006 = 600
    private const val GRADED_PERSIST_MAX_8013 = MAX_GRADED_8006
    private const val GRADED_KEEP_MS_8013 = 7L * 24L * 3_600_000L + 10L * 60_000L
    private val revised8006 = java.util.concurrent.atomic.AtomicLong(0)
    private val revisedUp8006 = java.util.concurrent.atomic.AtomicLong(0)

    private fun retain8006(key: String, p: Pending, trace: CortexLedger7885.GradeTrace8006, net: Double, gross: Double, bookScales: DoubleArray?, auxScales: DoubleArray?,
                           calStamp8322: Double = Double.NaN) {
        if (graded8006.size >= MAX_GRADED_8006) {
            val cutoff = System.currentTimeMillis() - GRADED_KEEP_MS_8013
            graded8006.entries.removeIf { it.value.atMs < cutoff }
            if (graded8006.size >= MAX_GRADED_8006) evictPastHorizon8324(System.currentTimeMillis())
            if (graded8006.size >= MAX_GRADED_8006) graded8006.entries.minByOrNull { it.value.atMs }?.let { old ->
                archiveGraded8372(old.key, old.value, System.currentTimeMillis())
                graded8006.remove(old.key)
            }
        }
        graded8006[key] = Graded8006(p, trace, net, gross, p.atMs, bookScales, auxScales, calStamp8322)
    }

    private fun archiveGraded8372(id: String, g: Graded8006, nowMs: Long) {
        val dict = LinkedHashMap<String, Int>()
        val row = encodeGraded8372(id, g, dict)
        val payload = org.json.JSONObject().put("dict", org.json.JSONArray(dict.keys.toList())).put("row", row).toString()
        if (!traceArchive8372.put(id, g.atMs, g.atMs + GRADED_KEEP_MS_8013, payload, nowMs)) inc("TRACE_ARCHIVE_CAPACITY_8372")
    }

    /** Decode only the one exact old episode being revised; cold traces never re-enter the hot cache en masse. */
    private fun gradedTrace8372(id: String, nowMs: Long = System.currentTimeMillis()): Graded8006? {
        graded8006[id]?.let { return it }
        val raw = traceArchive8372.get(id, nowMs) ?: return null
        return try {
            val root = org.json.JSONObject(raw); val dict = root.getJSONArray("dict")
            decodeGraded8372(root.getJSONObject("row"), List(dict.length()) { dict.getString(it) }, nowMs)
                ?.takeIf { it.first == id }?.second
        } catch (_: Throwable) { inc("TRACE_ARCHIVE_DECODE_ERROR_8372"); null }
    }

    /**
     * Caller holds the lock. V5.0.8324 — a full trace store drops first the traces past their lane's executable hold (a
     * revision there no longer reaches any book): 8006 dropped the OLDEST, which at 8321 grade rates was every runner-lane
     * decision before its 4 h checkpoint, so the long horizon never reached the voters, the buckets or the runner rate.
     */
    private fun evictPastHorizon8324(nowMs: Long): Int {
        val before = graded8006.size
        graded8006.entries.removeIf { e ->
            val p = e.value.p
            val withinTarget8521 = p.a.scoreVersion8372 == CortexForwardEpoch8521.SCORE_VERSION &&
                CortexForwardEpoch8521.frozenTarget(p.outcomeKind8394) &&
                nowMs <= CortexForwardEpoch8521.targetDeadlineMs(p.outcomeKind8394, p.atMs)
            !withinTarget8521 && !CortexLabelHygiene8144.revisionCountsFor8468(p.a.lane, runnerHorizon8144(p.a.lane), nowMs - e.value.atMs) &&
                !outcomeBook8372.awaitingShadowFor(e.key)
        }
        val n = before - graded8006.size
        if (n > 0) counters.computeIfAbsent("GRADED_TRACE_PAST_HORIZON_EVICTED_8324") { AtomicLong(0) }.addAndGet(n.toLong())
        return n
    }

    /** A source-stamped revision may update only the target selected with this original prediction. */
    private fun executableRevision8521(lane: String, scoreVersion: Int, kind: String, atMs: Long,
                                       proof: CortexOutcomeProof8395?, nowMs: Long): Boolean =
        if (scoreVersion == CortexForwardEpoch8521.SCORE_VERSION && CortexForwardEpoch8521.frozenTarget(kind))
            proof != null && CortexForwardEpoch8521.matchesTarget(kind, atMs, proof.horizonMs, proof.observedAtMs)
        else CortexLabelHygiene8144.revisionCountsFor8468(lane, runnerHorizon8144(lane), (proof?.observedAtMs ?: nowMs) - atMs)

    /**
     * V5.0.8371 — revise exactly the observation that produced this grade. Reobservations
     * of the same token/lane are different decisions: an older runner must never rewrite
     * a newer trade verdict. The compact grade record survives full trace eviction.
     */
    private fun reviseGradeOnly8324(key: String, decisionAtMs8371: Long, newNet: Double, newGross: Double,
                                    latencyMeasured: Boolean, witness: Boolean = false, proof8395: CortexOutcomeProof8395? = null) {
        val id = "$key|$decisionAtMs8371"
        val r = gradeBook8144.decision(id) ?: run { inc("REVISION_DECISION_MISSING_8371"); return }
        if (r.outcomeSource8372 == "SHADOW_EXIT") { inc("FORWARD_REVISION_AFTER_SHADOW_8372"); return }
        val exec = executableRevision8521(r.lane, r.scoreVersion8372, r.outcomeKind8394, r.atMs, proof8395, System.currentTimeMillis())
        val oldNet = CortexOutcomeProof8395.decode8395(r.revisedOutcomeProof8395.ifBlank { r.firstOutcomeProof8395 })?.netPct ?: r.observedNetPct
        val mayReviseCalibration = exec && r.graded && r.executablePct.isFinite() && oldNet.isFinite()
        val now8395 = System.currentTimeMillis()
        val result8395 = gradeBook8144.labelOutcome8395(id, newNet, newGross,
            CortexLabelHygiene8144.executablePct8144(newNet, latencyMeasured), exec,
            proof8395?.horizonMs ?: (now8395-r.atMs).coerceAtLeast(1L), proof8395?.observedAtMs ?: now8395, now8395, proof8395)
        if (mayReviseCalibration && result8395.accepted && result8395 != CortexOutcomeDisposition8395.DUPLICATE_ACCEPTED) {
            if (calibration.revise8322(r.lane, r.rawEdge8371, r.laneMean8371, oldNet, newNet, r.calStamp8371))
                inc("CALIBRATION_GRADE_ONLY_REVISED_8371")
            // The 600-trace hot store cannot reconstruct every original voter/scoreboard
            // contribution. Count this gap rather than claim the model was fully retrained.
            inc("REVISION_VOTER_TRACE_MISSING_8371")
        }
        inc(if (exec) "REVISION_GRADE_ONLY_8324" else "REVISION_GRADE_ONLY_PAST_HORIZON_8324")
    }

    private fun awaitsHourGrade8417(id: String, record: CortexGradeRecord8144?): Boolean =
        deferredHour8415.contains(id) || (record?.outcomeKind8394 == CortexForwardEpoch8521.HOUR_KIND &&
            record.graded && !record.lateEntry8153 && !record.lateRead8187 && !record.flat8322 &&
            record.modelContribution8395.isBlank())

    /** ForwardReturnLabeler7731.revise7997: use the original observation timestamp, never just mint + lane. */
    fun reviseLabel8006(mint: String, labelLane: String, oldNet: Double, newNet: Double, oldGross: Double, newGross: Double,
                        witness8324: Boolean = false, decisionAtMs8371: Long = 0L, proof8395: CortexOutcomeProof8395? = null) {
        if (!newNet.isFinite()) return
        if (decisionAtMs8371 <= 0L) { inc("REVISION_MISSING_EPISODE_ID_8371"); return }
        val key = "$mint|${labelLane.trim().uppercase()}"
        val id = "$key|$decisionAtMs8371"
        if (durableTrainingKind8372(id) == "SHADOW_EXIT") { inc("FORWARD_REVISION_AFTER_SHADOW_8372"); return }
        val firstHourRead8521 = synchronized(this) {
            gradeBook8144.decision(id) == null &&
                (pending[key]?.takeIf { it.atMs == decisionAtMs8371 } ?: pairedPending8401[id] ?: superseded8443[id])?.outcomeKind8394 == CortexForwardEpoch8521.HOUR_KIND
        }
        if (firstHourRead8521) {
            // The five-minute source may have been missing. File this actual read against its original decision;
            // onLabel applies the same entry timing, repeat, executability and source-horizon checks as every first grade.
            onLabel(mint, labelLane, 60, newNet, newGross, witness8324 = witness8324,
                decisionAtMs8371 = decisionAtMs8371, proof8395 = proof8395)
            return
        }
        val lat8144 = latencyMeasured8144(canon(labelLane))
        var revisedPending8372: Pending? = null
        var hourGrade8415: Triple<String, Pending, Boolean>? = null
        synchronized(this) {
            if (outcomeBook8372.shadowHasLearnedFor(id)) { inc("FORWARD_REVISION_AFTER_SHADOW_8372"); return }
            val record = gradeBook8144.decision(id)
            if (record?.outcomeSource8372 == "SHADOW_EXIT") { inc("FORWARD_REVISION_AFTER_SHADOW_8372"); return }
            val deferred8415 = awaitsHourGrade8417(id, record)
            if (record?.lateEntry8153 == true || record?.lateRead8187 == true ||
                record?.flat8322 == true || record?.graded == false ||
                (record != null && !record.executablePct.isFinite() && !deferred8415)) {
                if (gradeBook8144.label(id, newNet, newGross, Double.NaN, false))
                    inc("REVISION_OBSERVED_ONLY_8153")
                return
            }
            // V5.0.8415 — the deferred hour-lane decision makes its first (only) model contribution at the hour.
            // Durable after restart: an hour-lane record with a clean 5-minute filing and no model contribution yet.
            if (gradedTrace8372(id) == null && deferred8415) {
                val original8415 = pending[key]?.takeIf { it.atMs == decisionAtMs8371 } ?: pairedPending8401[id] ?: superseded8443[id]
                val horizon8415 = proof8395?.horizonMs ?: (System.currentTimeMillis() - decisionAtMs8371)
                if (original8415 == null) { inc("CORTEX_HOUR_GRADE_ORIGINAL_MISSING_8415") }
                else if (!hourGradeDue8415(horizon8415)) { inc("CORTEX_HOUR_GRADE_NOT_DUE_8415"); return }
                else {
                    val now8415 = System.currentTimeMillis()
                    val latency8521 = original8415.context8372?.latencyMeasured ?: lat8144
                    val r8415 = gradeBook8144.labelOutcome8395(id, newNet, newGross, CortexLabelHygiene8144.executablePct8144(newNet, latency8521),
                        CortexForwardEpoch8521.matchesTarget(original8415.outcomeKind8394, decisionAtMs8371,
                            horizon8415, proof8395?.observedAtMs ?: now8415),
                        horizon8415.coerceAtLeast(1L), proof8395?.observedAtMs ?: now8415, now8415, proof8395)
                    if (r8415.accepted && r8415 != CortexOutcomeDisposition8395.DUPLICATE_ACCEPTED) {
                        deferredHour8415.remove(id)
                        hourGrade8415 = Triple(key, original8415, proof8395?.witnessed8395() == true || witness8324)
                    } else inc("CORTEX_HOUR_GRADE_VALUE_OBSERVED_ONLY_8415")
                    return@synchronized
                }
            }
            val g = gradedTrace8372(id) ?: run {
                reviseGradeOnly8324(key, decisionAtMs8371, newNet, newGross, lat8144, witness8324, proof8395)
                return
            }
            // V5.0.8144 — the observed record follows every horizon; the books only revise inside the lane's executable hold.
            val exec8144 = executableRevision8521(g.p.a.lane, g.p.a.scoreVersion8372, g.p.outcomeKind8394,
                g.p.atMs, proof8395, System.currentTimeMillis())
            val now8395 = System.currentTimeMillis()
            val result8395 = gradeBook8144.labelOutcome8395(id,newNet,newGross,CortexLabelHygiene8144.executablePct8144(newNet,lat8144),exec8144,
                proof8395?.horizonMs ?: (now8395-g.p.atMs).coerceAtLeast(1L),proof8395?.observedAtMs ?: now8395,now8395,proof8395)
            if (!exec8144) { inc("REVISION_PAST_EXEC_HORIZON_8144"); return }
            if (!result8395.accepted) { inc("REVISION_VALUE_OBSERVED_ONLY_8395"); return }
            if (result8395 == CortexOutcomeDisposition8395.DUPLICATE_ACCEPTED) return
            if (!reviseModelsLocked8372(id, g, newNet, newGross, proof8395?.witnessed8395() == true)) return
            revisedPending8372 = g.p
        }
        hourGrade8415?.let { (k, original, witnessed) ->
            try { LanePlaybook7907.onLabel(mint, labelLane, newNet, newGross, expectedSetup8084 = original.setup7961,
                decisionAtMs8372 = original.atMs, admitted8871 = original.legacyAdmitted) } catch (_: Throwable) {}
            gradeDecision8372(k, original, newNet, newGross, witnessed)
            inc("CORTEX_GRADED_AT_HOUR_8415")
            return
        }
        revisedPending8372?.let { sourceOutcome8372(key, it, newNet, revision = true) }
        revised8006.incrementAndGet()
        if (newNet > oldNet) revisedUp8006.incrementAndGet()
    }

    /** Replace the original weighted contribution, never add a second sample or change its frozen YES/NO. */
    private fun reviseModelsLocked8372(id: String, g: Graded8006, newNet: Double, newGross: Double, witness: Boolean,
                                       shadowExit8372: Boolean = false): Boolean {
        if (g.trace.scales == null || g.trace.scoreAt == null || g.bookScales == null || g.auxScales == null || !g.net.isFinite()) {
            inc("REVISION_LEGACY_WEIGHT_UNKNOWN"); return false
        }
        val oldShadow8404 = g.trace.shadowNet8404
        val newShadow8404 = shadowExit8372 || oldShadow8404
        val a = g.p.a; val oldNet = g.net; val oldGross = g.gross; val wasWitnessed = g.witnessed8324
        ledger.revise8006(a.lane, a.ids, a.edges, a.raws, g.trace, oldNet, newNet, oldGross, newGross, a.regime, wasWitnessed, witness, shadowNet8404 = newShadow8404)
        if (calibration.revise8322(a.lane, a.fused.edgePct, a.fused.laneMean, oldNet, newNet, g.calStamp8322,
                targetBasis8372 = if (shadowExit8372) CortexCalibration7901.TARGET_SHADOW_NET_8372 else null)) inc("CALIBRATION_REVISED_8322")
        board.revise8006(a.lane, a.bucket, g.p.legacyAdmitted, oldNet, newNet, oldGross, newGross, g.bookScales, wasWitnessed, witness, oldShadow8404, newShadow8404)
        val ro = oldGross >= CortexLedger7885.RUNNER_GROSS_PCT; val rn = newGross >= CortexLedger7885.RUNNER_GROSS_PCT
        fun reviseAux(st: CortexLedger7885.Stat?, index: Int) {
            st?.revise(oldNet.coerceAtLeast(CortexLedger7885.Y_MIN), newNet.coerceAtLeast(CortexLedger7885.Y_MIN), ro, rn,
                st.revisionWeight(g.auxScales[index]), wasWitnessed, witness, oldShadow8404, newShadow8404)
        }
        g.p.vetoRule?.let { r -> reviseAux(vetoBook[r], 1); reviseAux(vetoBook[vetoLaneKey8006(r, a.lane)], 2) }
        for (contribution in g.jointTrace8372) {
            if (jointGenerations8372[contribution.key] != contribution.generation) {
                inc("JOINT_REVISION_RECREATED_CELL_8372"); continue
            }
            val st = jointBook7961[contribution.key] ?: continue
            st.revise(oldNet.coerceAtLeast(CortexLedger7885.Y_MIN), newNet.coerceAtLeast(CortexLedger7885.Y_MIN), ro, rn,
                st.revisionWeight(contribution.scale), wasWitnessed, witness, oldShadow8404, newShadow8404)
        }
        if (g.jointTrace8372.isEmpty() && (g.p.setup7961.isNotBlank() || g.p.fired8094.isNotEmpty()))
            inc("JOINT_REVISION_LEGACY_GENERATION_UNKNOWN_8372")
        g.net = newNet; g.gross = newGross; g.witnessed8324 = witness
        if (!graded8006.containsKey(id)) archiveGraded8372(id, g, System.currentTimeMillis())
        return true
    }

    fun progressiveLine8006(): String = "retained=${synchronized(this) { graded8006.size }} cold8372=${traceArchive8372.size()} coldBytes=${traceArchive8372.bytes()} revised=${revised8006.get()} up=${revisedUp8006.get()} archiveLoss=${traceArchive8372.counts().capacityEvicted + traceArchive8372.counts().capacityRejected}"

    /** Pure: a stable rule id from a refusal reason (leading upper-case words, max 4). */
    fun vetoRuleOf(reason: String): String {
        val base = reason.trim().split('_', ':', ' ').filter { w -> w.isNotEmpty() && !w.all { it.isDigit() } }
            .takeWhile { w -> w.all { it.isUpperCase() || it.isDigit() } }
            .take(4).joinToString("_").ifBlank { "UNNAMED" }
        // V5.0.8079 §SETUP_SCOPED_VETO_RETIREMENT. A setup refusal names its lane and setup
        // ("PLAYBOOK_SETUP_PROVEN_LOSING_7907_MOONSHOT_LAUNCH_CONTINUATION") but the four-word cut kept only
        // "PLAYBOOK_SETUP_PROVEN_LOSING", so the veto audit graded every proven-losing setup of a lane as one rule.
        // 5.0.7951's refused SHITCOIN launch-ladder winners retired it for the whole lane and LAUNCH_CONTINUATION
        // (-32.7% MOONSHOT, -38.0% EXPRESS) walked back into live money. The rule is now graded per lane+setup:
        // a winning setup's refusal still retires; a losing setup stays refused.
        if (base in SETUP_SCOPED_RULES_8079) {
            val scope = SETUP_SCOPE_8079.find(reason.trim())?.groupValues?.getOrNull(1).orEmpty()
            if (scope.isNotBlank()) return "$base@$scope"
        }
        return base
    }

    private val SETUP_SCOPED_RULES_8079: Set<String> by lazy { setOf("PLAYBOOK_SETUP_PROVEN_LOSING", "PLAYBOOK_SETUP_EXPECTED_NEGATIVE") }
    private val SETUP_SCOPE_8079: Regex by lazy { Regex("""^PLAYBOOK_SETUP_(?:PROVEN_LOSING|EXPECTED_NEGATIVE)_\d+_([A-Z0-9_]+)""") }

    // ── Constitution (refuse-only; every refusal names its rule) ──

    /** Pure rule check over an assessment. Returns the rule id that refuses, or null. */
    private fun constitutionRefusal(a: Assessment, ts: TokenState, paper: Boolean, refusalProven: Boolean,
                                    operatorTake8522: Boolean = false): String? {
        if (!paper && ts.safety.tier == com.lifecyclebot.engine.SafetyTier.HARD_BLOCK) return "C1_HARD_SAFETY"
        // V5.0.7906 — C2_MARK_STALE removed: 5.0.7891 refused 852 live candidates on
        // ts.lastPriceUpdate alone, while most candidates are priced through the
        // canonical mark registry (FieldManual7715 already refuses an impaired
        // quote with the registry in view). Staleness stays an input to overrule
        // and conviction, never a refusal of its own.
        if (a.bucket == CortexScoreboard7885.Bucket.REFUSE && refusalProven) {
            // V5.0.7961 — the lane's refuse bucket is an average over every setup it holds; a
            // setup whose own record INSIDE that bucket is proven positive is not refused.
            val setup = try { LanePlaybook7907.selectedSetup8094(ts, a.lane, System.currentTimeMillis()) } catch (_: Throwable) { null }  // V5.0.8094
            val st = setup?.let { synchronized(this) { cohort8372(a.lane, it)[a.bucket.ordinal] } }
            if (jointProvenPositive7961(st)) { inc("C3_STOOD_DOWN_SETUP_PROVEN_7961"); return null }
            // V5.0.8056 — or the setup's whole lane record is proven (the lane-wide refuse bucket averages every setup;
            // SHITCOIN refuse n243 -12% while its ACCELERATING_TAPE coins read n61 +23%).
            if ((try { LanePlaybook7907.provenSetup8056(ts, a.lane) } catch (_: Throwable) { null }) != null) { inc("C3_STOOD_DOWN_LANE_SETUP_PROVEN_8056"); return null }
            // V5.0.8094 — or this token's own cell / kind is proven in the lane (the refuse bucket averages every coin).
            if (try { com.lifecyclebot.engine.truth.LiveEdgeGate7877.cellOrKindProven8094(ts, a.lane) } catch (_: Throwable) { false }) { inc("C3_STOOD_DOWN_CELL_PROVEN_8094"); return null }
            // V5.0.8395 (R4) — C3 safety is preserved (still refuses); an incomplete-proof negative is counted UNKNOWN.
            return negativeOrUnknown8395("C3_PROVEN_NEGATIVE_EDGE", a.lane)
        }
        if (a.bucket != CortexScoreboard7885.Bucket.REFUSE || operatorTake8522) {
            val setup8082 = try { LanePlaybook7907.selectedSetup8094(ts, a.lane, System.currentTimeMillis()) } catch (_: Throwable) { null }  // V5.0.8094
            // V5.0.8418 — a setup proven dead on the historical book still refuses until the current cohort holds 12 grades.
            val c8418 = setup8082?.let { synchronized(this) { refusalCohort8418(a.lane, it, a.bucket.ordinal, JOINT_DEAD_MIN_N_8082) } }
            val st8082 = c8418?.first?.getOrNull(a.bucket.ordinal)
            // V5.0.8396 (R4/R5) — a setup-dead negative binds only when its OWN cohort (lane, setup, bucket) has full outcome
            // coverage. 8395 bound it on any n/se test: NEGATIVE_PROOF_UNKNOWN_8395_C6_SETUP_DEAD_8082=38 beside
            // REFUSED_LIVE_C6_SETUP_DEAD_8082=38, while MOONSHOT/CORE/EXPRESS had 85-89% of matured assessments without
            // an outcome — a mean over the observable survivors is not a scoped negative. Uncovered = UNKNOWN, never a
            // refusal and never a BUY: the decision falls to the next precedence level (candidate proof, then lane prior).
            if (jointProvenDead8082(st8082)) {
                if (setupCovered8396(a.lane, setup8082!!, a.bucket.ordinal, c8418?.second == true)) return negativeOrUnknown8395("C6_SETUP_DEAD_8082", a.lane)
                inc("C6_SETUP_DEAD_COVERAGE_INCOMPLETE_NONBINDING_8396")
            }
        }
        if (!paper && a.bucket == CortexScoreboard7885.Bucket.NEUTRAL && lastSlot(ts)) {
            // V5.0.8395 (R4) — a slot is saved only on the shared VALID proof and a STRONG read that could actually execute now.
            val slotPriority8395 = synchronized(this) { slotPriorityCurrent8372(a.lane) && consistent(a.lane) }
            if (slotPriority8395 && CortexPredictiveProof8395.slotReservable(proofStatus8395(a.lane), eligibleStrongNow8395(a.lane, ts.mint)))
                return "C5_SAVE_LAST_SLOT_FOR_STRONG"
            if (slotPriority8395) inc("C5_SLOT_NOT_RESERVED_NO_PROOF_OR_CANDIDATE_8395")
            inc("SHADOW_SAVE_SLOT")
        }
        return null
    }

    // ── Cortex v9: self-consistency (V5.0.7904) ──
    //
    // A record can clear the bar while the Cortex's own predictions are badly
    // calibrated (it said +8% where +1% happened). Authority — refusal,
    // overrule, conviction sizing, slot saving — is only exercised while the
    // lane's calibration slope is at least [MIN_CONSISTENT_SLOPE]: a Cortex
    // whose deviations have stopped meaning what they say loses its say until
    // they do again. Caller holds the lock.
    private const val MIN_CONSISTENT_SLOPE = 0.5

    private fun consistent(lane: String): Boolean {
        val ok = !calibration.suspends8372(lane, MIN_CONSISTENT_SLOPE, executableOffset8187(lane))
        if (!ok) inc("SUSPENDED_INCONSISTENT_$lane")
        return ok
    }

    // ── V5.0.7955 §GRADUATED_AUTHORITY ──
    //
    // A lane's STRONG-side powers scale with CortexScoreboard7885.authorityFraction7955
    // instead of switching on at 40 grades: the conviction size-up is scaled by the
    // fraction, and the overrule / paper choice / stack-shrink overrule open at
    // [OVERRULE_FRACTION_7955]. A self-inconsistent lane (v9) holds 0.
    private const val OVERRULE_FRACTION_7955 = 0.5

    /** Caller holds the lock. */
    private fun laneFraction7955(lane: String): Double =
        laneFractionHeld8187(lane).also { if (!(it > 0.0)) { inc("AUTHORITY_BLOCKED_8187_${lane}_${blockCode8187(lane)}"); inc("AUTHORITY_8366_${lane}_${authorityCode8366(lane)}") } }  // V5.0.8187 / V5.0.8366

    /**
     * Caller holds the lock. The graduated authority [laneFraction7955] returns. V5.0.8366 §ONE_AUTHORITY_TEST — the one
     * walk-forward test ([authorityFraction8366]); the 7955 x 8136 x 8144 x 8153 stack it replaces is still computed for the
     * screens ([legacyFraction8366], [blockCode8187]).
     */
    private fun laneFractionHeld8187(lane: String): Double = authorityFraction8366(lane)

    /** Caller holds the lock. The pre-8366 stacked authority (label fraction x calibration x realised x walk-forward): display only. */
    private fun legacyFraction8366(lane: String): Double {
        val f = board.fractionFor7955(lane, accountMode8077())
        return if (f > 0.0 && consistent(lane)) walkForwardCapped8144(lane, null, f, realisedCapped8136(lane, f)) else 0.0
    }

    // ── V5.0.8366 §ONE_AUTHORITY_TEST (CortexAuthority8366) ──
    private data class AuthorityCache8372(val atMs: Long, val gradeRevision: Long, val value: CortexAuthority8366.Result8366)
    private val auth8366Cache = HashMap<String, AuthorityCache8372>()
    private data class CohortCache8372(val revision: Long, val executionOffset: Double, val buckets: Array<CortexLedger7885.Stat>)
    private val cohortCache8372 = HashMap<String, CohortCache8372>()

    /** Caller holds the lock. Read-only snapshots; never hand these mutable Stat instances to a learner. */
    private fun cohort8372(lane: String, setup: String? = null, allVersions8418: Boolean = false): Array<CortexLedger7885.Stat> {
        val key = "$lane|${setup ?: "*"}${if (allVersions8418) "|ALL8418" else ""}"
        val offset = executableOffset8187(lane)
        cohortCache8372[key]?.let { if (it.revision == gradeBook8144.revision && it.executionOffset == offset) return it.buckets }
        val buckets = gradeBook8144.bucketStats8372(lane, setup, if (allVersions8418) null else CortexForwardEpoch8521.SCORE_VERSION)
        if (cohortCache8372.size > 600) cohortCache8372.clear()
        cohortCache8372[key] = CohortCache8372(gradeBook8144.revision, offset, buckets)
        return buckets
    }

    private fun invertedCurrent8372(lane: String): Boolean {
        val b = cohort8372(lane)
        val runner = runnerHorizon8144(lane)
        return CortexScoreboard7885.invertedProven7948(b[2], b[1], runner) ||
            CortexScoreboard7885.invertedProven7948(b[2], b[0], runner)
    }

    /**
     * Pure (V5.0.8418 §REFUSAL_EVIDENCE_KEPT): does a REFUSAL read the historical (every score version) cohort? Only while the
     * current-predictor cohort of its bucket has fewer than [minN] grades. 8372 counted only scoreVersion-1 decisions, so every
     * proven-dead setup and the 8114 Cortex veto restarted from n = 0 on the upgrade (a loosening through a learning reset).
     * Positive grants (authority, STRONG doors, C3 stand-downs) stay current-only: old-scorer rows never grant a new scorer power.
     */
    internal fun refusalUsesHistory8418(currentN: Double, minN: Double): Boolean = !(currentN >= minN)

    /** Caller holds the lock. The cohort a refusal of [bucket] reads: current while it holds [minN] grades, else every version. */
    private fun refusalCohort8418(lane: String, setup: String?, bucket: Int, minN: Double): Pair<Array<CortexLedger7885.Stat>, Boolean> {
        val cur = cohort8372(lane, setup)
        if (!refusalUsesHistory8418(cur.getOrNull(bucket)?.n ?: 0.0, minN)) return cur to false
        inc("REFUSAL_HISTORICAL_COHORT_8418_$lane")
        return cohort8372(lane, setup, allVersions8418 = true) to true
    }

    /** Existing absolute / relative refusal and last-slot bars, on the same frozen current-predictor cohorts. */
    private fun restCurrent8372(lane: String, b: Array<CortexLedger7885.Stat> = cohort8372(lane)): CortexLedger7885.Stat = CortexLedger7885.realisedStat8187().also { rest ->
        for (i in listOf(CortexScoreboard7885.Bucket.NEUTRAL.ordinal, CortexScoreboard7885.Bucket.STRONG.ordinal)) {
            val s = b[i]
            rest.n += s.n; rest.sum += s.sum; rest.sumSq += s.sumSq
            rest.runners += s.runners; rest.wins += s.wins; rest.witnessed8324 += s.witnessed8324
        }
    }

    private fun evidenceCurrent8372(lane: String): Double {
        val b = cohort8372(lane)
        return CortexScoreboard7885.authorityFraction7955(b[2], b[1], invertedCurrent8372(lane))
    }

    private fun refusalCurrent8372(lane: String, runner: Boolean, paper: Boolean): Boolean {
        val minN = if (paper) CortexScoreboard7885.MIN_N_PAPER else CortexScoreboard7885.MIN_N_LIVE
        val (b, history) = refusalCohort8418(lane, null, CortexScoreboard7885.Bucket.REFUSE.ordinal, minN.toDouble())   // V5.0.8418
        return refuseCoverage8392(lane, history) && CortexScoreboard7885.refuseProven(b[0], restCurrent8372(lane, b), runner, minN)
    }

    private fun relativeRefusalCurrent8372(lane: String, runner: Boolean): Boolean {
        val (b, history) = refusalCohort8418(lane, null, CortexScoreboard7885.Bucket.REFUSE.ordinal, CortexScoreboard7885.RELATIVE_MIN_N_8019.toDouble())   // V5.0.8418
        return refuseCoverage8392(lane, history) && CortexScoreboard7885.relativeRefuseProven8019(b[0], restCurrent8372(lane, b), evidenceCurrent8372(lane), runner)
    }

    /** Read-only display of the existing refusal paths, without incrementing action counters. */
    private fun refusalPowerCurrent8372(lane: String, runner: Boolean, paper: Boolean): Boolean {
        if (calibration.suspends8372(lane, MIN_CONSISTENT_SLOPE, executableOffset8187(lane))) return false
        if (!paper && refuseShadow8310(lane, null) != null) return false
        return refusalCurrent8372(lane, runner, paper) || refusalAuthority8269(lane, runner, paper) ||
            (!paper && (relativeRefusalCurrent8372(lane, runner) ||
                (heldFraction8153(lane) >= OVERRULE_FRACTION_7955 && refusalAuthority8269(lane, runner, false, relative = true))))
    }

    private fun slotPriorityCurrent8372(lane: String): Boolean {
        val b = cohort8372(lane)
        return CortexScoreboard7885.overruleProven(b[2]) && b[1].n >= CortexScoreboard7885.MIN_N_LIVE &&
            b[2].mean() - b[1].mean() > CortexScoreboard7885.PROOF_MARGIN_PCT
    }

    /** The frozen simulator owns its terminal deadline; a mark/retry never extends it from wall-clock now. */
    fun shadowMaturity8394(mint: String, lane: String, assessmentAtMs: Long, kind: String, dueAtMs: Long) {
        if (dueAtMs <= assessmentAtMs || kind !in setOf("TERMINAL_SCALP", "TERMINAL_RUNNER", "TERMINAL_HOLD")) return
        synchronized(this) {
            val id = "$mint|$lane|$assessmentAtMs"
            val p = shadowPending8372[id] ?: return@synchronized
            // A simulator's exit deadline is a separate target. It cannot move this forecast's fixed forward due time.
            if (CortexForwardEpoch8521.frozenTarget(p.outcomeKind8394)) return@synchronized
            if (p.outcomeKind8394 != kind || p.outcomeDueAtMs8394 != dueAtMs) {
                p.outcomeKind8394 = kind; p.outcomeDueAtMs8394 = dueAtMs
                refusalCoverageCache8392.remove(lane)
            }
            val bound = outcomeBook8372.shadowPlan(id).decisionId.ifBlank { id }
            gradeBook8144.decision(bound)?.let { it.outcomeKind8394 = kind; it.outcomeDueAtMs8394 = dueAtMs }
        }
    }

    /** Frozen unresolved decisions participate in coverage, never as invented gains/losses. Caller holds lock. */
    private fun authorityRows8392(lane: String, setup: String? = null, allVersions8418: Boolean = false): List<CortexAuthority8366.Row8366> {
        // A forward alias retains its terminal owner's deadline, including after restore.
        for ((id, p) in shadowPending8372) {
            gradeBook8144.decision(outcomeBook8372.shadowPlan(id).decisionId.ifBlank { id })?.let {
                it.outcomeKind8394 = p.outcomeKind8394; it.outcomeDueAtMs8394 = p.outcomeDueAtMs8394
            }
        }
        val rows=gradeBook8144.scoredRows8366(lane,runnerHorizon8144(lane),scoreVersion=if (allVersions8418) null else CortexForwardEpoch8521.SCORE_VERSION,setup=setup).toMutableList()
        val seen=HashSet<String>()
        fun append(id: String,p: Pending) {
            if (!seen.add(id) || gradeBook8144.decision(id)!=null || p.a.lane!=lane || (!allVersions8418 && p.a.scoreVersion8372!=CortexForwardEpoch8521.SCORE_VERSION) || p.lateRead8169 || p.a.staleMark) return
            if (setup!=null && p.selected8153.ifBlank { p.setup7961 }!=setup) return
            val key=id.substringBeforeLast('|')
            if (!verdict8144(key,p,p.context8372).authority) return
            rows += CortexAuthority8366.Row8366(p.atMs,p.a.calibratedEdge,Double.NaN,p.a.bucket.ordinal,0L,
                p.outcomeDueAtMs8394, p.context8372?.incumbent8506, key)
        }
        for ((key,p) in pending) append("$key|${p.atMs}",p)
        for ((id,p) in pairedPending8401) append(id,p)
        for ((id,p) in superseded8443) append(id,p)
        for ((id,p) in shadowPending8372) append(outcomeBook8372.shadowPlan(id).decisionId.ifBlank { id },p)
        return rows.sortedBy { it.atMs }.distinctBy { it.episode }
    }

    private data class RefusalCoverage8392(val atMs: Long, val revision: Long, val pendingN: Int, val covered: Boolean)
    private val refusalCoverageCache8392 = HashMap<String,RefusalCoverage8392>()
    private fun refuseCoverage8392(lane: String, allVersions8418: Boolean = false): Boolean {
        val now=System.currentTimeMillis();val n=pendingCount()+shadowPending8372.size
        val ck = if (allVersions8418) "$lane|ALL8418" else lane
        refusalCoverageCache8392[ck]?.let {
            if(it.revision==gradeBook8144.revision && it.pendingN==n && now-it.atMs in 0L until WF_REFRESH_MS_8144) return it.covered
        }
        val covered=CortexAuthority8366.cohortCovered8392(authorityRows8392(lane, null, allVersions8418),CortexScoreboard7885.Bucket.REFUSE.ordinal,now)
        if(refusalCoverageCache8392.size>128) refusalCoverageCache8392.clear()
        refusalCoverageCache8392[ck]=RefusalCoverage8392(now,gradeBook8144.revision,n,covered)
        return covered
    }

    private val setupCoverageCache8396 = HashMap<String, RefusalCoverage8392>()
    /** V5.0.8396 — the [setup] cohort's own outcome coverage for [bucket] (same walk-forward rows), cached like [refuseCoverage8392]. */
    private fun setupCovered8396(lane: String, setup: String, bucket: Int, allVersions8418: Boolean = false): Boolean = synchronized(this) {
        val now = System.currentTimeMillis(); val n = pendingCount() + shadowPending8372.size; val k = "$lane|$setup|$bucket|$allVersions8418"
        setupCoverageCache8396[k]?.let {
            if (it.revision == gradeBook8144.revision && it.pendingN == n && now - it.atMs in 0L until WF_REFRESH_MS_8144) return@synchronized it.covered
        }
        val covered = try { CortexAuthority8366.cohortCovered8392(authorityRows8392(lane, setup, allVersions8418), bucket, now) } catch (_: Throwable) { false }
        if (setupCoverageCache8396.size > 256) setupCoverageCache8396.clear()
        setupCoverageCache8396[k] = RefusalCoverage8392(now, gradeBook8144.revision, n, covered)
        covered
    }

    /** Caller holds the lock. [lane]'s one walk-forward test on its graded executable records, refreshed every 30 s. */
    /** V5.0.8395 (R4) — the one predictive-proof status for [lane] (same walk-forward rows as the positive door). */
    private fun proofStatus8395(lane: String): CortexPredictiveProof8395.Status = try {
        synchronized(this) { CortexPredictiveProof8395.of(lane, gradeBook8144.revision, authorityTest8366(lane)).status }
    } catch (_: Throwable) { CortexPredictiveProof8395.Status.UNKNOWN }

    /** The negative still binds (never a BUY); its proof standing is named so an UNKNOWN negative is visible. */
    private fun negativeOrUnknown8395(rule: String, lane: String): String {
        if (proofStatus8395(lane) != CortexPredictiveProof8395.Status.VALID) inc("NEGATIVE_PROOF_UNKNOWN_8395_$rule")
        return rule
    }

    /** A STRONG read in [lane], other than [mint], fresh and priced: a saved slot would actually be used. */
    private fun eligibleStrongNow8395(lane: String, mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        assessCache.entries.any { (k, v) -> v.lane == lane && !k.startsWith("$mint|") && v.bucket == CortexScoreboard7885.Bucket.STRONG &&
            !v.staleMark && nowMs - v.atMs in 0L..ASSESS_TTL_MS }

    private fun authorityTest8366(lane: String, setup: String? = null): CortexAuthority8366.Result8366 {
        val now = System.currentTimeMillis()
        // A cost refresh changes both the executable cohort and its proof margin without adding a grade. Never reuse
        // a previously granted proof at another cost basis, even inside the normal refresh interval.
        val offset = executableOffset8187(lane).takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val cost = try { com.lifecyclebot.engine.truth.CostLedger7962.laneCostPct7962(lane) } catch (_: Throwable) { CortexAuthority8366.MIN_FULL_MARGIN_PCT_8366 }
        val key = "$lane|${setup ?: "*"}|offset=$offset|cost=$cost|pending=${pendingCount()}:${shadowPending8372.size}"
        auth8366Cache[key]?.let { if (it.gradeRevision == gradeBook8144.revision && now - it.atMs in 0L until WF_REFRESH_MS_8144) return it.value }
        val rows = authorityRows8392(lane, setup)
        val old = CortexAuthority8366.test8372(rows, cost, now)
        val r = if (old.granted && lane in LanePlaybook7907.menuLanes8383() &&
            !CortexAuthority8366.beatsIncumbent8506(rows, now))
            old.copy(verdict = CortexAuthority8366.Verdict8366.NATIVE_POLICY_UNBEATEN, fraction = 0.0) else old
        if (auth8366Cache.size > 200) auth8366Cache.clear()
        auth8366Cache[key] = AuthorityCache8372(now, gradeBook8144.revision, r)
        return r
    }

    /** Caller holds the lock. [lane]'s STRONG-side realised closes in the account mode: (n, mean %). */
    private fun realisedStrong8366(lane: String): Pair<Double, Double> {
        val s = board.realized["${accountMode8077()}|$lane"]?.getOrNull(CortexScoreboard7885.Bucket.STRONG.ordinal)
        return (s?.n ?: 0.0) to (if (s != null && s.n > 0.0) s.mean() else Double.NaN)
    }

    /** Caller holds the lock. The authority [lane] holds: the granted walk-forward fraction unless UNCALIBRATED or revoked. */
    private val entryGrants8506 = ConcurrentHashMap<String, Long>()

    fun nativeOwnsSelection8506(lane: String): Boolean {
        val key = canon(lane)
        if (VOTER_GRAPH_RETIRED_8623) return key in LanePlaybook7907.menuLanes8383()
        return key in LanePlaybook7907.menuLanes8383() &&
            entryGrants8506[key]?.let { System.currentTimeMillis() - it in 0L..WF_REFRESH_MS_8144 } != true
    }

    private fun authorityFraction8366(lane: String): Double {
        if (VOTER_GRAPH_RETIRED_8623) return 0.0
        // V5.0.8418 §INVERSION_REVOKES — a lane whose current STRONG cohort is proven inverted (worse than its NEUTRAL / REFUSE
        // reads) holds no authority. 8372 left inversion as a diagnostic only (the STRONG door / sizing kept the grant).
        if (invertedCurrent8372(lane)) { entryGrants8506.remove(lane); inc("AUTHORITY_REVOKED_INVERTED_8418_$lane"); return 0.0 }
        // V5.0.8539 — no authority until the Cortex's picks beat the main stack's admits outright (CortexVsStack8539).
        if (!beatsStack8539(lane)) { entryGrants8506.remove(lane); return 0.0 }
        val (n, mean) = realisedStrong8366(lane)
        return CortexAuthority8366.authority8366(authorityTest8366(lane), calibration.uncalibrated8372(lane, executableOffset8187(lane)), n, mean).also {
            if (it > 0.0) entryGrants8506[lane] = System.currentTimeMillis() else entryGrants8506.remove(lane)
        }
    }

    private val stackVerdict8539 = ConcurrentHashMap<String, Pair<Long, String>>()

    /** Caller holds the lock. V5.0.8539 — the lane's Cortex-vs-main-stack verdict (CortexVsStack8539), re-read every 30 s. */
    private fun stackCode8539(lane: String): String {
        val now = System.currentTimeMillis()
        stackVerdict8539[lane]?.let { if (now - it.first in 0L until 30_000L) return it.second }
        val r = authorityTest8366(lane)
        val stack = try {
            com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.laneAdmittedExecutable8539(lane)
        } catch (_: Throwable) { null }
        val code = CortexVsStack8539.code(r.topN, r.topMean, r.topSe, stack?.n60 ?: 0, stack?.meanNet60Pct ?: Double.NaN,
            stack?.stderr60Pct ?: Double.NaN, minOf(r.strongCoverage8392, r.restCoverage8392))   // V5.0.8541 — missing outcomes
        stackVerdict8539[lane] = now to code
        if (code != CortexVsStack8539.PROVEN) inc("AUTHORITY_DENIED_8539_${lane}_$code")
        return code
    }

    /** Caller holds the lock. V5.0.8539 — has the Cortex proven it out-picks the main stack in [lane]? */
    private fun beatsStack8539(lane: String): Boolean = stackCode8539(lane) == CortexVsStack8539.PROVEN

    /** V5.0.8539 — may the Cortex influence LIVE trading in [laneRaw] at all? (False on any failed read.) */
    fun provenOverStack8539(laneRaw: String): Boolean =
        try { !VOTER_GRAPH_RETIRED_8623 && run { ensureLoaded(); synchronized(this) { beatsStack8539(canon(laneRaw)) } } } catch (_: Throwable) { false }

    /** Brief: per lane, the Cortex-vs-stack verdict. */
    fun stackLine8539(): String = try {
        ensureLoaded()
        synchronized(this) { "cortexVsStack8539[" + diagnosticLanes8521().joinToString(" ") { "$it=${stackCode8539(it)}" } + "]" }
    } catch (_: Throwable) { "cortexVsStack8539[read failed]" }

    /** Caller holds the lock. What keeps [lane]'s authority at 0 (or OPEN). */
    private fun authorityCode8366(lane: String): String {
        if (invertedCurrent8372(lane)) return "INVERTED_CURRENT_COHORT"
        stackCode8539(lane).let { if (it != CortexVsStack8539.PROVEN) return "STACK_$it" }  // V5.0.8539
        val (n, mean) = realisedStrong8366(lane)
        return CortexAuthority8366.code8366(authorityTest8366(lane), calibration.uncalibrated8372(lane, executableOffset8187(lane)), n, mean)
    }

    /** Caller holds the lock. "LANE code[test]" for the top lanes, with the legacy stack's fraction beside it. */
    private fun authorityLine8366(): String = "one-test8366[" + diagnosticLanes8521()
        .joinToString(" · ") { lane ->
            "$lane ${authorityCode8366(lane)}[${authorityTest8366(lane).compact()} legacy=${"%.2f".format(legacyFraction8366(lane))}/${"%.2f".format(heldFractionLegacy8366(lane))}${if (firstSightBarredLegacy8366(lane)) " legacyBarred" else ""}]"
        }.ifBlank { "-" } + "]"

    /**
     * V5.0.8136 — caller holds the lock. [labelFraction] capped by this lane's realised STRONG closes in the account
     * mode (CortexRealisedAuthority8136): positive labels with losing real closes earn no sizing / admission power.
     */
    private fun realisedCapped8136(lane: String, labelFraction: Double): Double {
        if (!(labelFraction > 0.0)) return 0.0
        val s = board.realized["${accountMode8077()}|$lane"]?.getOrNull(CortexScoreboard7885.Bucket.STRONG.ordinal)
        val n = s?.n ?: 0.0
        val mean = s?.mean() ?: 0.0
        val se = if (s != null && s.n > 1.0) kotlin.math.sqrt(s.variance() / s.n) else Double.POSITIVE_INFINITY
        val capped = CortexRealisedAuthority8136.cappedFraction8136(labelFraction, n, mean, se)
        if (capped < labelFraction) {
            inc(if (capped <= 0.0) "AUTHORITY_DENIED_REALISED_NEGATIVE_8136" else "AUTHORITY_CAPPED_REALISED_UNPROVEN_8136")
        }
        return capped
    }

    // ── V5.0.8187 §EXECUTABLE_LABELS — authority reads the label a trade could have banked ──
    //
    // 8186: SHITCOIN|LAUNCH_LADDER_PROVEN setup record n578 +103% auth=1.00 while its live trades closed n2 -47.9% (SHITCOIN
    // realised n5 -29.6%, canonical PF 0.40). A forward label is a mark move from the (re-based) decision price to the horizon
    // under the simulated lane play; a trade pays the cost at its ticket and gets the fills and exits it actually gets. Per lane:
    //   cost gap   the round trip at our ticket (NetEdge8030: measured or modelled, whichever is higher, plus the chase when the
    //              labels were not re-based at a measured latency) above the cost the labels were charged
    //              (CostLedger7962.labelChargedCostPct8153);
    //   shortfall  on the SAME trades, label minus realised whole-position return, shrunk toward 0 by n / (n + 5);
    //   offset     the larger of the two, 0..60 points.
    // Every authority read of a label book (scoreboard buckets, verdict x setup, veto books, the walk-forward / tradeable
    // series, playbook setup records, the labeler's cell proofs, the bucket a read falls in) subtracts the lane offset; the
    // stored label is unchanged and still shown. A setup whose own realised closes contradict its labels (n >= 2, opposite
    // sign) has its record blended toward them (realisedBlend8187). Refreshed every minute under the Cortex lock; read lock-free.
    private const val EXEC_REFRESH_MS_8187 = 60_000L
    private const val SHORTFALL_SHRINK_K_8187 = 5.0
    const val MAX_EXEC_OFFSET_PCT_8187 = 60.0
    private val execOffsetByLane8187 = ConcurrentHashMap<String, Double>()
    private val realisedBySetup8187 = ConcurrentHashMap<String, DoubleArray>()   // "LANE|SETUP" -> [n, mean]
    @Volatile private var lastExecRefresh8187 = 0L

    /** Pure (V5.0.8187): the lane offset from its cost gap and its paired shortfall ([pairs], [meanShortfallPct]). */
    fun execOffset8187(costGapPct: Double, pairs: Double, meanShortfallPct: Double): Double {
        val gap = if (costGapPct.isFinite()) costGapPct.coerceAtLeast(0.0) else 0.0
        val shrunk = if (pairs >= 1.0 && meanShortfallPct.isFinite()) meanShortfallPct * pairs / (pairs + SHORTFALL_SHRINK_K_8187) else 0.0
        return maxOf(gap, shrunk).coerceIn(0.0, MAX_EXEC_OFFSET_PCT_8187)
    }

    /** Pure (V5.0.8187): the cost the labels were not charged: the round trip at the ticket (+ unmeasured chase) above the charged cost. */
    fun costGap8187(costAtTicketPct: Double, chasePct: Double, chargedPct: Double): Double {
        if (!costAtTicketPct.isFinite() || !chargedPct.isFinite()) return 0.0
        return (costAtTicketPct + (if (chasePct.isFinite()) chasePct.coerceAtLeast(0.0) else 0.0) - chargedPct).coerceAtLeast(0.0)
    }

    /**
     * Pure (V5.0.8187): a label record ([nL] labels, mean [meanL]) blended with the realised closes of the same setup ([nR],
     * [meanR]) when they contradict it (nR >= 2, opposite sign). Labels count at most [LABEL_N_CAP_8187] (they repeat coins
     * and share a market), a realised close counts [REALISED_WEIGHT_8187] labels, and the record's evidence shrinks by the
     * realised share. Returns [n, mean]; the record unchanged when there is no contradiction.
     */
    fun realisedBlend8187(nL: Double, meanL: Double, nR: Double, meanR: Double): DoubleArray {
        if (!(nL > 0.0) || !meanL.isFinite() || !(nR >= 2.0) || !meanR.isFinite() || (meanL > 0.0) == (meanR > 0.0)) return doubleArrayOf(nL, meanL)
        val nEff = minOf(nL, LABEL_N_CAP_8187)
        val wR = REALISED_WEIGHT_8187 * nR
        val mean = (nEff * meanL + wR * meanR) / (nEff + wR)
        return doubleArrayOf(nEff * nEff / (nEff + wR), mean)
    }
    private const val LABEL_N_CAP_8187 = 60.0
    private const val REALISED_WEIGHT_8187 = 30.0

    /**
     * Pure (V5.0.8187): the executable read of a label record [st]: the realised blend, then the lane [offsetPct]. Returns [st]
     * itself when nothing applies, else a read-only copy (realised-money read: the copy is built from the robust read).
     */
    fun executableCopy8187(st: CortexLedger7885.Stat, offsetPct: Double, realisedN: Double, realisedMean: Double): CortexLedger7885.Stat {
        val off = if (offsetPct.isFinite()) offsetPct.coerceAtLeast(0.0) else 0.0
        val m0 = st.mean() + st.effectiveReadOffset8404()
        val blend = realisedBlend8187(st.n, m0, realisedN, realisedMean)
        val blended = blend[0] != st.n || blend[1] != m0
        if (!blended && off <= 0.0) return st
        val n2 = blend[0]; val m2 = blend[1]
        val variance = st.variance()
        return CortexLedger7885.realisedStat8187().also { c ->
            c.n = n2; c.sum = m2 * n2; c.sumSq = (variance + m2 * m2) * n2
            c.wins = st.winRate() * n2; c.runners = st.runnerRate() * n2
            val shadowShare8404 = if (st.n > 0.0) (st.shadowWeight8404 / st.n).coerceIn(0.0, 1.0) else 0.0
            c.shadowWeight8404 = n2 * if (!blended) shadowShare8404 else {
                val labelWeight = minOf(st.n, LABEL_N_CAP_8187)
                val realisedWeight = REALISED_WEIGHT_8187 * realisedN
                (labelWeight * shadowShare8404 + realisedWeight) / (labelWeight + realisedWeight)
            }
            c.readOffset8187 = off
        }
    }

    // ── V5.0.8291 §SETUP_AUTHORITY_ANSWERS_TO_REALISED ──
    //
    // 5.0.8286: LAUNCH_LADDER_PROVEN n824 +83.5% auth=1.00 and COPYCAT_BETA +86% auth=1.00 while every live close lost
    // (-10..-34%). The 8187 realised blend only reads a setup's OWN closes (n >= 2, opposite sign) and those setups had none;
    // the paired shortfall needs a labelled admitted decision per trade (labels lost), so the lane offset fell back to its
    // 3.5-point cost gap. Graduated setup authority (LanePlaybook7907.setupFraction7955) — the power to overrule a live edge
    // refusal (LiveEdgeGate7877.setupAdmits7955 at >= 0.5) and to size conviction — had no realised cap at all. Now it is
    // capped by the realised record: the setup's own closes losing, or the lane's recent closes losing, take it away.
    private const val LANE_REALISED_RECENT_8291 = 10
    private val realisedByLane8291 = ConcurrentHashMap<String, DoubleArray>()   // LANE -> [n, mean, losses]

    /** Pure (V5.0.8291): [n, mean, losses] of the newest [LANE_REALISED_RECENT_8291] closes of a time-ordered series (each clamped). */
    fun laneRealised8291(series: List<Double>): DoubleArray {
        val xs = series.filter { it.isFinite() }.takeLast(LANE_REALISED_RECENT_8291).map { com.lifecyclebot.engine.truth.RobustLabelRead8185.clampLabel8187(it) }
        return doubleArrayOf(xs.size.toDouble(), if (xs.isEmpty()) 0.0 else xs.average(), xs.count { it < 0.0 }.toDouble())
    }

    /**
     * Pure (V5.0.8291): the ceiling realised money puts on a setup's graduated authority (only lowers; 1 = no cap).
     *   - the setup's own closes: 2+ with mean <= 0 -> 0;
     *   - the lane's recent closes: 2+ with mean <= 0 and at least two in three losses -> 0; 2+ with mean <= 0 -> 0.25
     *     (under the 0.5 a setup needs to overrule a live refusal).
     * Re-read every call: authority returns with the realised record.
     */
    fun setupRealisedCap8291(setupN: Double, setupMean: Double, laneN: Double, laneMean: Double, laneLosses: Double): Double {
        if (setupN >= 2.0 && setupMean.isFinite() && setupMean <= 0.0) return 0.0
        if (laneN >= 2.0 && laneMean.isFinite() && laneMean <= 0.0) {
            return if (laneLosses * 3.0 >= laneN * 2.0) 0.0 else LANE_LOSING_CAP_8291
        }
        return 1.0
    }
    const val LANE_LOSING_CAP_8291 = 0.25

    /** V5.0.8291 — the realised authority cap of ([laneRaw], [setup]) in the account mode, read lock-free. */
    fun setupRealisedCap8291(laneRaw: String, setup: String): Double {
        val lane = canon(laneRaw)
        val s = realisedBySetup8187["$lane|$setup"]
        // V5.0.9621 (R185) — a setup's authority is capped by its OWN live closes only; the lane's other setups' closes are
        // another coin's result (owner, 18 Dec: "no aggregate data"). The pure rule and its lane arms are unchanged.
        return setupRealisedCap8291(s?.getOrNull(0) ?: 0.0, s?.getOrNull(1) ?: Double.NaN, 0.0, Double.NaN, 0.0)
    }

    /** V5.0.8187 — the lane's executable offset (points), read lock-free (0 until measured). */
    fun executableOffset8187(laneRaw: String): Double = execOffsetByLane8187[canon(laneRaw)] ?: 0.0

    /** V5.0.8187 — [closes, mean realised %] of (lane, setup) in the account mode, read lock-free; null when none. */
    fun setupRealised8187(laneRaw: String, setup: String): DoubleArray? = realisedBySetup8187["${canon(laneRaw)}|$setup"]
    private val realisedSeries9636 = ConcurrentHashMap<String, DoubleArray>()   // "LANE|SETUP" -> realised closes, oldest first
    /** V5.0.9636 — the realised live closes (net %) of (lane, setup) in the account mode, read lock-free; null when none. */
    fun setupSeries9636(laneRaw: String, setup: String): DoubleArray? = realisedSeries9636["${canon(laneRaw)}|$setup"]
    /** V5.0.8295 — [closes, mean realised %] of every attributed close of the lane in the account mode (LaneRealisedGovernor8295). */
    fun laneRealised8295(laneRaw: String): DoubleArray? = LaneRealisedGovernor8295.laneOf8295(realisedBySetup8187, canon(laneRaw))

    private val execRefreshing8325 = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Recompute every lane's offset and the setups' realised records; apply them to the books.
     * V5.0.8325 §LOCK_ONLY_FOR_SMALL_STATE — never call while holding the lock (onLabel and onCanonicalClose call it after
     * theirs): the other components' cost reads (CostLedger7962, NetEdge8030, EntryChase7961, ForwardReturnLabeler7731) run
     * BEFORE the lock, the grade-book reads and the book writes under it, the ponds after it (copied rows, 30 s cache). One
     * refresh at a time; a concurrent caller skips (the next label or close re-runs it).
     */
    private fun refreshExecutable8187(nowMs: Long) {
        if (nowMs - lastExecRefresh8187 < EXEC_REFRESH_MS_8187) return
        if (!execRefreshing8325.compareAndSet(false, true)) return
        try {
            lastExecRefresh8187 = nowMs
            val mode = accountMode8077()
            val lanes = synchronized(this) { (board.books.keys + gradeBook8144.lanes8187()).toSet() }
            val costs = HashMap<String, DoubleArray>(lanes.size * 2)
            for (lane in lanes) {
                // The labels' charge already holds the chase when they were not re-based at a measured latency: so does the ticket's.
                val charged = try { com.lifecyclebot.engine.truth.CostLedger7962.labelChargedCostPct8153(lane) } catch (_: Throwable) { Double.NaN }
                val atTicket = try {
                    com.lifecyclebot.engine.truth.NetEdge8030.costPct8030(lane, com.lifecyclebot.engine.truth.NetEdge8030.DEFAULT_TICKET_SOL, 0.0)
                } catch (_: Throwable) { Double.NaN }
                val chase = try {
                    if (com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.rebaseClearsChase8094(com.lifecyclebot.engine.truth.EntryChase7961.laneLatencyMs8094(lane))) 0.0
                    else com.lifecyclebot.engine.truth.EntryChase7961.lanePenaltyPct7961(lane)
                } catch (_: Throwable) { 0.0 }
                costs[lane] = doubleArrayOf(charged, atTicket, chase)
            }
            synchronized(this) {
                for (lane in lanes) {
                    val c = costs[lane] ?: continue
                    val sf = gradeBook8144.pairedShortfall8187(lane, mode)
                    val off = execOffset8187(costGap8187(c[1], c[2], c[0]), sf[0], sf[1])
                    execOffsetByLane8187[lane] = off
                    board.books[lane]?.applyOffset8187(off)
                    val fresh8295 = gradeBook8144.realisedBySetup8187(lane, mode)  // V5.0.8295 — a setup absent in this mode drops (no paper/live carry-over)
                    realisedBySetup8187.keys.removeIf { it.startsWith("$lane|") && it.substringAfter('|') !in fresh8295 }
                    for (setup in fresh8295.entries) realisedBySetup8187["$lane|${setup.key}"] = setup.value
                    val series9636 = gradeBook8144.realisedSeriesBySetup9636(lane, mode)   // V5.0.9636 — the stake's own record
                    realisedSeries9636.keys.removeIf { it.startsWith("$lane|") && it.substringAfter('|') !in series9636 }
                    for (setup in series9636.entries) realisedSeries9636["$lane|${setup.key}"] = setup.value
                    // V5.0.8291 — the lane's own recent realised closes in this mode (every setup), for the setup authority cap.
                    realisedByLane8291[lane] = laneRealised8291(gradeBook8144.realisedSeries(lane, null, null, mode))
                }
                for ((k, st) in jointBook7961) st.readOffset8187 = execOffsetByLane8187[k.substringBefore('|')] ?: 0.0
                for ((k, st) in vetoBook) st.readOffset8187 = if ('@' in k) execOffsetByLane8187[k.substringAfterLast('@')] ?: 0.0 else 0.0
            }
            try { refreshPonds8324(lanes) } catch (_: Throwable) { inc("TAIL_POND_REFRESH_FAILED_8324") }  // V5.0.8324 / 8325 — outside the lock
            try { rankings8325(nowMs) } catch (_: Throwable) {}  // V5.0.8325 — the ranking cache the buckets peek, off the hot path
            inc("EXEC_OFFSETS_REFRESHED_8187")
        } finally { execRefreshing8325.set(false) }
    }

    /** V5.0.8187 — "LANE offset(gap/shortfall n)" for the status line. */
    private fun execLine8187(): String = execOffsetByLane8187.entries.filter { it.value > 0.05 }.sortedByDescending { it.value }.take(8)
        .joinToString(" · ") { "${it.key} -${"%.1f".format(it.value)}pt" }.ifBlank { "none measured" }

    // ── V5.0.8187 §AUTHORITY_GRADUATION — which gate holds each lane's STRONG authority at zero ──

    /**
     * Caller holds the lock. The first gate keeping [lane]'s STRONG-side authority at 0, as a stable code (counted on every
     * decision-time read as AUTHORITY_BLOCKED_8187_<lane>_<code>): INVERTED, LABEL_N (under 15 STRONG grades), LABEL_EDGE,
     * CALIBRATION, REALISED_NEGATIVE, WF_<verdict>, OWNER_REALISED; OPEN when nothing blocks.
     */
    private fun blockCode8187(lane: String): String {
        val mode = accountMode8077()
        val b = board.books[lane] ?: return "NO_BOOK"
        if (board.inverted7948(lane, mode)) return "INVERTED"
        if (!(board.evidenceFor8025(lane, mode) > 0.0)) {
            return if (b.byBucket[CortexScoreboard7885.Bucket.STRONG.ordinal].n < CortexScoreboard7885.GRAD_MIN_N_7955) "LABEL_N" else "LABEL_EDGE"
        }
        if (calibration.suspends8372(lane, MIN_CONSISTENT_SLOPE, executableOffset8187(lane))) return "CALIBRATION"
        val s = board.realized["$mode|$lane"]?.getOrNull(CortexScoreboard7885.Bucket.STRONG.ordinal)
        if (s != null && CortexRealisedAuthority8136.verdict8136(s.n, s.mean(),
                if (s.n > 1.0) kotlin.math.sqrt(s.variance() / s.n) else Double.POSITIVE_INFINITY) == CortexRealisedAuthority8136.Verdict8136.DENIED_REALISED_NEGATIVE) return "REALISED_NEGATIVE"
        val wf = walkForward8144(lane, null)
        if (!wf.validated) return "WF_${wf.verdict.name}"
        if (!(ownerRealisedCap8153(lane, null) > 0.0)) return "OWNER_REALISED"
        return "OPEN"
    }

    /** Caller holds the lock. "LANE code[numbers]" for the top lanes: what the next gate needs to see. */
    private fun blockLine8187(): String = board.books.entries.sortedByDescending { it.value.byBucket.sumOf { b -> b.n } }.take(8)
        .joinToString(" · ") { (lane, b) ->
            val code = blockCode8187(lane)
            val strong = CortexScoreboard7885.Bucket.STRONG.ordinal
            val c = gradeBook8144.cohortCounts8187(lane, strong)
            val detail = when {
                code == "LABEL_N" -> "strongN=${b.byBucket[strong].n.toInt()}/${CortexScoreboard7885.GRAD_MIN_N_7955}"
                code == "LABEL_EDGE" -> "strong=${CortexLedger7885.fmt8187(b.byBucket[strong])} neutral=${CortexLedger7885.fmt8187(b.byBucket[CortexScoreboard7885.Bucket.NEUTRAL.ordinal])}"
                code == "CALIBRATION" -> "slope=${"%.2f".format(calibration.slope(lane))}<$MIN_CONSISTENT_SLOPE"
                code.startsWith("WF_") || code == "OPEN" -> "exec=${c[0]}/${CortexWalkForward8144.MIN_SERIES_N_8187} lost=${c[1]} lateFirst=${c[2]} lateRead=${c[3]} " +
                    "resolved=${"%.2f".format(gradeBook8144.resolvedShare(lane, strong))}/${CortexWalkForward8144.MIN_RESOLVED_SHARE_8144}"
                else -> "realisedStrong=${CortexLedger7885.fmt8187(board.realized["${accountMode8077()}|$lane"]?.getOrNull(strong) ?: CortexLedger7885.realisedStat8187())}"
            }
            "$lane $code[$detail]"
        }.ifBlank { "-" }

    /** V5.0.8187 — graded decisions per hour since this process loaded the Cortex. */
    fun gradedPerHour8187(nowMs: Long = System.currentTimeMillis()): Double {
        val hours = (nowMs - loadedAtMs8169).coerceAtLeast(60_000L) / 3_600_000.0
        return graded.get() / hours
    }

    /** Pure (V5.0.8187): the share of this session's eligible closes that found their entry verdict (NaN with none). */
    fun bindingRate8187(bound: Long, unmatched: Long): Double = if (bound + unmatched <= 0L) Double.NaN else bound.toDouble() / (bound + unmatched)

    /** V5.0.8187 — realised binding this session: rate, recoveries, deferred binds, and boot replays counted apart. */
    fun bindingLine8187(): String {
        val bound = counterSum8169("REALIZED_LIVE") + counterSum8169("REALIZED_PAPER")
        val miss = counterSum8169("REALIZED_UNMATCHED")
        val rate = bindingRate8187(bound, miss)
        return "binding8187[rate=${if (rate.isFinite()) "%.0f%%".format(rate * 100.0) else "-"} bound=$bound unmatched=$miss " +
            "fromDecisionRecord=${counterSum8169("REALIZED_BOUND_FROM_DECISION_RECORD_8187")} deferredRead=${counterSum8169("REALIZED_BOUND_DEFERRED_READ_8187")} " +
            "lateReadBound=${counterSum8169("ENTRY_BOUND_LATE_READ_8187")} replays[filed=${counterSum8169("REALIZED_REPLAY_ALREADY_FILED_8187")} " +
            "unmatched=${counterSum8169("REALIZED_REPLAY_UNMATCHED_8187")}]] " + com.lifecyclebot.engine.truth.GradeBind8332.line8332()
    }

    /** V5.0.8187 — the scoreboard card's one-line pulse: graded per hour and this session's realised binding rate. */
    private fun cardLine8187(): String {
        val bound = counterSum8169("REALIZED_LIVE") + counterSum8169("REALIZED_PAPER")
        val rate = bindingRate8187(bound, counterSum8169("REALIZED_UNMATCHED"))
        return "8187: graded/h=${"%.1f".format(gradedPerHour8187())} binding=${if (rate.isFinite()) "%.0f%%".format(rate * 100.0) else "-"} " +
            "clampedAtIngestion=${counterSum8169("LABEL_CLAMPED_AT_INGESTION_8187")} lost=${counterSum8169("LABEL_LOST_")} (robust means; ~raw = stored mean the cap rules out)"
    }

    /** V5.0.8187 — the Cortex's own data economy: this process's credits per assessed / graded decision, first-block share. */
    fun economyLine8187(): String {
        val credits = try { com.lifecyclebot.engine.LoadTelemetry8169.sessionCredits8187() } catch (_: Throwable) { 0.0 }
        val bundle = try { com.lifecyclebot.engine.LoadTelemetry8169.sessionCreditsBy8187("BundleDetector") } catch (_: Throwable) { 0.0 }
        val n = assessed.get(); val g = graded.get()
        return "session8187[credits=${"%.0f".format(credits)} perAssessed=${if (n > 0) "%.1f".format(credits / n) else "-"} " +
            "perGraded=${if (g > 0) "%.1f".format(credits / g) else "-"} firstBlockVoter=${"%.0f".format(bundle)}] " +
            "gradedPerHour=${"%.1f".format(gradedPerHour8187())}"
    }

    /** V5.0.7955 — this lane's graduated Cortex authority in [0, 1] (0 when unread or inconsistent). */
    fun fractionFor7955(laneRaw: String): Double =
        try { ensureLoaded(); synchronized(this) { laneFraction7955(canon(laneRaw)) } } catch (_: Throwable) { 0.0 }

    // ── Cortex v8: capital allocation (V5.0.7902) ──
    //
    // The wallet funds only a few route-minimum trades at a time. When the free
    // cash left would fund just one more, and this lane's record proves its
    // STRONG reads beat its NEUTRAL reads, a NEUTRAL candidate does not take the
    // last slot: it stays free for a STRONG one (rule C5).
    private const val ROUTE_MIN_USD = 5.0
    private const val ROUTE_MIN_FALLBACK_SOL = 0.0435

    private fun lastSlot(ts: TokenState): Boolean = try {
        val solUsd = com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
        val routeMin = com.lifecyclebot.engine.truth.EconomicUnitInvariant7061.usdToSol(ROUTE_MIN_USD, solUsd)
            .takeIf { it.isFinite() && it > 0.0 } ?: ROUTE_MIN_FALLBACK_SOL
        val free = com.lifecyclebot.engine.WalletCapacitySeal7868.freeCashFor(ts.mint, com.lifecyclebot.engine.BotService.status.walletSol)
        free.isFinite() && free >= routeMin && free < 2.0 * routeMin
    } catch (_: Throwable) { false }

    /**
     * V5.0.8269 — return REFUSE power only on tradeable, on-time, first-of-episode
     * labels that were negative in BOTH the training and later held-out span.
     * CortexScoreboard7885's old decayed aggregate remains shadow telemetry:
     * it cannot enforce a live veto from repeat-inflated pre-8146 samples.
     * Caller holds Cortex's lock.
     */
    private fun refusalAuthority8269(lane: String, runnerLane: Boolean, paper: Boolean, relative: Boolean = false): Boolean {
        if (!refuseCoverage8392(lane)) return false
        val refuse = CortexScoreboard7885.Bucket.REFUSE.ordinal
        val neutral = CortexScoreboard7885.Bucket.NEUTRAL.ordinal
        val strong = CortexScoreboard7885.Bucket.STRONG.ordinal
        val xs = gradeBook8144.executableTimed8196(lane, null, refuse, scoreVersion = CortexForwardEpoch8521.SCORE_VERSION)
        val rivals = gradeBook8144.executableTimed8196(lane, null, neutral, scoreVersion = CortexForwardEpoch8521.SCORE_VERSION) +
            gradeBook8144.executableTimed8196(lane, null, strong, scoreVersion = CortexForwardEpoch8521.SCORE_VERSION)
        val gross = gradeBook8144.executableGrossSeries8198(lane, null, refuse, scoreVersion = CortexForwardEpoch8521.SCORE_VERSION)
        val runnerRate = if (gross.isEmpty()) 0.0 else
            gross.count { it >= CortexLedger7885.RUNNER_GROSS_PCT }.toDouble() / gross.size.toDouble()
        val minN = if (relative) CortexScoreboard7885.RELATIVE_MIN_N_8019
            else if (paper) CortexScoreboard7885.MIN_N_PAPER else CortexScoreboard7885.MIN_N_LIVE
        return CortexRefusalTruth8269.proven8269(xs, rivals, gradeBook8144.resolvedShare(lane, refuse, scoreVersion = CortexForwardEpoch8521.SCORE_VERSION),
            minN, runnerLane, runnerRate, relative)
    }

    /**
     * V5.0.8310 — why this lane's REFUSE power is kept in shadow (CortexInversion8310): its STRONG reads are proven
     * inverted, or its REFUSE column (lane, or the [setup]'s joint cells) reads above its STRONG column. Null: it binds.
     * Caller holds the lock.
     */
    private fun refuseShadow8310(lane: String, setup: String?): String? {
        val b = cohort8372(lane)
        val r = b[CortexScoreboard7885.Bucket.REFUSE.ordinal]
        val s = b[CortexScoreboard7885.Bucket.STRONG.ordinal]
        val setupCohort = if (setup.isNullOrBlank()) null else cohort8372(lane, setup)
        val rs = setupCohort?.get(CortexScoreboard7885.Bucket.REFUSE.ordinal)
        val ss = setupCohort?.get(CortexScoreboard7885.Bucket.STRONG.ordinal)
        return CortexInversion8310.shadowWhy8310(
            invertedCurrent8372(lane),
            r.n, r.mean(), s.n, s.mean(),
            rs?.n ?: 0.0, rs?.mean() ?: Double.NaN, ss?.n ?: 0.0, ss?.mean() ?: Double.NaN,
        )
    }

    /** V5.0.8310 — LIVE: a REFUSE-column refusal on an inverted lane / setup is counted and kept in shadow (true). */
    private fun shadowInvertedRefusal8310(ts: TokenState, a: Assessment): Boolean = try {
        val setup = try { LanePlaybook7907.selectedSetup8094(ts, a.lane, System.currentTimeMillis()) } catch (_: Throwable) { null }
        val why = synchronized(this) { refuseShadow8310(a.lane, setup) }
        if (why != null) { inc("SHADOW_REFUSE_INVERTED_8310"); CortexInversion8310.noteShadowed8310(a.lane, why) }
        why != null
    } catch (_: Throwable) { false }

    /**
     * Called first by LiveEdgeGate7877.liveRefusal (both modes). Non-null means
     * the Cortex refuses this entry under a named rule.
     */
    fun entryRefusal(ts: TokenState, laneRaw: String, paper: Boolean): String? {
        return try {
            CortexAudit8169.call("ENTRY_REFUSAL")
            val operator8522 = operatorDecision8522(ts.mint, laneRaw, ts)
            if (operator8522?.action == com.lifecyclebot.engine.NativeOpportunityPolicy8522.Action.REFUSE) {
                return if (!paper && ts.safety.tier == com.lifecyclebot.engine.SafetyTier.HARD_BLOCK)
                    "CORTEX_7885_C1_HARD_SAFETY_${canon(laneRaw)}"
                else "CORTEX_8522_OPERATOR_INVERSE_OPPORTUNITY_${canon(laneRaw)}"
            }
            val operatorTake8522 = operator8522?.action == com.lifecyclebot.engine.NativeOpportunityPolicy8522.Action.TAKE_CANDIDATE
            // V5.0.8539 — LIVE: no Cortex refusal (hard safety excepted) until it beats the main stack (CortexVsStack8539).
            if (nativeOwnsSelection8506(laneRaw) || (!paper && !provenOverStack8539(laneRaw))) {
                cachedOrSchedule(ts, laneRaw)
                return if (!paper && ts.safety.tier == com.lifecyclebot.engine.SafetyTier.HARD_BLOCK)
                    "CORTEX_7885_C1_HARD_SAFETY_${canon(laneRaw)}" else null
            }
            // V5.0.7930 — LIVE never proceeds without a read: a first-seen live candidate
            // (fast lane, launch-heat promotion) used to be admitted on a cache miss.
            val a = cachedOrSchedule(ts, laneRaw) ?: (if (!paper) assess(ts, laneRaw) else null) ?: run {
                CortexAudit8169.noteGate(canon(laneRaw), read = false, refuseBucket = false, authority = false, refused = false)
                return null
            }
            // V5.0.8279 §SELECT_LIKE_8114 — the 8085–8114 builds vetoed on the scoreboard's own REFUSE record (n >= 40 live,
            // mean + SE below zero, below the lane's other reads, no runner tail). 8269 replaced that with the held-out
            // proof alone and the live veto went silent (8261: shadow refuse=1557, refusedLive=0, live WR 18 %). A
            // refusal protects capital: EITHER proof now carries it. The held-out proof stays for the scoreboard columns.
            val proven = synchronized(this) {
                (refusalCurrent8372(a.lane, a.runnerLane, paper) || refusalAuthority8269(a.lane, a.runnerLane, paper)) && consistent(a.lane)
            }
            // V5.0.8019 — or the relative bar: this lane's REFUSE reads sit measurably below its other reads while
            // its STRONG reads hold authority. Live only (paper already refuses at 20).
            val relative8019 = !paper && !proven && synchronized(this) {
                (relativeRefusalCurrent8372(a.lane, a.runnerLane) ||
                    // A shadowed STRONG side cannot authorize an early relative veto.
                    (heldFraction8153(a.lane) >= OVERRULE_FRACTION_7955 &&
                        refusalAuthority8269(a.lane, a.runnerLane, paper = false, relative = true))) && consistent(a.lane)
            }
            val rule0 = constitutionRefusal(a, ts, paper, (proven || relative8019) && !operatorTake8522, operatorTake8522)?.let { if (it == "C3_PROVEN_NEGATIVE_EDGE" && relative8019) "C3_RELATIVE_REFUSE_8019" else it }
                ?: try { CortexTiming7900.waitRefusal(a) } catch (_: Throwable) { null }
            val rule = if (!paper && CortexInversion8310.refuseColumnRule8310(rule0) && shadowInvertedRefusal8310(ts, a)) null else rule0  // V5.0.8310
            // V5.0.8169 — per-lane gate reach: 8168 showed Rp/Rl on most lanes and did refused=0; this proves which lanes'
            // REFUSE reads ever meet the gate and whether the power held there.
            CortexAudit8169.noteGate(a.lane, true, a.bucket == CortexScoreboard7885.Bucket.REFUSE, proven || relative8019, rule != null)
            if (rule == null) {
                if (a.bucket == CortexScoreboard7885.Bucket.REFUSE) inc(if (paper) "SHADOW_REFUSE_PAPER" else "SHADOW_REFUSE_LIVE")
                noteEntryRead(ts.mint, paper, a)
                return null
            }
            val mode = if (paper) "PAPER" else "LIVE"
            inc("REFUSED_${mode}_$rule")
            try {
                PipelineHealthCollector.labelInc("CORTEX_7885_REFUSED_${mode}_$rule")
                if (com.lifecyclebot.engine.ForensicEmitRateLimiter6356.shouldEmit("CORTEX_7885", "${a.lane}|${ts.mint}")) {
                    ForensicLogger.lifecycle(
                        "CORTEX_7885_REFUSED",
                        "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=${a.lane} mode=$mode rule=$rule edge=${"%.2f".format(a.fused.edgePct)} " +
                            "pWin=${"%.2f".format(a.fused.pWin)} runner=${"%.2f".format(a.fused.runnerRate)} effVoters=${"%.1f".format(a.fused.effectiveVoters)} top=${a.fused.top.joinToString(",")}",
                    )
                }
            } catch (_: Throwable) {}
            "CORTEX_7885_${rule}_${a.lane}"
        } catch (_: Throwable) { null }
    }

    /**
     * V5.0.8326 — retired compatibility mode: the 8114 (379ad2fa0) LIVE entry refusal. The scoreboard's own refusal authority or
     * the 8019 relative bar, then the constitution / timing rules; no 8269 held-out proof, no 8310 inverted-column
     * stand-down. Read only by retired compatibility gate (live meme lanes while the mode is ON). Counted, never logged twice.
     */

    /**
     * Called by LiveEdgeGate7877 when it would refuse a LIVE entry. True means the
     * Cortex's proven STRONG record overrules that edge refusal for this candidate.
     */
    /** Pure (V5.0.8094): have this lane x setup's own STRONG reads lost (5+ graded, mean + SE below zero)? */
    fun strongSetupNegative8094(n: Double, meanPct: Double, sePct: Double): Boolean =
        n >= 5.0 && meanPct.isFinite() && sePct.isFinite() && meanPct + sePct < 0.0

    fun overrulesEdgeRefusal(ts: TokenState, laneRaw: String, refusal: String): Boolean {
        if (operatorDecision8522(ts.mint, laneRaw, ts) != null) return false
        if (nativeOwnsSelection8506(laneRaw)) return false
        return try {
            CortexAudit8169.call("OVERRULE")  // V5.0.8169
            val a = cachedOrSchedule(ts, laneRaw) ?: return false
            if (a.bucket != CortexScoreboard7885.Bucket.STRONG) return false
            if (a.staleMark || ts.safety.tier == com.lifecyclebot.engine.SafetyTier.HARD_BLOCK) return false
            // V5.0.7955 — partial authority overrules soft edge refusals only: never a hard
            // safety / rug / route refusal, never a Mayhem Mode coin.
            if (!softBlock(refusal, false)) return false
            if (com.lifecyclebot.engine.MayhemMode7943.liveRefusal(ts) != null) return false
            val laneFraction8083 = synchronized(this) { laneFraction7955(a.lane) }
            // V5.0.8083 §CANDIDATE_SPECIFIC_AUTHORITY — the Cortex's record on THIS candidate's own setup (its STRONG reads
            // in lane x setup) may carry the soft exception even where the lane-wide record is too thin or diluted
            // (8082: SHITCOIN STRONG n72 +12.3% held lane authority 0). Same graduated, SE-aware, cost-margined test as
            // the lane, on the setup's own cell; calibration and inversion still gate it. Never a hard refusal.
            // V5.0.8094 — the setup this candidate TRADES as (best proven fired setup, else the classified one).
            val setup8083 = try { LanePlaybook7907.selectedSetup8094(ts, a.lane, System.currentTimeMillis()) } catch (_: Throwable) { null }
            // V5.0.8094 forensic — a STRONG lane read never overrules for a setup whose OWN record is negative: the
            // playbook's proven-losing setup, or the Cortex's own STRONG reads on this lane x setup losing (8093:
            // SHITCOIN / EXPRESS STRONG on LAUNCH_CONTINUATION negative while the lane bucket read +28% / +125%).
            val negSetup8094 = setup8083 != null && (
                (try { LanePlaybook7907.provenLosingSetupRefusal8079(ts, a.lane) } catch (_: Throwable) { null }) != null ||
                    synchronized(this) { cohort8372(a.lane, setup8083)[CortexScoreboard7885.Bucket.STRONG.ordinal] }
                        ?.let { st -> strongSetupNegative8094(st.n, st.mean(), if (st.n > 1.0) kotlin.math.sqrt(st.variance() / st.n) else Double.POSITIVE_INFINITY) } == true)
            if (negSetup8094) {
                inc("OVERRIDE_REFUSED_NEGATIVE_SETUP_8094")
                try {
                    PipelineHealthCollector.labelInc("CORTEX_OVERRIDE_REFUSED_NEGATIVE_SETUP_8094_${a.lane}")
                    ForensicLogger.lifecycle("CORTEX_OVERRIDE_REFUSED_NEGATIVE_SETUP_8094",
                        "candidate=${ts.mint} sym=${ts.symbol} lane=${a.lane} setup=$setup8083 superseded=${refusal.take(60)} action=refusal_stands")
                } catch (_: Throwable) {}
                return false
            }
            val cell8083 = setup8083?.let { synchronized(this) { setupCellAuthority8083(a.lane, it) } }
            // Both paths now use the one frozen-verdict test; the historical stacked proof remains diagnostic only.
            val fraction = maxOf(laneFraction8083, cell8083?.fraction ?: 0.0)
            // V5.0.7955 review — a lane's own PROVEN_LOSING / PROVEN_NEGATIVE record yields only to full authority.
            // V5.0.8016 — watch-first's measured-negative cell is a proven record too.
            val provenRefusal = refusal.contains("PROVEN_LOSING") || refusal.contains("PROVEN_NEGATIVE") || refusal.contains("CELL_NEGATIVE") || refusal.contains("BAND_NEGATIVE")
            if (fraction < OVERRULE_FRACTION_7955 || (provenRefusal && fraction < 1.0)) {
                // V5.0.8026 — no override authority yet (maturity): the coin may still be bought at FIRST SIGHT as a
                // route-minimum runner probe when evidence, EV, win rate, data integrity and the cash caps all clear.
                if (firstSight8026(a, ts, refusal)) { inc("FIRST_SIGHT_8026"); return true }
                inc(if (fraction < OVERRULE_FRACTION_7955) "SHADOW_OVERRULE_LIVE" else "SHADOW_OVERRULE_PROVEN_7955"); return false
            }
            inc("OVERRULED_LIVE")
            if (fraction < 1.0) inc("PARTIAL_AUTHORITY_OVERRULE_7955")
            val viaCell8083 = cell8083 != null && cell8083.fraction > laneFraction8083
            if (viaCell8083) inc("SETUP_CELL_OVERRULE_8083")
            // V5.0.8083 — every successful override is explained: candidate, setup, evidence, expected net edge,
            // authority contribution and the soft rule it superseded.
            try {
                ForensicLogger.lifecycle(
                    "CORTEX_OVERRIDE_EXPLAINED_8083",
                    "candidate=${ts.mint} sym=${ts.symbol} lane=${a.lane} setup=${setup8083 ?: "UNCLASSIFIED"} " +
                        "authority=${"%.3f".format(fraction)} source=${if (viaCell8083) "SETUP_CELL" else "LANE"} laneAuthority=${"%.3f".format(laneFraction8083)} " +
                        "cell=${cell8083?.let { "n=${"%.0f".format(it.n)} mean=${"%+.2f".format(it.mean)}% se=${"%.2f".format(it.se)} baseline=${"%+.2f".format(it.baseline)}% expectedNetEdge=${"%+.2f".format(it.mean - it.baseline)}%" } ?: "none"} " +
                        "fusedEdge=${"%+.2f".format(a.fused.edgePct)}% superseded=${refusal.take(80)}",
                )
            } catch (_: Throwable) {}
            try {
                PipelineHealthCollector.labelInc("CORTEX_7885_OVERRULED_EDGE_${a.lane}")
                ForensicLogger.lifecycle(
                    "CORTEX_7885_OVERRULED_EDGE",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=${a.lane} edge=${"%.2f".format(a.fused.edgePct)} auth=${"%.2f".format(fraction)} was=${refusal.take(60)} top=${a.fused.top.joinToString(",")}",
                )
            } catch (_: Throwable) {}
            true
        } catch (_: Throwable) { false }
    }

    /**
     * V5.0.8078 — the lane-wide live loss book (LiveTruth8064) yields ONLY to full, evidence-earned Cortex authority:
     * a STRONG, fresh read on a lane that is calibrated, not inverted and holds authority 1.0 (full proof on 1,000+
     * lifetime STRONG grades). No partial authority, no first-sight probe, never a hard safety / route / Mayhem refusal.
     * Authority is re-read every call, so it is lost the moment the record stops supporting it.
     */
    fun fullAuthorityOverrules8078(ts: TokenState, laneRaw: String, refusal: String): Boolean {
        if (operatorDecision8522(ts.mint, laneRaw, ts) != null) return false
        if (nativeOwnsSelection8506(laneRaw)) return false
        return try {
            CortexAudit8169.call("FULL_AUTHORITY")  // V5.0.8169
            val a = cachedOrSchedule(ts, laneRaw) ?: return false
            if (a.bucket != CortexScoreboard7885.Bucket.STRONG) return false
            if (a.staleMark || ts.safety.tier == com.lifecyclebot.engine.SafetyTier.HARD_BLOCK) return false
            if (!softBlock(refusal, false)) return false
            if (com.lifecyclebot.engine.MayhemMode7943.liveRefusal(ts) != null) return false
            val fraction = synchronized(this) { laneFraction7955(a.lane) }
            if (fraction < 1.0) { inc("SHADOW_FULL_AUTHORITY_8078"); return false }
            inc("FULL_AUTHORITY_OVERRULED_8078")
            try {
                PipelineHealthCollector.labelInc("CORTEX_FULL_AUTHORITY_OVERRULED_8078_${a.lane}")
                ForensicLogger.lifecycle(
                    "CORTEX_FULL_AUTHORITY_OVERRULED_8078",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=${a.lane} edge=${"%.2f".format(a.fused.edgePct)} was=${refusal.take(60)}",
                )
            } catch (_: Throwable) {}
            true
        } catch (_: Throwable) { false }
    }

    /** V5.0.8026 — FirstSight8026 with this lane's evidence, STRONG record and maturity. */
    private fun firstSight8026(a: Assessment, ts: TokenState, refusal: String): Boolean = try {
        val (evidence, strong, maturity) = synchronized(this) {
            val s = cohort8372(a.lane)[CortexScoreboard7885.Bucket.STRONG.ordinal]
            val copy = CortexLedger7885.realisedStat8187().also { c -> c.decode(s.encode()) }
            // V5.0.8034 — -1 marks an inconsistent Cortex or an inverted lane: first sight never fires there.
            Triple(if (consistent(a.lane) && !invertedCurrent8372(a.lane)) evidenceCurrent8372(a.lane) else -1.0,
                copy, CortexScoreboard7885.maturity8025(s.n))
        }
        // V5.0.8144 — no first-sight buy where the lane's STRONG closes lost or its STRONG reads trail a rival out of sample.
        val barred8144 = synchronized(this) { firstSightBarred8144(a.lane) }
        if (barred8144) inc("FIRST_SIGHT_BARRED_8144")
        FirstSight8026.grant8026(ts, a.lane, refusal, if (barred8144) -1.0 else evidence, strong, maturity)
    } catch (_: Throwable) { false }

    // ── Cortex v13: paper choice (v1 Phase 4, V5.0.7915) ──
    //
    // Until now the Cortex only refused. In PAPER it now also CHOOSES: a
    // candidate the legacy stack blocked on a soft (confidence / edge) reason,
    // or that its lane declined, is admitted as a paper position when the
    // Cortex reads it STRONG and that lane's STRONG record is proven on forward
    // labels (the overrule bar) and the Cortex is self-consistent. One choice
    // per lane per [CHOICE_SPACING_MS]. Never in LIVE, never over a hard block
    // (safety, rug, route, mode, size), never on a stale mark. Its positions are
    // booked as PAPER_CHOSEN on whole-position closes, so the choice itself is
    // graded on real exits before anything like it is let near live money.
    private const val CHOICE_SPACING_MS = 5L * 60_000L
    private val lastChoiceAt = ConcurrentHashMap<String, Long>()
    private val chosen = ConcurrentHashMap<String, Long>()   // mint -> chosen at

    /** Pure: is a legacy block soft enough for a proven Cortex read to override in paper? */
    fun softBlock(blockReason: String?, hardLevel: Boolean): Boolean {
        if (hardLevel) return false
        val r = (blockReason ?: return true).uppercase()
        return listOf("HARD", "RUG", "TOKEN_MAP", "ROUTE", "SAFETY", "HONEYPOT", "FREEZE", "MINT_AUTH", "KILL", "PAUSE", "WALLET", "BALANCE", "DUPLICATE", "OPEN_POSITION", "CAPACITY")
            .none { r.contains(it) }
    }

    /** FinalDecisionGate (PAPER only): true admits this soft-blocked candidate as the Cortex's choice. */
    fun paperChoice(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (operatorDecision8522(ts.mint, laneRaw, ts) != null) return false
        if (nativeOwnsSelection8506(laneRaw)) return false
        return try {
            CortexAudit8169.call("PAPER_CHOICE")  // V5.0.8169
            val a = cachedOrSchedule(ts, laneRaw, nowMs) ?: return false
            if (a.bucket != CortexScoreboard7885.Bucket.STRONG) return false
            if (a.staleMark || ts.safety.tier == com.lifecyclebot.engine.SafetyTier.HARD_BLOCK) return false
            // V5.0.7955 — the same graduated threshold as the live overrule.
            val proven = synchronized(this) { laneFraction7955(a.lane) >= OVERRULE_FRACTION_7955 }
            if (!proven) { inc("SHADOW_PAPER_CHOICE"); return false }
            val last = lastChoiceAt[a.lane] ?: 0L
            if (nowMs - last < CHOICE_SPACING_MS) { inc("PAPER_CHOICE_SPACED"); return false }
            lastChoiceAt[a.lane] = nowMs
            if (chosen.size > 2_000) chosen.entries.removeIf { nowMs - it.value > PENDING_TTL_MS * 4 }
            chosen[ts.mint] = nowMs
            noteEntryRead(ts.mint, true, a)
            inc("PAPER_CHOSEN_${a.lane}")
            try {
                PipelineHealthCollector.labelInc("CORTEX_7915_PAPER_CHOSEN_${a.lane}")
                ForensicLogger.lifecycle(
                    "CORTEX_7915_PAPER_CHOSEN",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=${a.lane} edge=${"%.2f".format(a.calibratedEdge)} pWin=${"%.2f".format(a.fused.pWin)} top=${a.fused.top.joinToString(",")}",
                )
            } catch (_: Throwable) {}
            true
        } catch (_: Throwable) { false }
    }

    // ── Cortex v5: interaction discovery ──
    //
    // Edge often lives in combinations ("strong flow AND young AND thin
    // holders"), which single-voter bins cannot see. For each lane the four
    // currently seated voters with the most authority are crossed pairwise: the
    // cross's raw value is the joint bin (bin_a x bins_b + bin_b), graded and
    // seated exactly like any voter — so a combination earns authority only by
    // out-of-sample skill beyond its parts. Crosses follow the seats: as the
    // seated set changes, new combinations are tried.
    private const val CROSS_TOP = 4

    /** Caller holds the lock. */
    private fun crossVotes(lane: String, raws: DoubleArray): List<CortexLedger7885.Vote> {
        val ids = CortexVoters7885.IDS
        val edges = CortexVoters7885.EDGES
        val evidence = CortexVoters7885.ALL.map { it.evidence }
        val top = ids.indices
            .filter { raws.getOrNull(it)?.isFinite() == true }
            .map { it to (ledger.seats["${ids[it]}|$lane"]?.authority() ?: 0.0) }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(CROSS_TOP)
            .map { it.first }
            .sortedBy { ids[it] }
        if (top.size < 2) return emptyList()
        val out = ArrayList<CortexLedger7885.Vote>()
        for (x in top.indices) for (y in x + 1 until top.size) {
            val a = top[x]; val b = top[y]
            val na = edges[a].size + 1; val nb = edges[b].size + 1
            val code = CortexLedger7885.binOf(edges[a], raws[a]) * nb + CortexLedger7885.binOf(edges[b], raws[b])
            val crossEdges = DoubleArray(na * nb - 1) { k -> k + 0.5 }
            out.add(CortexLedger7885.Vote("X_${ids[a]}__${ids[b]}", crossEdges, code.toDouble(), evidence[a] + evidence[b] + "cross"))
        }
        return out
    }

    // ── conviction sizing (plan v2 §D) ──

    // V5.0.7955 — 2.0 -> 2.5: proven edge compounds as size (still scaled by authority,
    // still under every downstream wallet / lane / share / liquidity cap).
    private const val CONVICTION_MAX_MULT = 2.5
    private const val KELLY_FRACTION = 0.25

    /** Pure: quarter-Kelly stake (SOL) from a proven record's mean/variance (percent units). */
    fun kellyStakeSol(meanPct: Double, variancePct2: Double, equitySol: Double): Double {
        if (!meanPct.isFinite() || !variancePct2.isFinite() || variancePct2 <= 0.0 || meanPct <= 0.0 || equitySol <= 0.0) return 0.0
        val f = KELLY_FRACTION * (meanPct / 100.0) / (variancePct2 / 10_000.0)
        return f.coerceIn(0.0, 1.0) * equitySol
    }

    /**
     * Size multiplier for a request on (mint, lane): > 1 only when this
     * candidate's decision-time read is STRONG AND the lane's STRONG record holds
     * authority (V5.0.7955: graduated, scaling the Kelly multiple), or the
     * candidate's setup / lane evidence is proven. Never below 1 (shrinking is not
     * a learning lever at the route minimum); at most 2.5x; downstream caps still apply.
     */
    fun convictionMult(mint: String, laneRaw: String, requestedSol: Double, equitySol: Double): Double {
        // V5.0.9811 (R272) — owner, 28 Dec 2026: "rebuild both in rust". The quarter-Kelly stake from a lane's STRONG record and
        // the evidence stake (cortexStake7893, provenEvidenceStake7948) sized a coin up to 2.5x on OTHER coins' pooled mean and
        // variance. A stake is sized by the coin's own nearest named coins (CaseBook9794, in native/aate_core) and nothing else.
        CortexAudit8169.call("CONVICTION")  // V5.0.8169
        return 1.0
    }

    /** Pure (V5.0.7955): the request scaled toward a Kelly stake by authority [fraction]: in [1, CONVICTION_MAX_MULT]. */
    fun graduatedMult7955(fraction: Double, kellyStakeSol: Double, requestedSol: Double): Double {
        if (!fraction.isFinite() || fraction <= 0.0) return 1.0
        val kellyMult = stakeMult7948(kellyStakeSol, requestedSol)
        return (1.0 + fraction.coerceAtMost(1.0) * (kellyMult - 1.0)).coerceIn(1.0, CONVICTION_MAX_MULT)
    }

    /**
     * The 7893 STRONG-record quarter-Kelly stake (SOL) on current equity and the lane's
     * graduated authority (V5.0.7955), or (0, 0) when the read or the record does not qualify.
     */
    private fun cortexStake7893(mint: String, lane: String, equitySol: Double): Pair<Double, Double> {
        val none = 0.0 to 0.0
        val a = assessCache["$mint|$lane"] ?: return none
        if (System.currentTimeMillis() - a.atMs > 60_000L) return none
        if (a.bucket != CortexScoreboard7885.Bucket.STRONG || a.staleMark) return none
        return synchronized(this) {
            // The sizing cohort is the same immutable version-1 STRONG verdicts shown and proved by the authority test.
            // Read at the current cost offset, including a cost refresh that did not add a new grade.
            val strong = gradeBook8144.bucketStats8372(a.lane, scoreVersion = CortexForwardEpoch8521.SCORE_VERSION)[CortexScoreboard7885.Bucket.STRONG.ordinal]
            // V5.0.7948 — the lane's authority (not inverted, self-consistent), not the bare STRONG record.
            val f = laneFraction7955(a.lane)
            if (f <= 0.0) {
                inc(if (invertedCurrent8372(a.lane)) "SUSPENDED_INVERTED_SIZE_UP_7948" else "SHADOW_SIZE_UP"); return none
            }
            if (refuseShadow8310(a.lane, null) != null) { inc("SUSPENDED_REFUSE_BEATS_STRONG_SIZE_UP_8310"); CortexInversion8310.noteSizeUpSuspended8310(a.lane); return none }  // V5.0.8310
            if (f < 1.0) inc("PARTIAL_AUTHORITY_SIZE_7955")
            // V5.0.8372 — never exceed this same current STRONG out-of-sample proof's own quarter-Kelly stake.
            // Keep the former size-only floor of 20 STRONG OOS observations even when bounded decision authority is
            // earned earlier. Calibration and realised revocation remain unchanged; no legacy cohort can lend the
            // new predictor profit or a larger stake. All downstream wallet/risk/route caps remain.
            val proof = authorityTest8366(a.lane)
            if (!proof.granted || proof.topN < 20 || !proof.topSe.isFinite()) {
                inc("SIZE_UP_REFUSED_UNVALIDATED_8187_${a.lane}"); return none
            }
            val variance = proof.topSe * proof.topSe * proof.topN
            minOf(kellyStakeSol(strong.mean(), strong.variance(), equitySol),
                kellyStakeSol(proof.topMean, variance, equitySol)) to f
        }
    }

    /**
     * V5.0.7948 §SIZE_COMPOUNDS_WHERE_THE_EDGE_IS_PROVEN.
     *
     * Owner goal: exponential wallet growth. The 7893 conviction size-up never
     * fired (5.0.7947: Cortex seated 0, size-up shadow 101, real 0), so every
     * live order sat at the request whatever the evidence. A candidate whose lane
     * evidence is proven positive — its classified playbook setup in this lane (30+
     * labels, mean-SE > 0) or the lane's own forward labels (LiveEdgeGate7877.
     * laneProvenPositive7941) — is now sized toward quarter-Kelly of that record
     * (a pooled cross-lane cohort may admit a trade, but never sizes it up)
     * on the CURRENT wallet: as winners' proceeds return to the wallet the stake
     * grows with it (compounding), and as it shrinks the stake shrinks. Never
     * below the request (so never under the route minimum the request already
     * cleared), at most [CONVICTION_MAX_MULT]x; every downstream wallet, lane,
     * share and liquidity cap still bounds it. Unproven evidence changes nothing.
     */
    private fun provenEvidenceStake7948(mint: String, lane: String, equitySol: Double): List<Pair<Double, Double>> {
        if (!(equitySol > 0.0)) return emptyList()
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[mint] } catch (_: Throwable) { null } ?: return emptyList()
        val nowMs = System.currentTimeMillis()
        val setup = try { LanePlaybook7907.provenSetupRecord7948(ts, lane, nowMs) } catch (_: Throwable) { null }
        val laneStat = try { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.laneStatFor7737(lane) } catch (_: Throwable) { null }
        // V5.0.7955 — a setup record carries its graduated authority as a third element (1.0 when absent).
        val setupStake = if (setup != null && setup.size >= 2) kellyStakeSol(setup[0], setup[1], equitySol) else 0.0
        val setupFraction = if (setup != null && setup.size >= 3) setup[2] else 1.0
        val laneStake = if (laneStat != null && com.lifecyclebot.engine.truth.LiveEdgeGate7877.laneProvenPositive7941(laneStat)) {
            kellyStakeSol(laneStat.meanNet60Pct, cohortVariance7948(laneStat.stderr60Pct, laneStat.n60), equitySol)
        } else 0.0
        // The lane's own proven labels (100+, mean-SE > 0) carry full authority.
        // V5.0.8187 — forward labels alone never raise size (8186: SHITCOIN forward STRONG n63 +41.9%, realised STRONG n2
        // -27.4%, walk-forward IN_SAMPLE_ONLY, 37 size-ups). A forward stake stands only beside independently validated
        // after-cost evidence of the same lane / setup — walk-forward out-of-sample proof or proven realised whole-position
        // closes — and is never larger than that evidence's own Kelly stake, at that evidence's authority.
        if (!(setupStake > 0.0) && !(laneStake > 0.0)) return emptyList()
        val setup8187 = try { LanePlaybook7907.selectedSetup8094(ts, lane, nowMs) } catch (_: Throwable) { null }
        val proof = synchronized(this) { validatedEvidence8187(lane, setup8187) ?: validatedEvidence8187(lane, null) }
            ?: run { inc("SIZE_UP_REFUSED_UNVALIDATED_8187_$lane"); return emptyList() }
        val proofStake = kellyStakeSol(proof.mean, proof.variance, equitySol)
        if (!(proofStake > 0.0)) { inc("SIZE_UP_REFUSED_PROOF_NOT_POSITIVE_8187_$lane"); return emptyList() }
        inc("SIZE_UP_VALIDATED_${proof.source}_8187")
        return listOf(minOf(setupStake, proofStake) to minOf(setupFraction, proof.fraction), minOf(laneStake, proofStake) to proof.fraction)
    }

    /** V5.0.8187 — independently validated after-cost evidence: robust mean %, per-trade variance %², authority, source. */
    class Proof8187(val mean: Double, val variance: Double, val fraction: Double, val source: String)

    /**
     * Pure (V5.0.8187): proof from a realised whole-position series of one cohort and mode (each close read through the label
     * cap — a robust mean): CortexRealisedAuthority8136's REALISED_PROVEN (20+ closes, mean - SE > 0) and a wallet that grew.
     */
    fun realisedProof8187(xs: List<Double>): Proof8187? {
        val capped = xs.filter { it.isFinite() }.map { com.lifecyclebot.engine.truth.RobustLabelRead8185.clampLabel8187(it) }
        val st = CortexWalkForward8144.stat8144(capped)
        if (st.n < 2 || !st.se.isFinite()) return null
        if (CortexRealisedAuthority8136.verdict8136(st.n.toDouble(), st.mean, st.se) != CortexRealisedAuthority8136.Verdict8136.REALISED_PROVEN) return null
        if (!(LearningObjective8153.score8153(capped).growthPerTradePct > 0.0)) return null
        return Proof8187(st.mean, st.se * st.se * st.n, 1.0, "REALISED")
    }

    /** Pure (V5.0.8187): proof from a walk-forward result — validated out of sample, at its authority cap. */
    fun walkForwardProof8187(wf: CortexWalkForward8144.Result8144): Proof8187? {
        if (!wf.validated || wf.oos.n < 2 || !wf.oos.se.isFinite() || !wf.oos.mean.isFinite()) return null
        return Proof8187(wf.oos.mean, wf.oos.se * wf.oos.se * wf.oos.n, CortexWalkForward8144.authorityCap8144(wf), "WALK_FORWARD")
    }

    /** Caller holds the lock. V5.0.8187 — the validated evidence of [lane] (x [setup]) in the account mode, or null. */
    private fun validatedEvidence8187(lane: String, setup: String?): Proof8187? =
        walkForwardProof8187(walkForward8144(lane, setup)) ?: realisedProof8187(gradeBook8144.realisedSeries(lane, setup, null, accountMode8077()))

    /** Pure: a label set's per-label variance (percent^2) from its standard error and count. */
    fun cohortVariance7948(stderrPct: Double, n: Int): Double =
        if (!stderrPct.isFinite() || stderrPct <= 0.0 || n <= 0) 0.0 else stderrPct * stderrPct * n

    /** Pure: the size multiplier a stake justifies over the request: at least 1, at most [CONVICTION_MAX_MULT]. */
    fun stakeMult7948(stakeSol: Double, requestedSol: Double): Double =
        if (!(requestedSol > 0.0) || !stakeSol.isFinite()) 1.0 else (stakeSol / requestedSol).coerceIn(1.0, CONVICTION_MAX_MULT)

    // ── Cortex v15: the legacy size stack, graded (v1 Phase 5, V5.0.7917) ──
    //
    // FinalDecisionGate multiplies the proposal by ~30 legacy factors (win-memory,
    // liquidity, tiers, Kelly, brain chain, consensus damps, policy heads...) and
    // 6552 collapses the product into one bounded shape [0.35, 1.5]. That shape
    // is now a voter, LEGACY_SIZE_SHAPE, graded like any other: does the stack's
    // shrink/grow predict the forward return? In a lane where it has been scored
    // [STACK_MEASURED] times and earned no seat, the stack loses its power to
    // SHRINK a candidate the Cortex reads STRONG on a proven record: that
    // candidate's shape is floored at 1.0 (the lane's own calculated size).
    // Absolute caps (live ceiling, pinned probes, wallet and route caps) still apply.
    const val LEGACY_SIZE_SHAPE = "LEGACY_SIZE_SHAPE"
    private const val STACK_MEASURED = 300
    private val legacyShape = ConcurrentHashMap<String, DoubleArray>()   // mint -> [shape, atMs]

    /** CortexVoters7885: the most recent legacy shape the FDG stack produced for this mint (10 min). */
    fun legacyShapeOf(mint: String, nowMs: Long): Double? =
        legacyShape[mint]?.takeIf { nowMs - it[1].toLong() <= 600_000L }?.get(0)

    /** Pure: the shape after Cortex v15 authority. */
    fun shapeAfterAuthority(bounded: Double, strongProven: Boolean, stackMeasuredNoSkill: Boolean): Double =
        if (strongProven && stackMeasuredNoSkill && bounded < 1.0) 1.0 else bounded

    /** FinalDecisionGate 6552: record the stack's raw shape and return the shape to use. */
    fun sizeShape(ts: TokenState, laneRaw: String, bounded: Double, raw: Double, nowMs: Long = System.currentTimeMillis()): Double {
        if (operatorDecision8522(ts.mint, laneRaw, ts) != null) return bounded
        return try {
            CortexAudit8169.call("SIZE_SHAPE")  // V5.0.8169
            if (raw.isFinite() && raw > 0.0) {
                if (legacyShape.size > 4_000) legacyShape.entries.removeIf { nowMs - it.value[1].toLong() > 600_000L }
                legacyShape[ts.mint] = doubleArrayOf(raw, nowMs.toDouble())
            }
            if (bounded >= 1.0) return bounded
            val a = assessCache["${ts.mint}|${canon(laneRaw)}"]?.takeIf { nowMs - it.atMs <= 60_000L } ?: return bounded
            if (a.bucket != CortexScoreboard7885.Bucket.STRONG || a.staleMark) return bounded
            val (strongProven, noSkill) = synchronized(this) {
                val seat = ledger.seats["$LEGACY_SIZE_SHAPE|${a.lane}"]
                // V5.0.7955 — the same graduated threshold as the live overrule.
                (laneFraction7955(a.lane) >= OVERRULE_FRACTION_7955 && refuseShadow8310(a.lane, null) == null) to  // V5.0.8310
                    ((seat?.scored ?: 0) >= STACK_MEASURED && (seat?.authority() ?: 0.0) <= 0.0)
            }
            val out = shapeAfterAuthority(bounded, strongProven, noSkill)
            if (out != bounded) {
                inc("STACK_SHRINK_OVERRULED_${a.lane}")
                try { PipelineHealthCollector.labelInc("CORTEX_7917_STACK_SHRINK_OVERRULED_${a.lane}") } catch (_: Throwable) {}
            } else if (strongProven) inc("SHADOW_STACK_OVERRULE")
            out
        } catch (_: Throwable) { bounded }
    }

    // ── progressive enrichment (plan v2 §B): buy a paid feature only while it pays ──

    private const val ENRICH_LEARNING_SCORES = 300
    private const val ENRICH_MEMO_MS_8187 = 60_000L
    private val enrichMemo8187 = ConcurrentHashMap<String, Pair<Long, Boolean>>()
    private const val ENRICH_EXPLORE_RATE = 0.10

    /**
     * Should a paid feature backing [voterId] still be fetched? Yes while it is
     * being learned (< 300 graded scores across lanes) or while any lane seats
     * it. Once it has been measured and seats nowhere, only a 10% exploration
     * slice is bought, so it can earn its way back. Fails open.
     */
    fun enrichmentWorth(voterId: String): Boolean {
        return try {
            ensureLoaded()
            // V5.0.8187 — memoised per voter for a minute: every safety check scanned all ~5,000 seats under the Cortex lock.
            val now8187 = System.currentTimeMillis()
            val worth = enrichMemo8187[voterId]?.takeIf { now8187 - it.first in 0L until ENRICH_MEMO_MS_8187 }?.second ?: synchronized(this) {
                val mine = ledger.seats.entries.filter { it.key.startsWith("$voterId|") }
                val scored = mine.sumOf { it.value.scored }
                scored < ENRICH_LEARNING_SCORES || mine.any { it.value.authority() > 0.0 }
            }.also { enrichMemo8187[voterId] = now8187 to it }
            if (worth) true else {
                val explore = kotlin.random.Random.nextDouble() < ENRICH_EXPLORE_RATE
                inc(if (explore) "ENRICH_EXPLORE_$voterId" else "ENRICH_SKIPPED_$voterId")
                explore
            }
        } catch (_: Throwable) { true }
    }

    // ── OutcomeTruth cross-check: entry verdict -> whole-position close ──

    // V5.0.8082 §ENTRY_READ_PER_LANE — mint|MODE|LANE. Several lanes assess one mint; keyed by mint|MODE the
    // last lane overwrote the others and the bind saw the wrong lane (ENTRY_BIND_MISMATCH_8076) or none.
    private val entryReads = ConcurrentHashMap<String, Assessment>()   // mint|MODE|LANE
    /** V5.0.8395 (R9) — the read each FDG intent sealed, by candidate version; the fill binds exactly this one. */
    private val entrySeals8395 = CortexEntrySeal8395<Assessment>()
    /**
     * V5.0.8654: pre-publish read handoff keyed by the same immutable FDG
     * version as its seal. It is intentionally small and short lived; generic
     * scanner assessments cannot claim another candidate's sealed trade.
     */
    private const val CANDIDATE_READ_MAX_AGE_MS_8654 = 30_000L
    private const val SEAL_MAX_AGE_MS_8395 = 6L * 60L * 60_000L
    private const val SAME_SEAL_SLACK_MS_8395 = 5_000L
    private val candidateHandoff9865 = CortexCandidateReadHandoff9865(entrySeals8395, { it.atMs },
        maxAgeMs = CANDIDATE_READ_MAX_AGE_MS_8654, slackMs = SAME_SEAL_SLACK_MS_8395)

    private fun readKey8395(mint: String, mode: String, lane: String): String {
        val normalized = try { CrossAssetCortex7931.normalizeCloseKey(mint) } catch (_: Throwable) { mint }
        return "$normalized|${mode.uppercase()}|${canon(lane)}"
    }

    /**
     * The actual FDG-winner worker carries candidateVersion end-to-end.
     * It may finish BEFORE publication (stage once for the seal), or AFTER
     * publication (fill the exact pending seal, then retry its confirmed fill).
     * The cache/resolve double-check handles the race between these cases.
     */
    private fun registerCandidateRead8654(mint: String, mode: String, lane: String, version: Long, read: Assessment) {
        if (version <= 0L || mint.isBlank()) return
        val rk = readKey8395(mint, mode, lane)
        val detached = detachAssessment8386(read)
        when (candidateHandoff9865.record(rk, version, detached, System.currentTimeMillis())) {
            CortexCandidateReadHandoff9865.Arrival.FILLED -> {
                inc("ENTRY_READ_EXACT_VERSION_FILLED_8654")
                retryDeferredBinds8187(rk, detached)
            }
            CortexCandidateReadHandoff9865.Arrival.TOO_LATE -> inc("ENTRY_READ_EXACT_VERSION_TOO_LATE_8654")
            else -> Unit
        }
    }

    /** An existing completed same-mode prediction this actual approved coin/lane can freeze now.
     * No extra graph on PAPER's decision thread, no inference from a later entry read. */
    internal fun usableApprovalRead9865(read: Assessment?, mode: String, lane: String, nowMs: Long): Boolean =
        read != null && read.captureMode9865.equals(mode, true) && canon(read.lane) == canon(lane) &&
            !read.staleMark && hotRead9729(read.atMs, nowMs)

    /**
     * ExecutableOpenGate.publishFdgIntent6519: consume the versioned pre-publish capture
     * or leave PENDING for that exact callback. PAPER may freeze its already-completed
     * per-coin, mode-witnessed prediction at publication without another expensive graph.
     */
    fun sealEntryRead8395(mint: String, mode: String, lane: String, candidateVersion: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (candidateVersion <= 0L || mint.isBlank()) return false
        val k = readKey8395(mint, mode, lane)
        val paperAtApproval = if (mode.equals("PAPER", true)) {
            // Use the actual fresh completed cache read, not a generic later mint-level
            // capture. An absent/wrong-mode/stale read remains unknown.
            val hot = assessCache["$mint|${canon(lane)}"]
            hot?.takeIf { usableApprovalRead9865(it, "PAPER", lane, nowMs) }?.let { detachAssessment8386(it) }
        } else null
        val result = candidateHandoff9865.publish(k, candidateVersion, nowMs, paperAtApproval)
        if (result.inserted) inc(if (result.hasRead) "ENTRY_READ_SEALED_8395" else "ENTRY_READ_SEAL_PENDING_8395")
        if (entrySeals8395.size() > 3_000) entrySeals8395.prune(nowMs, SEAL_MAX_AGE_MS_8395)
        return result.inserted
    }
    internal fun entrySealState8395(mint: String, mode: String, lane: String, candidateVersion: Long): CortexEntrySeal8395.State =
        entrySeals8395.resolve(readKey8395(mint, mode, lane), candidateVersion).state
    private val positionReads8076 = CortexEntryReadBook8076<Assessment>()
    private const val ENTRY_READ_MATCH_MS = 15L * 60_000L

    /** The common canonical-open hook covers direct fills and pending-entry promotion. */
    fun bindPosition8076(positionId: String, mint: String, lane: String, mode: String, openedAtMs: Long,
                         learningIdentity8372: String? = null, candidateVersion8395: Long = 0L) {
        val m = mode.uppercase()
        // Only the confirmed-fill seal supplies an alternate learning identity. Lookup and actual position
        // identity stay separate: a ticker prediction must never replace the canonical filled asset.
        val lookupMint = learningIdentity8372?.takeIf { it.isNotBlank() } ?: mint
        val normalized = try { CrossAssetCortex7931.normalizeCloseKey(lookupMint) } catch (_: Throwable) { lookupMint }
        val canonicalMint = try { CrossAssetCortex7931.normalizeCloseKey(mint) } catch (_: Throwable) { mint }
        val laneKey8082 = canon(lane)
        // V5.0.8395 (R9) — a versioned fill binds ONLY the read its intent sealed; never the latest reassessment.
        if (candidateVersion8395 > 0L) {
            val rk = "$normalized|$m|$laneKey8082"
            val res = entrySeals8395.resolve(rk, candidateVersion8395)
            when (res.state) {
                CortexEntrySeal8395.State.SEALED -> {
                    val sealedRead = res.read!!
                    if (!readBindable8187(sealedRead.atMs, openedAtMs)) {
                        // A worker may have finished after an exceptionally fast fill.
                        // The decision inputs were frozen earlier, but the voter verdict
                        // DID NOT EXIST when that fill happened; it cannot learn from it.
                        inc("ENTRY_BIND_SEALED_POST_FILL_READ_REFUSED_8653")
                        entrySeals8395.release(rk, candidateVersion8395)
                        return
                    }
                    bindRead8187(positionId, mint, canonicalMint, m, sealedRead, openedAtMs)
                    entrySeals8395.release(rk, candidateVersion8395)
                    inc("ENTRY_BOUND_SEALED_8395")
                }
                CortexEntrySeal8395.State.PENDING -> {
                    deferBind8187(positionId, mint, normalized, m, laneKey8082, openedAtMs, candidateVersion8395)
                    // Callback may have filled the seal just before the deferred position was installed.
                    // Recheck only this immutable version; never bind the latest lane/mint read.
                    val exact = entrySeals8395.resolve(rk, candidateVersion8395)
                    if (exact.state == CortexEntrySeal8395.State.SEALED && exact.read != null)
                        retryDeferredBinds8187(rk, exact.read)
                }
                CortexEntrySeal8395.State.UNSEALED -> inc("ENTRY_BIND_UNRESOLVED_UNSEALED_8395")
            }
            return
        }
        val a = entryReads["$normalized|$m|$laneKey8082"] ?: run {
            // Other lanes' reads of this mint are contributor evidence, never the owner's verdict.
            inc(if (entryReads.keys.any { it.startsWith("$normalized|$m|") }) "ENTRY_BIND_OWNER_LANE_UNASSESSED_8082" else "ENTRY_BIND_MISSING_8076")
            deferBind8187(positionId, mint, normalized, m, laneKey8082, openedAtMs)  // V5.0.8187 — the read may still arrive
            return
        }
        // V5.0.8187 — staleness is measured from the DECISION (a cold capture's voters are read on the pool after it).
        if (openedAtMs - entryDecisionAt8187(a, "$normalized|$m|$laneKey8082") !in 0L..ENTRY_READ_MATCH_MS) {
            inc("ENTRY_BIND_STALE_READ_8082")
            deferBind8187(positionId, mint, normalized, m, laneKey8082, openedAtMs)  // V5.0.8187 — this decision's read may follow
            return
        }
        bindRead8187(positionId, mint, canonicalMint, m, a, openedAtMs)
    }

    /** V5.0.8187 — bind [a] to [positionId] and open its trade record (shared by the open hook and a deferred bind). */
    private fun bindRead8187(positionId: String, mint: String, normalized: String, m: String, a: Assessment, openedAtMs: Long) {
        if (positionReads8076.bind(positionId, normalized, m, a)) {
            inc("ENTRY_BOUND_8076")
            // V5.0.8144 — the trade's own grade record (off this thread: never take the Cortex lock under the position lock).
            submit("TRADE_OPEN_8144") { openTrade8144(positionId, mint, m, a, openedAtMs) }
            // Never serialize the learning book while holding the canonical position lock.
            submit("ENTRY_CHECKPOINT") { persist() }
        }
    }

    private fun encodeEntryRead8076(a: Assessment): org.json.JSONObject = org.json.JSONObject()
        .put("l", a.lane).put("g", a.regime).put("r", a.runnerLane).put("at", a.atMs).put("b", a.bucket.ordinal)
        .put("ids", org.json.JSONArray(a.ids)).put("raw", jsonNumbers(a.raws))
        .put("edges8372", org.json.JSONArray().also { ee -> a.edges.forEach { ee.put(jsonNumbers(it)) } })
        .put("pred", jsonNumbers(a.prediction8076?.preds)).put("win", jsonNumbers(a.prediction8076?.pWins))
        .put("base", jsonNumber(a.prediction8076?.base)).put("bw", jsonNumber(a.prediction8076?.baseWin))
        .put("provenance8372", provenance8372(a).encode())

    private fun decodeEntryRead8076(o: org.json.JSONObject): Assessment? {
        val ji = o.optJSONArray("ids") ?: return null
        val jr = o.optJSONArray("raw") ?: return null
        val jp = o.optJSONArray("pred"); val jw = o.optJSONArray("win")
        val ids = ArrayList<String>(); val edges = ArrayList<DoubleArray>()
        val raws = ArrayList<Double>(); val preds = ArrayList<Double>(); val wins = ArrayList<Double>()
        for (i in 0 until minOf(ji.length(), jr.length())) {
            val id = ji.optString(i)
            val frozenEdges = o.optJSONArray("edges8372")?.optJSONArray(i)
            val edge = frozenEdges?.let { e -> DoubleArray(e.length()) { e.optDouble(it) } } ?: CortexVoters7885.edgesFor(id) ?: continue
            ids.add(id); edges.add(edge); raws.add(jr.optDouble(i, Double.NaN))
            preds.add(jp?.optDouble(i, Double.NaN) ?: Double.NaN); wins.add(jw?.optDouble(i, Double.NaN) ?: Double.NaN)
        }
        val bucket = CortexScoreboard7885.Bucket.values().getOrNull(o.optInt("b", -1)) ?: return null
        val pv8372 = CortexAssessmentProvenance8372.decode(o.optJSONObject("provenance8372"))
        val fused = CortexLedger7885.Fused(pv8372?.rawEdge ?: 0.0, 0.0, pv8372?.laneMean ?: 0.0, 0.0, 0.0, 0.0, 0.0, emptyList(), laneMeanAll8325 = pv8372?.laneMeanAll ?: Double.NaN)
        return Assessment(o.optString("l"), o.optBoolean("r"), raws.toDoubleArray(), ids, edges, o.optString("g"),
            fused, pv8372?.calibratedEdge ?: 0.0, bucket, 0, false, pv8372?.assessmentAtMs ?: o.optLong("at"),
            CortexLedger7885.PredictionSnapshot8076(preds.toDoubleArray(), wins.toDoubleArray(), o.optDouble("base", Double.NaN), o.optDouble("bw", Double.NaN)),
            scoreVersion8372 = pv8372?.scoreVersion ?: 0, calibrationInput8372 = pv8372?.calibrationInput ?: Double.NaN)
    }

    private fun noteEntryRead(mint: String, paper: Boolean, a: Assessment, decisionAtMs: Long = a.atMs) {
        if (entryReads.size > 4_000) entryReads.entries.removeIf { System.currentTimeMillis() - it.value.atMs > PENDING_TTL_MS * 4 }
        val normalized8082 = try { CrossAssetCortex7931.normalizeCloseKey(mint) } catch (_: Throwable) { mint }
        entryReads["$normalized8082|${if (paper) "PAPER" else "LIVE"}|${canon(a.lane)}"] = a
        val key8187 = "$normalized8082|${if (paper) "PAPER" else "LIVE"}|${canon(a.lane)}"
        // V5.0.8187 — the read's decision time, and a position that opened before its (asynchronous) read arrived.
        noteReadAt8187(key8187, minOf(decisionAtMs, a.atMs))
        retryDeferredBinds8187(key8187, a)
    }

    // ── V5.0.8187 §REALISED_BINDING — every whole-position close finds its entry verdict ──
    //
    // 5.0.8175: REALIZED_UNMATCHED=1659 / REALIZED_UNBOUND_OLDER_THAN_BOOK_8169=778, realised books n1-n2, auth 0.00. Three
    // gaps: (1) since 8178 a cold decision's entry read is noted on the capture pool, often AFTER the canonical open already
    // asked for it (ENTRY_BIND_MISSING), and nothing retried; (2) the staleness window was measured from the read time, so a
    // read taken after the fill looked like it came from the future; (3) a close with no bound read never looked at the
    // persisted grade records, which hold the admitted decision's verdict. Now an open with no read waits for it (bounded,
    // [DEFERRED_BIND_MS_8187]); staleness is read from the decision; and a close with no read binds to the admitted decision
    // record of the same coin, lane and mode made within [ENTRY_READ_MATCH_MS] before the open (its sealed decision time
    // first), once only (its trade record dedupes boot replays). Boot replays of closes the book already filed are counted
    // apart from real misses.
    private class DeferredBind8187(val positionId: String, val mint: String, val key: String, val openedAtMs: Long, val version8395: Long = 0L)
    private val deferredBinds8187 = ConcurrentHashMap<String, DeferredBind8187>()   // positionId
    private val entryReadAt8187 = ConcurrentHashMap<String, Long>()                  // entry-read key -> decision time
    private const val DEFERRED_BIND_MS_8187 = 10L * 60_000L

    private fun noteReadAt8187(key: String, atMs: Long) {
        if (entryReadAt8187.size > 4_000) entryReadAt8187.keys.removeIf { !entryReads.containsKey(it) }
        entryReadAt8187[key] = atMs
    }

    private fun entryDecisionAt8187(a: Assessment, key: String): Long = entryReadAt8187[key]?.let { minOf(it, a.atMs) } ?: a.atMs

    /** Pure: a pending decision can bind a fast close only when the original
     * immutable voters were ready at decision time and mode matches the actual fill. */
    internal fun pendingReadMatches8196(
        admitted: Boolean, decisionMode: String, closeMode: String,
        readAtMs: Long, decisionAtMs: Long, openedAtMs: Long, lateRead: Boolean,
    ): Boolean = admitted && !lateRead && decisionMode == closeMode &&
        (closeMode == "LIVE" || closeMode == "PAPER") &&
        readAtMs > 0L && readAtMs <= decisionAtMs && readBindable8187(decisionAtMs, openedAtMs)

    /** Pure (V5.0.8187): may a read decided at [decisionAtMs] bind a position opened at [openedAtMs]? */
    fun readBindable8187(decisionAtMs: Long, openedAtMs: Long): Boolean = openedAtMs - decisionAtMs in 0L..ENTRY_READ_MATCH_MS

    private fun deferBind8187(positionId: String, mint: String, normalized: String, mode: String, lane: String, openedAtMs: Long,
                              version8395: Long = 0L) {
        if (positionId.isBlank()) return
        val now = System.currentTimeMillis()
        if (deferredBinds8187.size > 1_000) deferredBinds8187.entries.removeIf { now - it.value.openedAtMs > DEFERRED_BIND_MS_8187 }
        deferredBinds8187[positionId] = DeferredBind8187(positionId, mint, "$normalized|$mode|$lane", openedAtMs, version8395)
        inc("ENTRY_BIND_DEFERRED_8187")
    }

    private fun retryDeferredBinds8187(key: String, a: Assessment) {
        val decidedAt = entryDecisionAt8187(a, key)
        // V5.0.8654: generic reads can retry only unversioned (legacy) binds.
        // Versioned seals are filled exclusively by registerCandidateRead8654,
        // never by a scan of unrelated pending candidate versions.
        if (deferredBinds8187.isEmpty()) return
        for (d in deferredBinds8187.values.toList()) {
            if (d.key != key) continue
            if (d.version8395 > 0L) {
                val res = entrySeals8395.resolve(key, d.version8395)
                if (res.state != CortexEntrySeal8395.State.SEALED) continue
                if (!readBindable8187(res.read!!.atMs, d.openedAtMs)) {
                    // An async read after the actual open cannot become that
                    // trade's pre-entry prediction, even with a versioned seal.
                    if (deferredBinds8187.remove(d.positionId, d)) {
                        inc("ENTRY_BIND_DEFERRED_POST_FILL_READ_REFUSED_8653")
                        entrySeals8395.release(key, d.version8395)
                    }
                    continue
                }
                if (!deferredBinds8187.remove(d.positionId, d)) continue
                val canonicalMint = try { CrossAssetCortex7931.normalizeCloseKey(d.mint) } catch (_: Throwable) { d.mint }
                bindRead8187(d.positionId, d.mint, canonicalMint, key.substringBeforeLast('|').substringAfterLast('|'), res.read!!, d.openedAtMs)
                entrySeals8395.release(key, d.version8395)
                inc("ENTRY_BOUND_SEALED_LATE_8395")
                continue
            }
            if (!readBindable8187(decidedAt, d.openedAtMs)) continue
            if (!deferredBinds8187.remove(d.positionId, d)) continue
            // Asset identities may contain '|'; mode and lane are the two trailing fields.
            val mode = key.substringBeforeLast('|').substringAfterLast('|')
            val canonicalMint = try { CrossAssetCortex7931.normalizeCloseKey(d.mint) } catch (_: Throwable) { d.mint }
            bindRead8187(d.positionId, d.mint, canonicalMint, mode, a, d.openedAtMs)
            inc("ENTRY_BOUND_LATE_READ_8187")
        }
    }

    /**
     * Caller holds the lock. V5.0.8187 — the entry verdict of a close with no bound read: a deferred bind whose read arrived,
     * else the admitted decision record (bucket only, no voter raws) — after its trade record opens, so it is filed once.
     */
    private fun recoverRead8187(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope, closeKey: String, mode: String,
                                sealed: com.lifecyclebot.engine.truth.AateEntryIdentity8136?,
                                snap8332: com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.Snapshot? = null): Assessment? {
        // 8198 — observe, do not consume: a failed/retried delivery must not destroy the deferred bind, and a later
        // arriving read still binds through retryDeferredBinds8187. The entry is cleaned by its own TTL/size bound.
        deferredBinds8187[env.positionId]?.let { d ->
            if (d.version8395 > 0L) {
                // A versioned execution intent never falls back to a later reassessment, even
                // when that read lies inside the legacy fifteen-minute matching window.
                val res = entrySeals8395.resolve(d.key, d.version8395)
                val a = res.read
                val sameMode = d.key.substringBeforeLast('|').substringAfterLast('|') == mode
                if (res.state == CortexEntrySeal8395.State.SEALED && a != null && sameMode &&
                    readBindable8187(a.atMs, d.openedAtMs)) {
                    inc("REALIZED_BOUND_SEALED_DEFERRED_READ_8521")
                    return a
                }
                return null
            }
            if ((snap8332?.candidateVersion8090 ?: 0L) > 0L || (sealed?.candidateVersion ?: 0L) > 0L)
                return@let // an old unversioned deferred record cannot override a versioned entry seal
            val a = entryReads[d.key]
            if (a != null && readBindable8187(entryDecisionAt8187(a, d.key), d.openedAtMs)) { inc("REALIZED_BOUND_DEFERRED_READ_8187"); return a }
        }
        val snapExact = snap8332?.takeIf { it.positionId == env.positionId && it.mint == env.mint &&
            it.mode8090.equals(mode, true) && canon(it.entryLane) == canon(env.lane) &&
            it.entryTimestampMs in 1L..env.atMs }
        // On a restart or a fill/close race the deferred map can be absent while the exact
        // execution seal remains. A versioned Solana position never borrows the legacy
        // nearby decision record of a different candidate.
        if (env.assetClassTag == com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN.tag &&
            (snap8332?.candidateVersion8090 ?: 0L) > 0L) {
            val s = snapExact ?: return null
            val res = entrySeals8395.resolve(readKey8395(env.mint, mode, s.entryLane), s.candidateVersion8090)
            return res.read?.takeIf { res.state == CortexEntrySeal8395.State.SEALED && readBindable8187(it.atMs, s.entryTimestampMs) }
        }
        if (env.assetClassTag == com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN.tag && (sealed?.candidateVersion ?: 0L) > 0L) {
            // An exact execution identity without its fill timestamp is not permission to
            // infer a pre-fill voter read from a hold-time estimate or the generic latest.
            return null
        }
        if (gradeBook8144.trade(env.positionId) != null) return null
        val openedAt = env.atMs - env.holdingTimeMs.coerceAtLeast(0L)
        // V5.0.8332 — ONE canonical key: the lane the entry snapshot sealed at the fill (same mint) leads, and the sealed entry
        // time is a second open time to look the admitted decision up under (the close's holding time can disagree with it).
        val snapLane8332 = snap8332?.takeIf { it.mint == env.mint && it.mode8090.equals(mode, true) }?.entryLane
        val lanes = listOfNotNull(snapLane8332, sealed?.takeIf { it.mode.equals(mode, true) && it.mint == env.mint }?.ownerLane, canon(env.lane), env.lane.trim().uppercase())
            .map { it.trim().uppercase() }.filter { it.isNotBlank() }.distinct()
        val openedAtSnap8332 = com.lifecyclebot.engine.truth.GradeBind8332.openedAt8332(
            snap8332?.takeIf { it.mint == env.mint }?.entryTimestampMs, env.atMs, env.holdingTimeMs)
        val sealedAt = sealed?.takeIf { it.mode.equals(mode, true) && it.mint == env.mint }?.decisionTimestampMs ?: 0L
        // 8196: a fast on-chain close can arrive before the five-minute forward
        // label books its original entry read. The immutable pending decision
        // already has the exact lane/mode/voters. Bind it NOW instead of filing
        // the close as permanently unbound and losing the entry verdict.
        val stillPending8196 = lanes.asSequence()
            .flatMap { lane -> sequenceOf(env.mint, closeKey).distinct().map { mint -> "$mint|$lane" } }
            .mapNotNull { pending[it] }
            .firstOrNull { p ->
                pendingReadMatches8196(p.legacyAdmitted, p.decisionMode8196, mode,
                    p.a.atMs, p.atMs, openedAt, p.lateRead8169)
            }
        if (stillPending8196 != null) {
            inc("REALIZED_BOUND_FROM_PENDING_DECISION_8196")
            return stillPending8196.a
        }
        val d = lanes.asSequence().flatMap { l -> sequenceOf(env.mint, closeKey).distinct().map { m -> m to l } }
            .mapNotNull { (m, l) ->
                (if (sealedAt > 0L) gradeBook8144.admittedDecision8187(m, l, mode, sealedAt + 60_000L, 120_000L) else null)
                    ?: gradeBook8144.admittedDecision8187(m, l, mode, openedAt, ENTRY_READ_MATCH_MS)
                    ?: (if (openedAtSnap8332 != openedAt) gradeBook8144.admittedDecision8187(m, l, mode, openedAtSnap8332, ENTRY_READ_MATCH_MS) else null)   // V5.0.8332
            }.firstOrNull() ?: return null
        val bucket = CortexScoreboard7885.Bucket.values().getOrNull(d.bucket) ?: return null
        val fused = CortexLedger7885.Fused(d.predictedEdgePct.takeIf { it.isFinite() } ?: 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, emptyList())
        val a = Assessment(d.lane, isRunner(d.lane), DoubleArray(0), emptyList(), emptyList(), d.regime.takeIf { it != "-" }.orEmpty(),
            fused, d.predictedEdgePct, bucket, 0, false, d.atMs, scoreVersion8372 = d.scoreVersion8372)
        val r = CortexGradeRecord8144('T', env.positionId, "${env.mint}|${d.lane}", openedAt, d.lane, d.setup, d.regime,
            d.timing, d.costBand, d.cohort, d.bucket, d.predictedEdgePct, true, true, false)
        r.mode = mode
        r.scoreVersion8372 = d.scoreVersion8372
        if (!gradeBook8144.openTrade(r)) { inc("REALIZED_RECOVERY_OLDER_THAN_BOOK_8187"); return null }
        inc("REALIZED_BOUND_FROM_DECISION_RECORD_8187")
        return a
    }

    /** An already-published exact prediction can be momentarily pending while its producer
     * is publishing a completed pre-fill read. Keep the canonical close unacked for its
     * existing worker until that read lands or the bounded grace expires. Never use a
     * prediction completed after the actual fill. */
    private fun pendingExactClose9865(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope,
        mode: String, snap: com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.Snapshot?, nowMs: Long): Boolean {
        if (nowMs - env.atMs !in 0L..120_000L) return false
        val d = deferredBinds8187[env.positionId]?.takeIf { it.version8395 > 0L && it.mint == env.mint &&
            it.openedAtMs in 1L..env.atMs &&
            it.key.substringBeforeLast('|').substringAfterLast('|') == mode }
        if (d != null) return entrySeals8395.resolve(d.key, d.version8395).state == CortexEntrySeal8395.State.PENDING
        val s = snap?.takeIf { it.positionId == env.positionId && it.mint == env.mint &&
            it.mode8090.equals(mode, true) && canon(it.entryLane) == canon(env.lane) &&
            it.entryTimestampMs in 1L..env.atMs && it.candidateVersion8090 > 0L } ?: return false
        return entrySeals8395.resolve(readKey8395(env.mint, mode, s.entryLane), s.candidateVersion8090).state ==
            CortexEntrySeal8395.State.PENDING
    }

    /**
     * V5.0.8198 — the Cortex OutcomeTruth close is now a DELIVERY (FinalizedBusConsumerBridge6465 delivers envelope to
     * registered consumer "CortexOutcome7885"), not a swallowed direct call inside [CanonicalFinalizedTradeBus6464.publish].
     * It therefore reaches the same quarantine / pre-reset-epoch / exact-economics gates as every learning consumer,
     * and one delivery can only ACK what is durable:
     *  • duplicate delivery of a committed close is a no-op (receipt gate first, before any mutation);
     *  • the entry read is PEEKED and only taken/consumed when the grade is actually applied, so a failed delivery
     *    leaves the assessment bound for a later bind/recovery instead of destroying it mid-grading;
     *  • graded state (ledger + books + grades + pending reads) and the per-trade receipt commit in ONE transaction
     *    (LearningPersistence.commitOnce8090). In-memory grading awaits a durable commit in
     *    [uncommittedCloseGrades8198]; while that is pending, a redelivery re-attempts ONLY the durable commit,
     *    never the grade — partial double-grading is impossible in-process, and across restarts the durable receipt
     *    (or the still-persisted pending read) is the only way back in.
     */
    fun onCanonicalClose(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope): CloseDelivery8198 {
        if (!env.terminal) return CloseDelivery8198.ACKED
        ensureLoaded()
        val mode = if (env.mode.equals("live", true)) "LIVE" else if (env.mode.equals("paper", true)) "PAPER" else return CloseDelivery8198.ACKED
        // V5.0.7931 — cross-asset rows close under "solana|<mint>" / ticker / traded mint;
        // all map onto the identity the entry was captured under.
        val closeKey7931 = try { CrossAssetCortex7931.normalizeCloseKey(env.mint) } catch (_: Throwable) { env.mint }
        // V5.0.8082 — the realised books learn only from typed, verified economic finality (LIVE_FINALIZED /
        // LIVE_RECONCILED / PAPER_SIMULATED); an unverified close releases its entry read without teaching.
        val verified8082 = com.lifecyclebot.engine.truth.ExactStrategyPerformance7429.terminalEconomicsEligible8081(env.mode, env.proofState)
        if (!verified8082) inc("REALIZED_UNVERIFIED_FINALITY_8082")
        val eligible = env.learningEligible && env.realizedReturnPct.isFinite() && verified8082
        // A close must not mutate the books before restore succeeds. Otherwise a later load
        // replaces its in-memory grade while the uncommitted receipt prevents replaying it.
        // Explicitly ineligible terminals still take the existing no-learning release path.
        if (eligible && (!loaded || !LearningPersistence.ready())) {
            inc("CORTEX_CLOSE_WAITING_FOR_RESTORE_8521")
            return CloseDelivery8198.RETRY
        }
        // V5.0.8144 — the owner of the trade, read outside the lock: the sealed entry identity, else the entry snapshot.
        val sealed8144 = if (!eligible) null else try { com.lifecyclebot.engine.truth.AateEntryIdentityBook8136.identity8136(env.positionId) } catch (_: Throwable) { null }
        // V5.0.8332 — the whole sealed entry snapshot is read here, outside the lock (its lane and entry time are the canonical bind key).
        val snap8332 = if (!eligible) null else try { com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.snapshot(env.positionId) } catch (_: Throwable) { null }
        val snapTag8144 = snap8332?.cortexSetupTag8085
        var gradeMutationsBegun8198 = false
        // V5.0.8325 §NO_IO_UNDER_THE_CORTEX_LOCK — the receipt row is read BEFORE the lock (boot replays ~1,345 closes, each read
        // the store while holding the Cortex monitor). Receipts are only ever added, so a stale "absent" re-checks harmlessly.
        val storedReceipt8325 = eligible && env.tradeId !in closeReceipts8198 &&
            (try { LearningPersistence.load(closeReceipt8198(env.tradeId)) != null } catch (_: Throwable) { false })
        if (eligible && env.tradeId !in closeReceipts8198 && LearningPersistence.readFailed8086(closeReceipt8198(env.tradeId))) {
            inc("CORTEX_CLOSE_RECEIPT_READ_RETRY_8521")
            return CloseDelivery8198.RETRY
        }
        var execRefresh8325 = false
        synchronized(this) {
            val tradeId = env.tradeId
            // A close this process already committed durably is done, whatever the bus redelivers.
            if (tradeId in closeReceipts8198) {
                // V5.0.9031 — committed with its batch while its delivery waited: this is its acknowledgement, not a duplicate.
                if (batchCommitted9031.remove(tradeId)) {
                    inc("CORTEX_CLOSE_DURABLE_ACKED_8198"); inc("CORTEX_CLOSE_BATCH_ACKED_9031")
                    com.lifecyclebot.engine.truth.LearnerAttribution8418.observe8418("Cortex7885.close", mode, com.lifecyclebot.engine.truth.LearnerAttribution8418.Verdict8418.ADMIT)
                    postCloseCheckpoint8198()
                    return CloseDelivery8198.ACKED
                }
                inc("CORTEX_CLOSE_DUPLICATE_ACKED_8198")
                com.lifecyclebot.engine.truth.LearnerAttribution8418.observe8418("Cortex7885.close", mode, com.lifecyclebot.engine.truth.LearnerAttribution8418.Verdict8418.DUPLICATE)
                return CloseDelivery8198.ACKED
            }
            if (!eligible) {
                // An unverified / learning-ineligible terminal is explicit, not a failure: release the captured entry
                // (it never teaches) and acknowledge. Re-delivery is a harmless null re-release.
                val released8198 = positionReads8076.take(env.positionId, closeKey7931, mode)
                if (released8198 != null) entryReads.remove("$closeKey7931|$mode|${canon(released8198.lane)}")
                if (mode == "PAPER") chosen.remove(env.mint)
                inc("REALIZED_NOT_ELIGIBLE")
                return CloseDelivery8198.ACKED
            }
            // A committed grade from a previous process life: the receipt row proved the state in its transaction.
            if (storedReceipt8325) {
                closeReceipts8198.add(tradeId)
                uncommittedCloseGrades8198.remove(tradeId)
                inc("CORTEX_CLOSE_DURABLE_ALREADY_ACKED_8198")
                com.lifecyclebot.engine.truth.LearnerAttribution8418.observe8418("Cortex7885.close", mode, com.lifecyclebot.engine.truth.LearnerAttribution8418.Verdict8418.REPLAY)
                return CloseDelivery8198.ACKED
            }
            if (tradeId !in uncommittedCloseGrades8198) {
                // First delivery for this close in this process: grade it once, gate FIRST.
                uncommittedCloseGrades8198.add(tradeId)
                try {
                    // 8198 — PEEK, never take: the entry assessment survives a failed grade or a failed delivery,
                    // and recovery paths can still see it.
                    val a: Assessment? = positionReads8076.peek(env.positionId, closeKey7931, mode)
                        ?: recoverRead8187(env, closeKey7931, mode, sealed8144, snap8332)
                    if (a == null) {
                        if (pendingExactClose9865(env, mode, snap8332, System.currentTimeMillis())) {
                            uncommittedCloseGrades8198.remove(tradeId)
                            inc("REALIZED_WAITING_EXACT_ENTRY_9865")
                            return CloseDelivery8198.RETRY
                        }
                        // V5.0.8187 — a boot replay of a close the book already filed is not a missed binding.
                        val replay8187 = env.atMs in 1 until loadedAtMs8169
                        val filed8332 = gradeBook8144.trade(env.positionId) != null
                        if (replay8187 && filed8332) inc("REALIZED_REPLAY_ALREADY_FILED_8187")
                        else if (replay8187) inc("REALIZED_REPLAY_UNMATCHED_8187")
                        else inc("REALIZED_UNMATCHED")
                        // V5.0.8332 — every unbound close names why (gradeBind8332[unbound=why]); counters only, no IO under the lock.
                        com.lifecyclebot.engine.truth.GradeBind8332.noteUnbound8332(com.lifecyclebot.engine.truth.GradeBind8332.unboundWhy8332(
                            replay8187, filed8332, snap8332 != null,
                            snap8332 != null && !snap8332.entryLane.equals(env.lane, true), sealed8144 != null))
                        // 8153 — absent entry evidence is explicit: the sealed owner (no voter raws) takes the outcome.
                        if (!fileUnboundClose8153(env, mode, sealed8144, snapTag8144)) {
                            uncommittedCloseGrades8198.remove(tradeId)   // nothing mutated; a redelivery would be the same no-op
                            return CloseDelivery8198.ACKED
                        }
                        // The unbound filing IS graded state: it crosses the same durability barrier below.
                        gradeMutationsBegun8198 = true
                        lastExecRefresh8187 = 0L; execRefresh8325 = true
                    } else {
                        if (env.atMs >= loadedAtMs8169 || env.atMs <= 0L) inc("REALIZED_BOUND_LIVE_SESSION_8187")
                        gradeMutationsBegun8198 = true
                        // The grade consumes the assessment exactly when it is applied (the peek above left it intact).
                        positionReads8076.take(env.positionId, closeKey7931, mode)
                        entryReads.remove("$closeKey7931|$mode|${canon(a.lane)}", a)
                        val wasChosen = mode == "PAPER" && chosen.remove(env.mint) != null
                        board.recordRealized(mode, a.lane, a.bucket, env.realizedReturnPct)
                        if (wasChosen) board.recordRealized("PAPER_CHOSEN", a.lane, a.bucket, env.realizedReturnPct)
                        // V5.0.7912 — Cortex v12, OutcomeTruth (v1 §2.7): every voter's entry-time
                        // opinion is also graded on the WHOLE-POSITION realised return, per mode,
                        // in its own ledger — skill on real fills and real exits, beside the
                        // forward-label skill that grants authority.
                        realLedgers.getOrPut(mode) { CortexLedger7885(Double.POSITIVE_INFINITY) }  // V5.0.8187 — money, never capped
                            .grade(a.lane, a.ids, a.edges, a.raws, env.realizedReturnPct, env.realizedReturnPct, a.regime, predictionForGrade8076(a))
                        // V5.0.8144 — the realised return goes to the exact strategy that owned the trade.
                        routeRealised8144(env, mode, a, sealed8144, snapTag8144)
                        lastExecRefresh8187 = 0L; execRefresh8325 = true  // V5.0.8187 — a close re-measures the gap (V5.0.8325: after the lock)
                        inc("REALIZED_${mode}")
                        com.lifecyclebot.engine.truth.GradeBind8332.noteBound8332()   // V5.0.8332 — gradeBind8332[bound]
                    }
                } catch (t: Throwable) {
                    // A failure BEFORE the first mutation is a clean retry: the unread gate is released and the next
                    // delivery re-grades from the still-bound (peeked) read. A failure AFTER the first mutation can
                    // never be re-applied without double-grading the additive books, so it is terminal for this
                    // consumer: an explicit, durable exclusion (never an ACK), the half-grade labeled, nothing durable.
                    uncommittedCloseGrades8198.remove(tradeId)
                    inc(if (gradeMutationsBegun8198) "CORTEX_CLOSE_GRADE_FAILED_TERMINAL_8198" else "CORTEX_CLOSE_GRADE_FAILED_RETRYABLE_8198")
                    ForensicLogger.lifecycle(if (gradeMutationsBegun8198) "CORTEX_CLOSE_GRADE_FAILED_TERMINAL_8198" else "CORTEX_CLOSE_GRADE_FAILED_RETRYABLE_8198",
                        "tradeId=${tradeId.take(24)} positionId=${env.positionId.take(24)} mutationsBegun=$gradeMutationsBegun8198 err=${t.javaClass.simpleName}:${(t.message ?: "").take(100)}")
                    if (gradeMutationsBegun8198) {
                        try { com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.exclude(
                            "CortexOutcome7885", tradeId, "CORTEX_CLOSE_GRADE_FAILED_TERMINAL_8198") } catch (_: Throwable) {}
                        gradeMutationsBegun8198 = false
                        return CloseDelivery8198.RETRY   // the recorded exclusion makes this attempt terminal, not re-graded
                    }
                    return CloseDelivery8198.RETRY       // clean retry: next delivery re-grades
                }
            }
            // Either freshly graded in this process or a redelivery of an uncommitted grade: (re-)attempt the durable
            // receipt commit with the current graded state. Never acknowledge a scheduled write.
        }
        if (execRefresh8325) try { refreshExecutable8187(System.currentTimeMillis()) } catch (_: Throwable) {}
        // V5.0.9045 — even the first/unpaced close schedules on the one persistence
        // worker. The finalized bus never waits behind another full graph encode
        // or performs one itself. Scheduling is not a receipt: redelivery ACKs
        // only the durable exact close above, and never repeats its grade.
        if (closeCommitPacedNow9031()) { closeCommitsPaced9031++; inc("CORTEX_CLOSE_COMMIT_PACED_9031") }
        requestCloseCheckpoint9045()
        return CloseDelivery8198.RETRY
    }

    /**
     * 8198 — after a durable close commit, refresh the ordinary checkpoint cadence the old direct path used.
     * V5.0.8327 — no second save: the close commit (durableCloseCommitLocked8325) has just written the same three rows
     * (ledger books, pending reads, grade book) in one transaction, so the queued persist() re-encoded the whole graph a
     * second time per close (two multi-MB encodes per close: heap and the persistence thread). The periodic and entry
     * checkpoints still save; this counts the save the commit made redundant.
     */
    private fun postCloseCheckpoint8198() { inc("CLOSE_CHECKPOINT_WRITTEN_BY_COMMIT_8327") }

    // ── persistence ──

    /** V5.0.8325 — after a failed load, the next attempt waits this long (each attempt decodes the whole book under the lock). */
    private const val LOAD_RETRY_MS_8325 = 30_000L
    @Volatile private var loadRetryAtMs8325 = 0L

    private fun ensureLoaded() {
        if (loaded) return
        // V5.0.8325 — a failed load (VM error / unreadable row) retried on EVERY call: each assessment re-decoded the book while
        // holding the Cortex lock. It now retries at most every [LOAD_RETRY_MS_8325].
        if (System.currentTimeMillis() < loadRetryAtMs8325) return
        // V5.0.7930 — never latch "loaded" before the store opens: an early read came back
        // empty and the next save overwrote the real ledgers with it.
        if (!LearningPersistence.ready()) return
        synchronized(this) {
            if (loaded) return
            try {
                // V5.0.8623 — the retired voter graph's pending row (26.7 M chars) is not read; the next checkpoint rewrites it small.
                val stored8521 = (if (VOTER_GRAPH_RETIRED_8623) CortexForwardEpoch8521.readStoredBooks8623(LearningPersistence::load, LearningPersistence::readFailed8086)
                    else CortexForwardEpoch8521.readStoredRows(LearningPersistence::load, LearningPersistence::readFailed8086))
                    ?: run { loaded = false; inc("CORTEX_CHECKPOINT_READ_RETRY_8521"); return }
                gradeBook8144.decode(stored8521.grades)
                val raw8324 = stored8521.books
                val o = org.json.JSONObject(raw8324 ?: run {
                    loaded = restoreRealisedEpoch8521()
                    return
                })
                check(CortexForwardEpoch8521.current(o)) { "CORTEX_FORWARD_EPOCH_MISMATCH_8521" }
                snapshotGeneration8386 = maxOf(snapshotGeneration8386, o.optLong("snapshotGeneration8386", 0L))
                o.optJSONObject("ledger")?.let { ledger.decode(it) }
                o.optJSONObject("board")?.let { board.decode(it) }
                o.optJSONObject("calibration")?.let { calibration.decode(it) }
                o.optJSONObject("real")?.let { j -> for (k in j.keys()) j.optJSONObject(k)?.let { realLedgers[k] = CortexLedger7885(Double.POSITIVE_INFINITY).also { l -> l.decode(it) } } }
                o.optJSONObject("vetoes")?.let { j -> for (k in j.keys()) vetoBook[k] = CortexLedger7885.labelStat8187().also { it.decode(j.optString(k)) } }
                o.optJSONObject("joint7961")?.let { j -> for (k in j.keys()) jointBook7961[k] = CortexLedger7885.labelStat8187().also { it.decode(j.optString(k)) } }
                restoreJointGenerations8372(o)
                try { shadowLedger8418.decode(o.optJSONObject("shadowLedger8418")) } catch (_: Throwable) { inc("SHADOW_LEDGER_DECODE_FAILED_8418") }
                if (!VOTER_GRAPH_RETIRED_8623) try { restorePending(stored8521.pending, System.currentTimeMillis()) }
                    catch (pendingFailure8394: Throwable) {
                        if (pendingFailure8394 is VirtualMachineError) throw pendingFailure8394
                        LearningPersistence.decodeFailed8086(PENDING_PERSIST_KEY, pendingFailure8394)
                        inc("CORTEX_PENDING_RECOVERY_INCOMPLETE_8394")
                    }
                // V5.0.8324 §RESTORE_WITHOUT_RESET — a boot that read a far smaller book than one kept aside restores from it.
                try { afterLoad8324(raw8324) } catch (_: Throwable) { inc("CORTEX_RESTORE_FAILED_8324") }
                // Publish readiness only after the checkpoint has been restored. Other threads
                // may enter ensureLoaded while this monitor is held and must wait for completion.
                loaded = true
            } catch (e: Throwable) {
                // V5.0.8324 — out of memory (or any VM error) while decoding is not a corrupt book: stay unloaded and retry.
                // 8086 quarantined it and let the next save replace the stored book with what had been decoded so far.
                if (e is VirtualMachineError) { loaded = false; inc("CORTEX_LOAD_VM_ERROR_RETRY_8324") }
                else LearningPersistence.decodeFailed8086(PERSIST_KEY, e)
            } finally {
                // V5.0.8086 — the row is on disk but would not read: stay unloaded (persist() is gated) and retry.
                if (listOf(PERSIST_KEY, GRADES_KEY_8144, PENDING_PERSIST_KEY).any(LearningPersistence::readFailed8086)) loaded = false
                if (!loaded) loadRetryAtMs8325 = System.currentTimeMillis() + LOAD_RETRY_MS_8325
            }
        }
    }

    /**
     * One-way bridge on the first corrected boot. The old rows remain at their original keys, so historical labels and
     * valid raw traces can be inspected without allowing mixed forward aggregates to prove the new predictor.
     * Canonical trade history, actual-mode ledgers and outstanding position ownership survive without regrading a close.
     */
    private fun restoreRealisedEpoch8521(): Boolean {
        val legacy = LearningPersistence.load(CortexForwardEpoch8521.OLD_BOOKS)
            ?: LearningPersistence.load(LEGACY_PERSIST_KEY_7947)
        legacy?.let {
            val carried = CortexForwardEpoch8521.realisedBooks(org.json.JSONObject(it))
            carried.optJSONObject("real")?.let { j -> for (k in j.keys()) j.optJSONObject(k)?.let { real ->
                realLedgers[k] = CortexLedger7885(Double.POSITIVE_INFINITY).also { l -> l.decode(real) }
            } }
            carried.optJSONObject("board")?.let { board.decode(it) }
            shadowLedger8418.decode(carried.optJSONObject("shadowLedger8418"))
        }
        gradeBook8144.decode(CortexForwardEpoch8521.realisedGrades(LearningPersistence.load(CortexForwardEpoch8521.OLD_GRADES)))
        LearningPersistence.load(CortexForwardEpoch8521.OLD_PENDING)?.let {
            restorePending(CortexForwardEpoch8521.positionPending(org.json.JSONObject(it)).toString(), System.currentTimeMillis())
        }
        val keys = listOf(CortexForwardEpoch8521.OLD_BOOKS, LEGACY_PERSIST_KEY_7947,
            CortexForwardEpoch8521.OLD_GRADES, CortexForwardEpoch8521.OLD_PENDING)
        if (keys.any { LearningPersistence.readFailed8086(it) }) return false
        bootSeasoned8324 = 0
        restoreNote8324 = "forwardEpoch=8521 legacyForward=archived actualLedgers=${realLedgers.size} actualTrades=${gradeBook8144.tradeCount()}"
        inc("CORTEX_REAL_TRUTH_CARRIED_FORWARD_EPOCH_8521")
        return true
    }

    // ── V5.0.8324 §RESTORE_WITHOUT_RESET — the voter seats, calibration and books survive a lost boot ──
    //
    // 5.0.8321: "seats=3986 seated=2 · vote cleaning seats=5203 seasoned=156", calibration "slope=-" — on 8319 the same
    // store held seasoned=1860 / seated=88 with a slope per lane. 3,986 lane seats and 156 seasoned after 19 minutes is exactly
    // what an EMPTY start grades into, and calibration only learns from a seated deviation, so it stayed empty: the boot did
    // not read the stored book (nothing in 8320-8322 changed the key, the encoding or the seat keys). Three ways a boot loses
    // it: a boot-replayed close committed the unread (empty) books ([durableCloseCommit8198] had no loaded gate); a decode
    // that ran out of memory was quarantined and the partial state saved over it; or the row was missing. The first two are
    // closed above. Here: a healthy book is kept aside once per boot, and a boot that reads far fewer seasoned seats than
    // the kept book (or the quarantined copy) takes back every seat, lane prior, calibration fit and bucket book it knows
    // from more evidence — never a reset, never newer grades thrown away for older ones of the same seat.
    private const val BOOT_BACKUP_KEY_8324 = CortexForwardEpoch8521.BACKUP
    /** Seasoned lane seats a book needs before it is kept aside or restored from. */
    const val RESTORE_MIN_SEASONED_8324 = 200
    @Volatile private var bootSeasoned8324 = -1
    @Volatile private var restoreNote8324 = "-"

    /** Pure: lane seats (no regime / all-lane cell) with [CortexLedger7885.MIN_SCORED]+ out-of-sample scores. */
    fun seasoned8324(l: CortexLedger7885): Int = l.seats.entries.count {
        !it.key.contains('@') && !it.key.endsWith("|${CortexLedger7885.GLOBAL}") && it.value.scored >= CortexLedger7885.MIN_SCORED
    }

    /** Pure: should a boot that read [loaded] seasoned seats restore from a kept book of [kept]? */
    fun restoreDue8324(loaded: Int, kept: Int): Boolean = kept >= RESTORE_MIN_SEASONED_8324 && loaded * 2 < kept

    /** Pure: the kept-aside row "<seasoned>\n<json>" -> (seasoned, json); null when unreadable. */
    fun parseBackup8324(row: String?): Pair<Int, String>? {
        if (row.isNullOrBlank()) return null
        val n = row.substringBefore('\n', "").trim().toIntOrNull() ?: return null
        val json = row.substringAfter('\n', "")
        return if (json.isBlank()) null else n to json
    }

    /**
     * Pure: merge [from] into [into] — a seat / lane prior is taken when the stored one has more scores / labels; voter pairs
     * are added where absent. Returns the seats taken.
     */
    fun mergeLedger8324(into: CortexLedger7885, from: CortexLedger7885): Int {
        var n = 0
        for ((k, st) in from.seats) {
            val cur = into.seats[k]
            if (cur == null || cur.scored < st.scored) { into.seats[k] = st; n++ }
        }
        for ((k, st) in from.lanes) { val cur = into.lanes[k]; if (cur == null || cur.n < st.n) into.lanes[k] = st }
        for ((k, v) in from.pairs) into.pairs.putIfAbsent(k, v)
        return n
    }

    /** Caller holds the lock (ensureLoaded). */
    private fun afterLoad8324(mainRaw: String?) {
        val now = seasoned8324(ledger)
        bootSeasoned8324 = now
        val kept = parseBackup8324(LearningPersistence.load(BOOT_BACKUP_KEY_8324))
        val keptN = kept?.first ?: 0
        // Keep this boot's book aside when it is healthy and at least as seasoned as the one already kept.
        if (mainRaw != null && now >= RESTORE_MIN_SEASONED_8324 && now >= keptN) {
            LearningPersistence.save(BOOT_BACKUP_KEY_8324, "$now\n$mainRaw")
            restoreNote8324 = "kept=$now"
            return
        }
        val sources = ArrayList<Pair<String, String>>(2)
        if (kept != null && restoreDue8324(now, keptN)) sources.add("BOOT_KEPT" to kept.second)
        if (now < RESTORE_MIN_SEASONED_8324) LearningPersistence.loadQuarantined8324(PERSIST_KEY)?.let { sources.add("QUARANTINE" to it) }
        for ((src, json) in sources) {
            val o = try { org.json.JSONObject(json) } catch (_: Throwable) { null } ?: continue
            if (!CortexForwardEpoch8521.current(o)) { inc("CORTEX_BACKUP_ARCHIVED_EPOCH_8521"); continue }
            val l = CortexLedger7885()
            o.optJSONObject("ledger")?.let { l.decode(it) }
            val n = seasoned8324(l)
            if (!restoreDue8324(seasoned8324(ledger), n)) continue
            val seats = mergeLedger8324(ledger, l)
            val cal = CortexCalibration7901().also { c -> o.optJSONObject("calibration")?.let { c.decode(it) } }
            val lanesCal = calibration.mergeFrom8324(cal)
            val b = CortexScoreboard7885().also { x -> o.optJSONObject("board")?.let { x.decode(it) } }
            for ((k, book) in b.books) {
                val cur = board.books[k]
                if (cur == null || cur.byBucket.sumOf { it.n } < book.byBucket.sumOf { it.n }) board.books[k] = book
            }
            for ((k, v) in b.realized) board.realized.putIfAbsent(k, v)
            o.optJSONObject("vetoes")?.let { j -> for (k in j.keys()) if (!vetoBook.containsKey(k)) vetoBook[k] = CortexLedger7885.labelStat8187().also { it.decode(j.optString(k)) } }
            o.optJSONObject("joint7961")?.let { j -> for (k in j.keys()) if (!jointBook7961.containsKey(k)) jointBook7961[k] = CortexLedger7885.labelStat8187().also { it.decode(j.optString(k)) } }
            restoreJointGenerations8372(o)
            // Outstanding revision weights were stamped on the books just replaced: revisions now go to the grade records only.
            graded8006.clear()
            val staleTraceCount8372 = traceArchive8372.clearRevisionCoordinates8372()
            if (staleTraceCount8372 > 0) counters.computeIfAbsent("TRACE_COORDINATES_RETIRED_AFTER_BOOK_RESTORE_8372") { AtomicLong(0) }
                .addAndGet(staleTraceCount8372.toLong())
            restoreNote8324 = "restored=$src seats=$seats calLanes=$lanesCal from=$n was=$now"
            inc("CORTEX_RESTORED_8324_$src")
            bootSeasoned8324 = seasoned8324(ledger)
            return
        }
        restoreNote8324 = "boot=$now kept=$keptN"
    }

    /** V5.0.7930 — BotService.onDestroy: save now (graded state between periodic saves was lost on restart). */
    // ── V5.0.8001 — the Cortex's voter seats through the hive (HiveEdge8000) ──

    /** This instance's seasoned seats: "S|voter|lane" = [scored, sseModel, sseBase, brierModel, brierBase, bins]
     *  and "B|voter|lane|bin" = [n, sum, sumSq, wins, runners, 0]. */
    fun hiveSnapshot8001(): Map<String, DoubleArray> = synchronized(this) {
        val out = HashMap<String, DoubleArray>()
        for ((id, st) in ledger.seats) {
            if (st.scored < 30) continue
            // V5.0.8291 — a seat seeded from the hive is not echoed back as this install's own until it has 30 local scores.
            if (!hiveExportable8291(st.scored, inheritedSeed8291[id])) continue
            out["${CortexForwardEpoch8521.HIVE_PREFIX}S|$id"] = doubleArrayOf(st.scored.toDouble(), st.sseModel, st.sseBase, st.brierModel, st.brierBase, st.bins.size.toDouble())
            for (i in 0 until st.binCount9029()) {
                val b = st.binRead9029(i)   // V5.0.9029 — an export reads the bins; it does not make them
                if (b.n >= 1.0) out["${CortexForwardEpoch8521.HIVE_PREFIX}B|$id|$i"] = doubleArrayOf(b.n, b.sum, b.sumSq, b.wins, b.runners, 0.0)
            }
            if (out.size > 6_000) break
        }
        out
    }

    // ── V5.0.8291 §HIVE_SEATS_ARE_A_PRIOR ──
    /** An inherited seat is seeded with at most this many scores (half of CortexLedger7885.MIN_SCORED). */
    private const val HIVE_SEAT_SEED_8291 = 30.0
    /** voterId|lane -> the scores this session seeded from the hive (echo guard). */
    private val inheritedSeed8291 = ConcurrentHashMap<String, Int>()

    /** Pure (V5.0.8291): the factor that scales [networkN] hive scores down to [HIVE_SEAT_SEED_8291] (1 when under it). */
    fun hiveSeatScale8291(networkN: Double): Double =
        if (!(networkN > 0.0) || !networkN.isFinite()) 0.0 else minOf(1.0, HIVE_SEAT_SEED_8291 / networkN)

    /** Pure (V5.0.8291): may a seat of [scored] scores, [seeded] of them inherited this session (null: none), be exported? */
    fun hiveExportable8291(scored: Int, seeded: Int?): Boolean = seeded == null || scored - seeded >= 30

    /**
     * V5.0.8001/8076 — an empty local seat can inherit a valid network snapshot.
     * Local observations are never overwritten while their progressive labels are outstanding.
     */
    fun hiveInherit8001(): Int {
        ensureLoaded()
        var n = 0
        val hive = com.lifecyclebot.engine.truth.HiveEdge8000
        synchronized(this) {
            for (hk in hive.netKeys8000("CX|${CortexForwardEpoch8521.HIVE_PREFIX}S|")) {
                val id = hk.removePrefix("CX|${CortexForwardEpoch8521.HIVE_PREFIX}S|")
                val net = hive.net8000(hk) ?: continue
                val parts = id.split('|')
                if (parts.size < 2) continue
                val bins = (CortexVoters7885.edgesFor(parts[0]) ?: continue).size + 1
                if (!CortexLedger7885.validHiveSeat8076(net, bins)) { inc("HIVE_SCORE_INVALID_8076"); continue }
                val importedBins = (0 until bins).map { hive.net8000("CX|${CortexForwardEpoch8521.HIVE_PREFIX}B|$id|$it") }
                if (importedBins.all { it == null } || importedBins.any { it != null && !CortexLedger7885.validHiveBin8076(it) }) {
                    inc("HIVE_BIN_INVALID_8076"); continue
                }
                val st = ledger.seat(parts[0], parts.drop(1).joinToString("|"), bins)
                // Seed an empty seat only. Replacing a local book invalidates outstanding label contributions.
                if (st.scored > 0 || (0 until st.binCount9029()).any { st.binRead9029(it).n > 0.0 } || st.bins.size != bins) continue
                // V5.0.8291 — the seed is the network's evidence scaled down to [HIVE_SEAT_SEED_8291] scores (its skill ratios, bin
                // means and rates kept): under MIN_SCORED, so an inherited seat holds no authority until this install has graded
                // it itself, and local grades outweigh the foreign ones from the first. It used to arrive at full network weight
                // (5.0.8286: seatsInherited=1354) — instantly "seasoned" on other builds' labels — and was re-exported as local.
                val ks = hiveSeatScale8291(net[0])
                val kb = hiveSeatScale8291(importedBins.sumOf { it?.getOrNull(0) ?: 0.0 })
                st.scored = (net[0] * ks).toInt(); st.sseModel = net[1] * ks; st.sseBase = net[2] * ks; st.brierModel = net[3] * ks; st.brierBase = net[4] * ks
                for (i in st.bins.indices) importedBins[i]?.let { b ->
                    st.bins[i].n = b[0] * kb; st.bins[i].sum = b[1] * kb; st.bins[i].sumSq = b[2] * kb; st.bins[i].wins = b[3] * kb; st.bins[i].runners = b[4] * kb
                }
                inheritedSeed8291[id] = st.scored
                n++
            }
        }
        if (n > 0) try { inc("SEATS_INHERITED_FROM_HIVE_8001") } catch (_: Throwable) {}
        return n
    }

    fun persistNow7930() {
        if (!loaded) return
        // V5.0.8094 — BotService.onDestroy calls this on the MAIN thread; the encode of the whole Cortex graph ran there
        // (8093 watchdog: CortexLedger7885\$Stat.encode / BotService.onDestroy among the ANR call sites; heap 511/512 MB).
        // The save runs on the persistence thread; a main-thread caller waits at most FLUSH_WAIT_MS_8094 for it.
        val work = Runnable {
            lastPendingPersistMs = System.currentTimeMillis()
            // V5.0.8652 — a user/shutdown flush is not a periodic hint: bypass
            // the measured-cost backpressure and preserve the existing delivery.
            persistBlocking8094(force8652 = true)
            try { LanePlaybook7907.persistNow7930() } catch (_: Throwable) {}
            try { CortexExit7897.persistNow7930() } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.ExitProfile7955.persistNow7955() } catch (_: Throwable) {} // V5.0.7955
            try { CortexTiming7900.persistNow7930() } catch (_: Throwable) {}
        }
        if (onMainThread8094()) {
            try { persistPool8094.submit(work).get(FLUSH_WAIT_MS_8094, java.util.concurrent.TimeUnit.MILLISECONDS) }
            catch (_: Throwable) { try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CORTEX_FLUSH_CONTINUES_IN_BACKGROUND_8094") } catch (_: Throwable) {} }
        } else work.run()
    }

    // V5.0.8327 — 1.5 s -> 250 ms: 8323 stack samples waited 1.0-1.7 s here on the main thread (BotService.onDestroy). The save
    // itself runs to completion on the persistence thread either way.
    private const val FLUSH_WAIT_MS_8094 = 250L
    private fun onMainThread8094(): Boolean = Thread.currentThread().name == "main"
    private val persistPool8094 = com.lifecyclebot.util.SharedClock9730.lane("cortex-persist-8094", Thread.MIN_PRIORITY)
    private val persistQueued8094 = java.util.concurrent.atomic.AtomicBoolean(false)

    private val closeCheckpoint9045 = CortexCloseCheckpoint9045(
        executor = persistPool8094,
        hasPending = { uncommittedCloseGrades8198.isNotEmpty() },
        remainingPaceMs = { closeCommitRemainingMs9045() },
        // The existing lock still serializes EVERY whole-graph encoder, including
        // shadow receipts and an explicit off-worker shutdown flush.
        commit = { synchronized(persistLock8325) {
            // A forced off-worker flush may have completed after the timer's
            // first pace check. Recheck while owning the ordered writer.
            if (closeCommitPacedNow9031()) false else commitWaitingCloses9031()
        } },
        onFailure = { inc("CORTEX_CLOSE_CHECKPOINT_WORKER_RETRY_9045") },
    )

    private fun requestCloseCheckpoint9045() {
        if (closeCheckpoint9045.request()) inc("CORTEX_CLOSE_CHECKPOINT_QUEUED_9045")
        else inc("CORTEX_CLOSE_CHECKPOINT_SCHEDULE_RETRY_9045")
    }

    /**
     * V5.0.8094 — every periodic / checkpoint save is queued on the one persistence thread, coalesced (at most one
     * queued): grading, assessing and UI threads never encode the graph themselves. The queued flag clears when the
     * save STARTS, so a change made during an encode schedules one more save.
     */
    private fun persist() {
        if (!loaded) return
        if (!persistQueued8094.compareAndSet(false, true)) return
        try {
            persistPool8094.execute { persistQueued8094.set(false); persistBlocking8094() }
        } catch (_: Throwable) { persistQueued8094.set(false) }
    }

    /**
     * V5.0.8325 §NO_IO_UNDER_THE_CORTEX_LOCK — saves are serialised on [persistLock8325], never on the Cortex monitor: 8094's
     * @Synchronized held the monitor through the SQLite writes (multi-MB rows), and every assessment queued behind them.
     * The books are still encoded under the Cortex lock (a consistent snapshot); the writes happen outside it.
     */
    private val persistLock8325 = Any()

    private fun persistBlocking8094(force8652: Boolean = false) { synchronized(persistLock8325) {
        if (!loaded) return
        // 8198 — never write a snapshot that separates the graded state from its receipt: while a close grade
        // awaits its durable commit, the close commit itself carries the state (see durableCloseCommit8198).
        // V5.0.9031 — closes that waited out the close-commit pace are committed here, together (commitWaitingCloses9031).
        if (uncommittedCloseGrades8198.isNotEmpty()) {
            if (force8652) {
                // Shutdown still attempts the durable write immediately. A store
                // refusal remains pending and gets an explicit worker retry.
                val committed9045 = try { commitWaitingCloses9031() }
                    finally { if (uncommittedCloseGrades8198.isNotEmpty()) requestCloseCheckpoint9045() }
                if (!committed9045) inc("CORTEX_CLOSE_FORCE_RETRY_9045")
            } else requestCloseCheckpoint9045()
            return
        }
        // V5.0.8429 — under memory pressure the grade book is encoded UNDER the Cortex lock (8418: one copy, not two), which on
        // the 8422 device (heap 94 %, CRITICAL the whole session) meant a multi-second lock hold on every periodic save
        // (encode=6916 ms, assessLockWait max 12465 ms: assessments and marks stalled behind it). A periodic save under
        // pressure now runs at most every [PRESSURE_SNAPSHOT_GAP_MS_8429]; close commits (durableCloseCommit8198) are untouched.
        val now8429 = System.currentTimeMillis()
        if (!force8652 && periodicSnapshotDeferred8429(snapshotEncodesInLock8418(memoryPressure8418()), now8429 - lastPeriodicSnapshotMs8429)) {
            inc("CHECKPOINT_DEFERRED_UNDER_PRESSURE_8429"); return
        }
        // V5.0.8652 — snapshots were being rebuilt 318 times in 63 minutes on
        // 8648, despite each encode taking ~6.3s (5.9s pending graph) and
        // thousands of GCs. A 65% *instantaneous* Java heap measurement did not
        // activate the pressure-only 8429 governor. Pace optional periodic saves
        // by their actual measured CPU/DB cost; a retry after failed save, a
        // forced/shutdown flush, and every atomic close/shadow receipt commit
        // retain their original durability behavior.
        if (!force8652 && lastPeriodicSnapshotMs8429 > 0L &&
            periodicSnapshotCostDeferred8652(lastSaveCostMs8497(), now8429 - lastPeriodicSnapshotMs8429)) {
            inc("CHECKPOINT_DEFERRED_ENCODER_COST_8652"); return
        }
        // V5.0.9218 — in a heap whose floor is over half its limit, a periodic snapshot keeps the floor gap from the last encode
        if (!force8652 && periodicHeldByHeapFloor9218()) { inc("CHECKPOINT_DEFERRED_HEAP_FLOOR_9218"); return }
        try {
            // V5.0.8325 — one consistent snapshot under the Cortex lock (re-checked: no close grade awaiting its receipt), written
            // after it is released; [durableCloseCommit8198] takes [persistLock8325] too, so an older snapshot is never written
            // after a newer close commit.
            val encode = snapshotEncoder8386(periodic = true) ?: return
            val blobs = encode()
            val dbAt = System.nanoTime()
            if (!LearningPersistence.saveTogetherVerified8386(blobs)) inc("CHECKPOINT_RETRY_8386") else lastPeriodicSnapshotMs8429 = now8429
            snapshotDbMs8386 = (System.nanoTime() - dbAt) / 1_000_000
            lastFullEncodeEndNanos9045 = System.nanoTime()   // V5.0.9045

        } catch (_: Throwable) {}
    } }

    private const val PRESSURE_SNAPSHOT_GAP_MS_8429 = 5L * 60_000L
    @Volatile private var lastPeriodicSnapshotMs8429 = 0L

    /** Pure measured-cost pace for OPTIONAL periodic snapshots only. An unmeasured first save runs normally. */
    internal fun periodicSnapshotCostGapMs8652(lastCostMs: Long): Long =
        if (lastCostMs <= 0L) 0L else maxOf(30_000L,
            minOf(SAVE_GAP_CAP_MS_8497, lastCostMs.coerceAtMost(SAVE_GAP_CAP_MS_8497) * SAVE_COST_GAP_MULT_8497))

    internal fun periodicSnapshotCostDeferred8652(lastCostMs: Long, sinceLastMs: Long): Boolean =
        sinceLastMs >= 0L && periodicSnapshotCostGapMs8652(lastCostMs) > sinceLastMs

    /** Pure (V5.0.8429): a periodic save that would encode under the lock waits out the gap since the last one. */
    internal fun periodicSnapshotDeferred8429(encodesInLock: Boolean, sinceLastMs: Long): Boolean =
        encodesInLock && sinceLastMs in 0L until PRESSURE_SNAPSHOT_GAP_MS_8429

    /** V5.0.8325 — the other components' status lines, read outside the Cortex lock (each takes its own locks). */
    private fun statusExternals8325(): Map<String, String> = mapOf(
        "invariants" to (try { CortexInvariants7911.statusLine() } catch (_: Throwable) { "unavailable" }),
        "tape" to (try { com.lifecyclebot.engine.market.LaunchTape7921.statusLine() } catch (_: Throwable) { "unavailable" }),
        "playbook" to (try { LanePlaybook7907.statusLine() } catch (_: Throwable) { "unavailable" }),
        "timing" to (try { CortexTiming7900.statusLine() } catch (_: Throwable) { "unavailable" }),
        "exit" to (try { CortexExit7897.statusLine() } catch (_: Throwable) { "unavailable" }),
        "stop" to (try { StopAuthority7887.statusLine() } catch (_: Throwable) { "unavailable" }),
    )

    // ── scoreboard (v1 §2.10) ──

    /**
     * V5.0.7919 — the in-app scoreboard card (a section of its own on the
     * Pipeline screen, kept under the 2,000-char section render cap): per lane,
     * what the Cortex has learned and which powers it holds; what it has done.
     */
    fun scoreboardCard(): String {
        if (VOTER_GRAPH_RETIRED_8623) return CortexCombiner9122.statusLine9122()
        ensureLoaded()
        return try {
            synchronized(this) {
                val seated = ledger.seats.entries.count { !it.key.contains('@') && !it.key.endsWith("|${CortexLedger7885.GLOBAL}") && it.value.authority() > 0.0 }
                val sb = StringBuilder()
                sb.append("  assessed=${assessed.get()} graded=${graded.get()} seated=$seated pending=${pending.size}\n")
                sb.append("  ${cardLine8187()}\n")  // V5.0.8187
                sb.append("  lane      graded  strong    refuse    legacySlope powers   (source-time v2; frozen target; executable net %)\n")
                diagnosticLanes8521().forEach { lane ->
                    val runner = isRunner(lane)
                    // V5.0.7955 — graduated authority: O from auth >= 0.5, size-up scaled by auth.
                    // V5.0.8153 — the authority actually held (realised + walk-forward caps), not the bare label fraction.
                    val auth7955 = heldFraction8153(lane)
                    val row8153 = LearningEntryTruth8153.verdictRow8153(gradeBook8144, lane, scoreVersion = CortexForwardEpoch8521.SCORE_VERSION)
                    val powers = buildString {
                        if (refusalPowerCurrent8372(lane, runner, true)) append("Rp ")
                        if (refusalPowerCurrent8372(lane, runner, false)) append("Rl ")
                        if (auth7955 >= OVERRULE_FRACTION_7955) append("O ")
                        if (auth7955 > 0.0) append("auth=${"%.2f".format(auth7955)} ")
                        if (calibration.suspends8372(lane, MIN_CONSISTENT_SLOPE, executableOffset8187(lane))) append("SUSPENDED ")
                        else if (calibration.insufficient8418(lane, executableOffset8187(lane))) append("INSUFFICIENT ")   // V5.0.8418
                        if (invertedCurrent8372(lane)) append("INVERTED")
                    }.trim().ifBlank { "shadow" }
                    val currentGraded = row8153.strongN + row8153.neutralN + row8153.refuseN
                    sb.append("  ${lane.take(9).padEnd(9)} ${currentGraded.toString().padStart(6)}  " +
                        "${fmtRow8153(row8153.strongN, row8153.strongMean).padEnd(9)} ${fmtRow8153(row8153.refuseN, row8153.refuseMean).padEnd(9)} ${"%.2f".format(calibration.slope(lane))}  $powers\n")
                }
                fun sum(prefix: String) = counters.entries.filter { it.key.startsWith(prefix) }.sumOf { it.value.get() }
                sb.append("  did: refusedPaper=${sum("REFUSED_PAPER")} refusedLive=${sum("REFUSED_LIVE")} overruled=${sum("OVERRULED_LIVE")} " +
                    "paperChosen=${sum("PAPER_CHOSEN_")} sizedUp=${sum("SIZED_UP_")} stackOverruled=${sum("STACK_SHRINK_OVERRULED_")} partialAuth=${sum("PARTIAL_AUTHORITY_")}\n")
                sb.append("  shadow: refuse=${sum("SHADOW_REFUSE")} overrule=${sum("SHADOW_OVERRULE")} choice=${sum("SHADOW_PAPER_CHOICE")} size=${sum("SHADOW_SIZE_UP")}\n")
                sb.append("  realised: " + board.realized.entries.sortedBy { it.key }.take(6).joinToString(" · ") { (k, arr) ->
                    "$k ${fmtStat(arr[2])}/${fmtStat(arr[1])}/${fmtStat(arr[0])}"
                }.ifBlank { "none yet" } + "  (strong/neutral/refuse)\n")
                sb.append("  legacyRealisedGate8136 (diagnostic only): denied=${sum("AUTHORITY_DENIED_REALISED_NEGATIVE_8136")} capped=${sum("AUTHORITY_CAPPED_REALISED_UNPROVEN_8136")}\n")
                sb.append("  legacyPromotion8144 (diagnostic only): " + board.books.entries.sortedByDescending { it.value.byBucket.sumOf { b -> b.n } }.take(4)
                    .joinToString(" · ") { (lane, _) -> "$lane ${walkForward8144(lane, null).verdict.name}" } +
                    " · labels repeat=${sum("LABEL_HYGIENE_REPEAT")} unexec=${sum("LABEL_HYGIENE_UNEXECUTABLE")} unresolved=${sum("LABEL_UNRESOLVED_8144")}\n")
                sb.append("  truth8153: lateFirstPrice=${sum("LABEL_HYGIENE_LATE_FIRST_PRICE_8153")} observedOnlyRevisions=${sum("REVISION_OBSERVED_ONLY_8153")} " +
                    "unboundFiled=${sum("REALIZED_UNBOUND_FILED_8153")} (source-time v2 cohorts; historical predictions archived separately)\n")
                sb.append("  ${CortexInversion8310.statusLine8310()}\n")  // V5.0.8310
                sb.append("  key: Rp/Rl refuse paper/live · O overrule (auth>=0.5) · auth current STRONG-vs-rest OOS proof · SUSPENDED calibration · INVERTED strong < neutral/refuse")
                sb.toString().take(1_900)
            }
        } catch (t: Throwable) { "  unavailable: ${t.javaClass.simpleName}" }
    }

    // ── V5.0.8069 — the Cortex panel (Learning screen): the same numbers as the scoreboard card, as data ──

    data class UiLane8069(
        val lane: String, val graded: Int,
        val strongN: Int, val strongMean: Double, val neutralN: Int, val neutralMean: Double,
        val refuseN: Int, val refuseMean: Double, val slope: Double, val auth: Double, val powers: String,
        /** V5.0.8153 — the decayed bucket books' means (pre-8146 labels included): display context only, never the verdict stats. */
        val legacyStrongMean8153: Double = Double.NaN, val legacyRefuseMean8153: Double = Double.NaN,
        val source8153: String = "",
        val strongMedian8165: Double = Double.NaN, val neutralMedian8165: Double = Double.NaN, val refuseMedian8165: Double = Double.NaN,
        val strongGrossMedian8198: Double = Double.NaN, val neutralGrossMedian8198: Double = Double.NaN, val refuseGrossMedian8198: Double = Double.NaN,
        /** 8198 — the lane's executable offset (points subtracted from every net read), shown so the net figures are legible. */
        val execOffset8198: Double = 0.0,
        /** 8269 — the original AATE provisional TAKE/REFUSE decision, not the Cortex bucket. */
        val aateTakeN8269: Int = 0, val aateRefuseN8269: Int = 0,
        val aateTakeGrossMedian8269: Double = Double.NaN, val aateRefuseGrossMedian8269: Double = Double.NaN,
        val aateTakeNetMedian8269: Double = Double.NaN, val aateRefuseNetMedian8269: Double = Double.NaN,
        val aateTakeNetMean8269: Double = Double.NaN, val aateRefuseNetMean8269: Double = Double.NaN,
        /** V5.0.8324 — the lane's ranking check (rank IC, top/bottom fifth, verdict); blank under 10 graded records. */
        val inversion8324: String = "",
        val calibrationState8521: String = "INSUFFICIENT_PAIRS",
        val targetHorizonMs8521: Long = CortexForwardEpoch8521.SCALP_MS,
        val authorityCode8521: String = "NO_RECORDS",
    )
    data class UiSeat8069(val key: String, val authority: Double, val skillPct: Double, val n: Int)
    data class UiVeto8069(val reason: String, val n: Int, val meanPct: Double, val sePct: Double)
    data class Ui8069(
        val assessed: Long, val graded: Long, val seated: Int, val pending: Int,
        val lanes: List<UiLane8069>, val seats: List<UiSeat8069>, val vetoes: List<UiVeto8069>,
    )

    /** A lane remains visible while its new source-correct evidence is still pending. */
    private fun diagnosticLanes8521(): List<String> = (LanePlaybook7907.menuLanes8383() + board.books.keys)
        .sortedWith(compareByDescending<String> { board.books[it]?.byBucket?.sumOf { b -> b.n } ?: 0.0 }.thenBy { it })

    fun ui8069(): Ui8069? = try {
        ensureLoaded()
        val ranks8325 = rankings8325()  // V5.0.8325 — ranked outside the lock (cached)
        synchronized(this) {
            val seatList = ledger.seats.entries
                .filter { !it.key.contains('@') && !it.key.endsWith("|${CortexLedger7885.GLOBAL}") }
                .map { (k, s) -> UiSeat8069(k, s.authority(), s.skill() * 100.0, s.scored) }
            val lanes = diagnosticLanes8521().map { lane ->
                val b = board.books[lane]
                val runner = isRunner(lane)
                val auth = heldFraction8153(lane)  // V5.0.8153 — the authority actually held
                val powers = buildString {
                    if (refusalPowerCurrent8372(lane, runner, true)) append("refuse-paper ")
                    if (refusalPowerCurrent8372(lane, runner, false)) append("refuse-live ")
                    if (auth >= OVERRULE_FRACTION_7955) append("overrule ")
                    if (calibration.suspends8372(lane, MIN_CONSISTENT_SLOPE, executableOffset8187(lane))) append("suspended ")
                    if (invertedCurrent8372(lane)) append("inverted")
                }.trim().ifBlank { "shadow" }
                // V5.0.8153 — the verdict stats come from the tradeable grade records (executable, first of episode, on time);
                // the decayed bucket books still carry the pre-8146 repeat-inflated labels and are kept as legacy fields only.
                val v = LearningEntryTruth8153.verdictRow8153(gradeBook8144, lane, scoreVersion = CortexForwardEpoch8521.SCORE_VERSION)
                val d8269 = LearningEntryTruth8153.decisionRow8269(gradeBook8144, lane, scoreVersion = CortexForwardEpoch8521.SCORE_VERSION)
                UiLane8069(lane, v.strongN + v.neutralN + v.refuseN, v.strongN, v.strongMean, v.neutralN, v.neutralMean,
                    v.refuseN, v.refuseMean, calibration.slope(lane), auth, powers,
                    legacyStrongMean8153 = b?.byBucket?.getOrNull(2)?.mean() ?: Double.NaN,
                    legacyRefuseMean8153 = b?.byBucket?.getOrNull(0)?.mean() ?: Double.NaN,
                    source8153 = "SOURCE_TIME_V2_8521; old forward aggregates archived separately",
                    strongMedian8165 = v.strongMedian, neutralMedian8165 = v.neutralMedian, refuseMedian8165 = v.refuseMedian,
                    strongGrossMedian8198 = v.strongGrossMedian8198, neutralGrossMedian8198 = v.neutralGrossMedian8198, refuseGrossMedian8198 = v.refuseGrossMedian8198,
                    execOffset8198 = execOffsetByLane8187[lane] ?: 0.0,
                    aateTakeN8269 = d8269.takeN, aateRefuseN8269 = d8269.refuseN,
                    aateTakeGrossMedian8269 = d8269.takeGrossMedian, aateRefuseGrossMedian8269 = d8269.refuseGrossMedian,
                    aateTakeNetMedian8269 = d8269.takeNetMedian, aateRefuseNetMedian8269 = d8269.refuseNetMedian,
                    aateTakeNetMean8269 = d8269.takeNetMean, aateRefuseNetMean8269 = d8269.refuseNetMean,
                    calibrationState8521 = calibration.rankState8418(lane, executableOffset8187(lane)),
                    targetHorizonMs8521 = CortexForwardEpoch8521.targetHorizon(CortexForwardEpoch8521.targetKind(lane)),
                    authorityCode8521 = authorityCode8366(lane),
                    inversion8324 = "current ${authorityTest8366(lane).compact()}" +
                        (ranks8325[lane]?.short?.let { " · source-time-v2 rank: $it" } ?: ""))
            }
            val vetoes = vetoBook.entries.filter { it.value.n >= 5.0 }.sortedByDescending { it.value.n }.take(10).map { (k, st) ->
                UiVeto8069(k, st.n.toInt(), st.mean(), if (st.n > 1.0) kotlin.math.sqrt(st.variance() / st.n) else Double.NaN)
            }
            Ui8069(assessed.get(), graded.get(), seatList.count { it.authority > 0.0 }, pendingCount(), lanes,
                seatList.filter { it.n > 0 }.sortedByDescending { it.authority * 1000 + it.skillPct }.take(10), vetoes)
        }
    } catch (_: Throwable) { null }

    fun statusLine(): String {
        if (VOTER_GRAPH_RETIRED_8623) return CortexCombiner9122.statusLine9122()
        ensureLoaded()
        val credits = credits7888()
        // V5.0.8325 §LOCK_ONLY_FOR_SMALL_STATE — every other component's status line and the ranking (grade-book sorts) are
        // read BEFORE the Cortex lock: 8323 held the monitor through all of them (assessLockWait8324 max 121 s).
        val ext8325 = statusExternals8325()
        val inversion8325 = inversionLine8324()
        val spill8575 = spillLine8575()   // V5.0.8575 — read before the model lock
        return synchronized(this) {
            val n = assessed.get()
            val avgMs = if (n > 0) assessNanos.get() / n / 1_000_000.0 else 0.0
            val seats: List<Triple<String, CortexLedger7885.Seat, Double>> = ledger.seats.entries
                .filter { !it.key.contains('@') && !it.key.endsWith("|${CortexLedger7885.GLOBAL}") }
                .map { (k, s) -> Triple(k, s, s.authority()) }
            val seated = seats.filter { it.third > 0.0 }.sortedByDescending { it.third }
            val bestByVoter = seats.groupBy { it.first.substringBefore('|') }
                .mapValues { (_, l) -> l.maxByOrNull { it.second.skill() } }
                .values.filterNotNull().sortedByDescending { it.second.skill() }
            val laneLines = diagnosticLanes8521().joinToString("\n") { lane ->
                val b = board.books[lane] ?: CortexScoreboard7885.Book()
                val runner = isRunner(lane)
                val v8153 = LearningEntryTruth8153.verdictRow8153(gradeBook8144, lane, scoreVersion = CortexForwardEpoch8521.SCORE_VERSION)
                val horizon = CortexForwardEpoch8521.targetHorizon(CortexForwardEpoch8521.targetKind(lane)) / 60_000L
                "      $lane(${horizon}m${if (runner) ",runner" else ""}${if (invertedCurrent8372(lane)) ",INVERTED" else ""}): " +
                    "currentSourceTimeV2_8372[refuse=${fmtRow8153(v8153.refuseN, v8153.refuseMean)} " +
                    "neutral=${fmtRow8153(v8153.neutralN, v8153.neutralMean)} " +
                    "strong=${fmtRow8153(v8153.strongN, v8153.strongMean)} held=${"%.2f".format(heldFraction8153(lane))}] " +
                    "legacyDecayed[refuse=${fmtStat(b.byBucket[0])} neutral=${fmtStat(b.byBucket[1])} strong=${fmtStat(b.byBucket[2])}] " +
                    "| legacyAdmit=${fmtStat(b.legacyAdmitted)} legacyRefuse=${fmtStat(b.legacyRefused)} missedStrong=${fmtStat(b.missedStrong)} " +
                    "| authority: paperRefuse=${refusalPowerCurrent8372(lane, runner, true)} liveRefuse=${refusalPowerCurrent8372(lane, runner, false)} liveOverrule=${heldFraction8153(lane) >= OVERRULE_FRACTION_7955} auth=${"%.2f".format(heldFraction8153(lane))}"
            }
            "bar=${CortexScoreboard7885.BAR_VERSION} voters=${CortexVoters7885.votersLine8003()} assessed=$n (${"%.2f".format(avgMs)}ms) captureQ=${captureQueued8187.get()} ${captureOverflowStatsLocked8399()} pending=${pending.size} $spill8575 graded=${graded.get()} implausibleRefused8388=${gradeBook8144.implausibleRefused8388} " +
                "seats=${seats.size} seated=${seated.size}\n" +
                "      vote cleaning (§8007): ${synchronized(this) { ledger.cleanLine8007() }}\n" +
                "      store (§8324 restore without reset): bootSeasoned=$bootSeasoned8324 calibrationLanes=${calibration.laneCount8324()} $restoreNote8324 ${assessWaitLine8324()}\n" +
                "      invariants & provenance v11 (§7911): ${ext8325["invariants"]}\n" +
                "      compute (§2.9 v1, 7909): pool active=${pool.activeCount} queued=${pool.queue.size} captureActive8171=${capturePool8171.activeCount} captureQueued8171=${capturePool8171.queue.size} done=${pool.completedTaskCount} slowVoters=${CortexVoters7885.slowLine()} " +
                "${CortexVoters7885.memoLine8169()} ${CortexAudit8169.captureLine()} ${assessLatencyLine8187()} ${CortexVoters7885.budgetLine8187()}\n" +
                "      data economy (§B.6): creditsToday=${"%.0f".format(credits)} perAssessedDecision=${if (n > 0) "%.1f".format(credits / n) else "-"} perGradedDecision=${if (graded.get() > 0) "%.1f".format(credits / graded.get()) else "-"} " +
                "(day credits / session decisions) ${economyLine8187()}\n" +
                "      graduation (§8187): ${bindingLine8187()} authority=${blockLine8187()} ${synchronized(this) { authorityLine8366() }}\n" +
                "      executable labels (§8187, authority reads label - lane gap): ${execLine8187()}\n" +
                "      outcome truth v12 (§7912, whole-position closes): ${realLedgers.entries.joinToString(" · ") { (mode, l) ->
                    val seated = l.seats.entries.filter { !it.key.contains('@') && !it.key.endsWith("|${CortexLedger7885.GLOBAL}") && it.value.scored > 0 }
                    "$mode closes=${l.lanes.entries.filter { !it.key.contains('@') && it.key != CortexLedger7885.GLOBAL }.sumOf { it.value.n }.toInt()} " +
                        "best=[${seated.sortedByDescending { it.value.skill() }.take(4).joinToString(",") { "${it.key} ${"%+.1f".format(it.value.skill() * 100)}%/n${it.value.scored}" }}]"
                }.ifBlank { "no closes yet" }}\n" +
                "      launch tape v16 (§7921): ${ext8325["tape"]}\n" +
                "      lane playbooks (§7907): ${ext8325["playbook"]}\n" +
                "      calibration v7 (§7901): slope=${calibration.line()} ${calibration.isoLine8366()}\n" +
                "      entry opportunity policy (§8522): ${CortexOpportunityPolarity8522.statusLine8522()}\n" +
                "      ${shadowLedgerLine8418()} (shadow exits: report only, never assess / authority / sizing)\n" +
                "      timing cortex v6 (§7900): ${ext8325["timing"]}\n" +
                "      exit cortex v3 (§7897): ${ext8325["exit"]}\n" +
                "      stop authority (§7887): ${ext8325["stop"]}\n" +
                "      strong-cohort doors (§8201): offered=${counters["STRONG_COHORT_OFFERED_8200"]?.get() ?: 0L} " +
                    counters.entries.filter { it.key.startsWith("STRONG_COHORT_NULL_8201_") }.sortedByDescending { it.value.get() }
                        .joinToString(" ") { "${it.key.removePrefix("STRONG_COHORT_NULL_8201_")}=${it.value.get()}" }.ifBlank { "null=0" } + "\n" +
                "      actions: ${counters.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}\n" +
                "      seated (authority): ${seated.take(12).joinToString(" · ") { (k, s, a) -> "$k a=${"%.2f".format(a)} skill=${"%.1f".format(s.skill() * 100)}% n=${s.scored}" }.ifBlank { "none yet — a seat needs ${CortexLedger7885.MIN_SCORED} graded predictions beating the lane mean out-of-sample" }}\n" +
                "      best skill per voter (return R² · win-prob Brier · log-loss): ${bestByVoter.take(10).joinToString(" · ") { (k, s, _) -> "$k ${"%+.1f".format(s.skill() * 100)}%/${"%+.1f".format(s.brierSkill() * 100)}%/${"%+.1f".format(s.logLossSkill() * 100)}% n${s.scored}" }.ifBlank { "-" }}\n" +
                "      voter failures: ${voterFailures.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "0" }}\n" +
                laneLines.ifBlank { "      lanes: no graded decisions yet" } + "\n" +
                "      verdict x setup (§7961): ${jointLine7961()}\n" +
                "      grade records (§8144 observed vs executable, walk-forward): ${gradeLine8144()}\n" +
                "      ranking (§8324 does the Cortex rank-order forward returns?): ${inversion8325}\n" +
                "      veto audit (refused candidates' forward return): " +
                vetoBook.entries.filter { it.value.n >= 5.0 }.sortedByDescending { it.value.n }.take(12).joinToString(" · ") { (r, st) ->
                    val se = if (st.n > 1.0) kotlin.math.sqrt(st.variance() / st.n) else Double.POSITIVE_INFINITY
                    val flag = if (st.n >= 40.0 && st.mean() - se > 2.0 && vetoRobustProof8185(st)) " REFUSING_WINNERS"
                        else if (st.n >= 40.0 && st.mean() - se > 2.0) " OUTLIER_SUSPECT_8185"  // V5.0.8185 — winners only on implausible labels
                        else if (st.n >= 40.0 && st.suspect8187() && st.rawMean8187() > 2.0) " OUTLIER_SUSPECT_8185"  // V5.0.8187 — read robust, raw shown
                        else if (st.n >= 40.0 && st.mean() + se < -2.0) " ok" else ""
                    "$r ${fmtStat(st)}$flag"
                }.ifBlank { "none yet" } + "\n" +
                "      realised whole-position outcome by entry verdict: " +
                board.realized.entries.sortedBy { it.key }.joinToString(" · ") { (k, arr) ->
                    "$k refuse=${fmtStat(arr[0])} neutral=${fmtStat(arr[1])} strong=${fmtStat(arr[2])}"
                }.ifBlank { "none yet" }
        }
    }
}
