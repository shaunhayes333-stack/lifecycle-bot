package com.lifecyclebot.engine

import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import com.lifecyclebot.util.AppDispatchers

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.exp

/**
 * UnifiedPolicyHead — V5.0.4094 (AGI multi-head per-lane learning)
 * ════════════════════════════════════════════════════════════════════════════
 * V5.9.1262 — single online logistic head over committee signals (entry).
 * V5.0.4093 — authority tiers (BOOTSTRAP / ADVISORY / LEARNED / AUTHORITATIVE)
 *             with widening conviction range as trained samples accumulate.
 * V5.0.4094 — PER-LANE HEADS. Each lane (MOONSHOT, STANDARD, BLUECHIP, ...)
 *             gets its OWN weight vector + bias + training counter + feature
 *             means. Warm-started from the global head so a new lane inherits
 *             the average of what worked elsewhere, then specialises. Brier
 *             score per lane → calibration-aware authority: a head with bad
 *             calibration gets pulled back to ADVISORY tier until it earns
 *             trust back.
 * V5.0.6681 — CAUSAL ENTRY BINDING. Entry features are frozen against the
 *             canonical opened position + owner lane. A terminal outcome trains
 *             exactly one owner-lane head and the global head exactly once.
 *             Contributor/read-only lanes can no longer receive the owner's
 *             realised label, and later same-mint evaluations cannot overwrite
 *             the entry features that actually caused the position.
 *
 * MODEL: online logistic regression, NF features + bias, SGD per-lane.
 *
 * DOCTRINE COMPLIANCE:
 *   • Per-lane sub-head + global head update together ONCE per real terminal trade.
 *   • Soft-shape only — multiplier in [0.60, 1.40] (LEARNED) or [0.30, 1.80]
 *     (AUTHORITATIVE). Terminal-veto authority is lane-own only.
 *   • Bootstrap-safe — trade-one shaping ramps into lane-local authority.
 *   • Persisted per-lane weights and position-bound causal snapshots, fail-open.
 *   • Brier-calibrated — bad calibration demotes authority but never disables.
 */
object UnifiedPolicyHead {

    private const val LR             = 0.03
    private const val L2             = 1e-4
    private const val NF             = 6
    private const val MULT_FLOOR     = 0.60
    private const val MULT_CAP       = 1.40
    private const val MULT_FLOOR_AUTH = 0.30
    private const val MULT_CAP_AUTH   = 1.80
    // V5.0.4179 / V5.0.6005 — aggressive online authority thresholds.
    // V5.0.7277 — tiers read the shared evidence bar (were 3 / 10 / 25). A
    // per-lane head reached AUTHORITATIVE at 26 closes and was overriding the
    // stack on that; it now needs a hundred.
    private const val AUTHORITY_ADVISORY      = com.lifecyclebot.engine.truth.EvidenceMaturity7277.ADVISORY_CLOSES
    private const val AUTHORITY_LEARNED       = com.lifecyclebot.engine.truth.EvidenceMaturity7277.LEARNED_CLOSES
    private const val AUTHORITY_AUTHORITATIVE = com.lifecyclebot.engine.truth.EvidenceMaturity7277.AUTHORITATIVE_CLOSES
    private const val BRIER_HEALTHY_MAX = 0.22
    private const val BRIER_DRIFTING_MAX = 0.27

    // V5.0.6681 — old persisted weights were trained by mint-wide multi-lane
    // fanout (one close could update global N times and label non-owner lanes).
    // They are not statistically compatible with owner-bound training.
    private const val MODEL_VERSION_V6681 = 6681

    private class ModeModel7835 {
        val w: DoubleArray = DoubleArray(NF) { 0.0 }
        @Volatile var bias: Double = 0.0
        @Volatile var trained: Long = 0L
        val featMean: DoubleArray = DoubleArray(NF) { 0.5 }
        val laneHeads: java.util.concurrent.ConcurrentHashMap<String, LaneHead> = java.util.concurrent.ConcurrentHashMap<String, LaneHead>()
        val pending: java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, DoubleArray>> = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, DoubleArray>>()
        val pendingByPosition6681: java.util.concurrent.ConcurrentHashMap<String, BoundEntry6681> = java.util.concurrent.ConcurrentHashMap<String, BoundEntry6681>()
        val obsMean7389: DoubleArray = DoubleArray(NF) { 0.5 }
        val obsVar7389: DoubleArray = DoubleArray(NF) { 0.0 }
        val obsDupDiff7389: Array<DoubleArray> = Array(NF) { DoubleArray(NF) { 0.0 } }
        @Volatile var obsCount7389: Long = 0L
        @Volatile var degenerateCount7389: Int = NF
    }
    private val models7835 = java.util.concurrent.ConcurrentHashMap<String, ModeModel7835>()
    private fun model7835() = models7835.computeIfAbsent(LearningEnvironment7835.mode()) { ModeModel7835() }
    private val w: DoubleArray
        get() = model7835().w
    private var bias: Double
        get() = model7835().bias
        set(value) { model7835().bias = value }
    private var trained: Long
        get() = model7835().trained
        set(value) { model7835().trained = value }
    private val featMean: DoubleArray
        get() = model7835().featMean
    private val laneHeads: java.util.concurrent.ConcurrentHashMap<String, LaneHead>
        get() = model7835().laneHeads
    private val pending: java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, DoubleArray>>
        get() = model7835().pending
    private val pendingByPosition6681: java.util.concurrent.ConcurrentHashMap<String, BoundEntry6681>
        get() = model7835().pendingByPosition6681
    private val obsMean7389: DoubleArray
        get() = model7835().obsMean7389
    private val obsVar7389: DoubleArray
        get() = model7835().obsVar7389
    private val obsDupDiff7389: Array<DoubleArray>
        get() = model7835().obsDupDiff7389
    private var obsCount7389: Long
        get() = model7835().obsCount7389
        set(value) { model7835().obsCount7389 = value }
    private var degenerateCount7389: Int
        get() = model7835().degenerateCount7389
        set(value) { model7835().degenerateCount7389 = value }


    private data class LaneHead(
        val w: DoubleArray = DoubleArray(NF) { 0.0 },
        var bias: Double = 0.0,
        var trained: Long = 0L,
        val featMean: DoubleArray = DoubleArray(NF) { 0.5 },
        var brierSum: Double = 0.0,
        var brierN: Long = 0L,
    )

    private data class BoundEntry6681(
        val mint: String,
        val ownerLane: String,
        val features: DoubleArray,
    )



    // Decision-time scratchpad. Multiple desks may evaluate the same mint, but
    // these observations are NOT outcomes. At canonical open, only the elected
    // owner's feature vector is copied into pendingByPosition6681 and this map is
    // cleared for that mint.


    private val trainingLock6681 = Any()

    private val advisoryUsageCount = java.util.concurrent.atomic.AtomicLong(0)
    private val authoritativeOverrideCount = java.util.concurrent.atomic.AtomicLong(0)
    private val calibrationDemoteCount = java.util.concurrent.atomic.AtomicLong(0)
    private val causalBoundCount6681 = java.util.concurrent.atomic.AtomicLong(0)
    private val causalOutcomeCount6681 = java.util.concurrent.atomic.AtomicLong(0)
    private val causalMissCount6681 = java.util.concurrent.atomic.AtomicLong(0)
    private val legacyAmbiguousDropCount6681 = java.util.concurrent.atomic.AtomicLong(0)
    @Volatile private var appContext: Context? = null

    fun trainedCount(): Long = trained
    fun advisoryUsageHits(): Long = advisoryUsageCount.get()
    fun authoritativeOverrideHits(): Long = authoritativeOverrideCount.get()
    fun calibrationDemoteHits(): Long = calibrationDemoteCount.get()
    fun causalBoundCount6681(): Long = causalBoundCount6681.get()
    fun causalOutcomeCount6681(): Long = causalOutcomeCount6681.get()
    fun causalMissCount6681(): Long = causalMissCount6681.get()

    /**
     * V5.0.6605 §PWIN_BOOTSTRAP_SEMANTICS.
     * Returns the LANE'S OWN-head trained count with no global fallback.
     */
    fun laneOwnHeadTrainedCount6605(lane: String): Long {
        val h = laneHeads[normalizeLane(lane)] ?: return 0L
        return h.trained
    }

    /** Explicit tier of the LANE'S OWN head, without global fallback. */
    fun laneOwnHeadAuthority6605(lane: String): AuthorityTier {
        val n = laneOwnHeadTrainedCount6605(lane)
        return capForDegenerateInputs7389(when {
            n >= AUTHORITY_AUTHORITATIVE -> AuthorityTier.AUTHORITATIVE
            n >= AUTHORITY_LEARNED       -> AuthorityTier.LEARNED
            n >= AUTHORITY_ADVISORY      -> AuthorityTier.ADVISORY
            else                          -> AuthorityTier.BOOTSTRAP
        })
    }

    // V5.0.7389 §DEGENERATE_INPUT_AUTHORITY_CAP.
    // Live audit: 3 of the 6 inputs arrive as constant 0.5 and mlEntryConf == candConf (both the noisy V3
    // score), yet the head graduated to AUTHORITATIVE on close count alone and drove vetoes/sizing. We now
    // track decision-time input variance (runtime EWMA over stamp()) and cap the tier at ADVISORY while more
    // than two features are constant or exact duplicates of another feature, or before enough observations
    // exist to tell. Training is untouched — the head keeps learning; only its VETO authority is capped
    // (laneHasOwnAuthoritativeHead, laneOwnHeadAuthority6605), never the floor/sizing tier.
    private const val DEGEN_MIN_OBS_7389 = 50L
    private const val DEGEN_VAR_EPS_7389 = 1e-4
    private const val DEGEN_DUP_EPS_7389 = 1e-3
    private const val DEGEN_MAX_FEATURES_7389 = 2
    private const val DEGEN_ALPHA_7389 = 0.02
    private val degenLock7389 = Any()






    private fun observeInputs7389(x: DoubleArray) {
        if (x.size < NF) return
        synchronized(degenLock7389) {
            val first = obsCount7389 == 0L
            for (i in 0 until NF) {
                if (first) { obsMean7389[i] = x[i]; obsVar7389[i] = 0.0 } else {
                    val d = x[i] - obsMean7389[i]
                    obsMean7389[i] += DEGEN_ALPHA_7389 * d
                    obsVar7389[i] = (1.0 - DEGEN_ALPHA_7389) * (obsVar7389[i] + DEGEN_ALPHA_7389 * d * d)
                }
                for (j in 0 until i) {
                    val diff = kotlin.math.abs(x[i] - x[j])
                    obsDupDiff7389[i][j] = if (first) diff else obsDupDiff7389[i][j] + DEGEN_ALPHA_7389 * (diff - obsDupDiff7389[i][j])
                }
            }
            obsCount7389 += 1
            var degen = 0
            for (i in 0 until NF) {
                val constant = obsVar7389[i] < DEGEN_VAR_EPS_7389
                var duplicate = false
                if (!constant) {
                    for (j in 0 until i) {
                        if (obsVar7389[j] >= DEGEN_VAR_EPS_7389 && obsDupDiff7389[i][j] < DEGEN_DUP_EPS_7389) { duplicate = true; break }
                    }
                }
                if (constant || duplicate) degen += 1
            }
            degenerateCount7389 = degen
        }
    }

    /** V5.0.7389 — true while the inputs are too degenerate (or too few observed) for authority above ADVISORY. */
    private fun inputsDegenerate7389(): Boolean =
        obsCount7389 < DEGEN_MIN_OBS_7389 || degenerateCount7389 > DEGEN_MAX_FEATURES_7389

    private fun capForDegenerateInputs7389(tier: AuthorityTier): AuthorityTier {
        if (tier.ordinal <= AuthorityTier.ADVISORY.ordinal) return tier
        if (!inputsDegenerate7389()) return tier
        try { PipelineHealthCollector.labelInc("UPH_AUTHORITY_CAPPED_DEGENERATE_INPUTS_7389") } catch (_: Throwable) {}
        return AuthorityTier.ADVISORY
    }

    enum class AuthorityTier(val minSamples: Long) {
        BOOTSTRAP(0L),
        ADVISORY(AUTHORITY_ADVISORY),
        LEARNED(AUTHORITY_LEARNED),
        AUTHORITATIVE(AUTHORITY_AUTHORITATIVE),
    }

    data class Signals(
        val mlEntryConf: Double,
        val symGreenLight: Double,
        val evRatio: Double,
        val metaConviction: Double,
        val fwdPWin: Double,
        val candConf: Double,
    ) {
        fun toArray() = doubleArrayOf(
            mlEntryConf.coerceIn(0.0,1.0), symGreenLight.coerceIn(0.0,1.0),
            evRatio.coerceIn(0.0,1.0), metaConviction.coerceIn(0.0,1.0),
            fwdPWin.coerceIn(0.0,1.0), candConf.coerceIn(0.0,1.0)
        )
    }

    private fun sigmoid(z: Double) = 1.0 / (1.0 + exp(-z.coerceIn(-30.0, 30.0)))

    private fun rawProbGlobal(x: DoubleArray): Double {
        var z = bias
        for (i in 0 until NF) z += w[i] * (x[i] - featMean[i])
        return sigmoid(z)
    }

    private fun rawProbLane(h: LaneHead, x: DoubleArray): Double {
        var z = h.bias
        for (i in 0 until NF) z += h.w[i] * (x[i] - h.featMean[i])
        return sigmoid(z)
    }

    private fun normalizeLane(lane: String): String = lane.trim().uppercase().ifBlank { "STANDARD" }

    private fun getOrCreateLaneHead(lane: String): LaneHead {
        return laneHeads.computeIfAbsent(lane) {
            LaneHead().also { h ->
                for (i in 0 until NF) { h.w[i] = w[i]; h.featMean[i] = featMean[i] }
                h.bias = bias
            }
        }
    }

    fun predictWinProb(s: Signals): Double = predictWinProb("STANDARD", s)
    fun predictWinProb(lane: String, s: Signals): Double = try {
        val h = laneHeads[normalizeLane(lane)]
        if (h != null && h.trained >= 8L) rawProbLane(h, s.toArray()) else rawProbGlobal(s.toArray())
    } catch (_: Throwable) { 0.5 }

    fun brierScore(lane: String): Double {
        val h = laneHeads[normalizeLane(lane)] ?: return 0.25
        return if (h.brierN > 0L) h.brierSum / h.brierN else 0.25
    }

    fun currentAuthority(): AuthorityTier = currentAuthority("STANDARD")

    /**
     * V5.0.6681 §LANE_OWN_TERMINAL_AUTHORITY.
     *
     * V5.0.6596 correctly prevented a cold lane from being terminal-vetoed by
     * the global head. V5.0.6604 later reintroduced that exact failure for the
     * MEME family by treating global trained>=50 as if the lane itself were
     * authoritative. That made a cross-lane/global bias capable of vetoing a
     * fresh specialist before the specialist had causal owner-labelled samples.
     *
     * The global head remains a warm-start and soft-shaping fallback, but a
     * terminal learned veto requires the lane's OWN calibrated sample history.
     */
    fun laneHasOwnAuthoritativeHead(lane: String): Boolean {
        val h = laneHeads[normalizeLane(lane)] ?: return false
        // V5.0.7389 — degenerate inputs cap authority at ADVISORY, so no terminal-veto head either.
        if (inputsDegenerate7389()) return false
        return h.trained >= AUTHORITY_AUTHORITATIVE
    }

    /**
     * Per-lane authority tier — calibration-aware. V5.0.7389: NOT capped for
     * degenerate inputs. This tier maps to entry score floors and sizing, where
     * ADVISORY is the strictest tier, so capping it here would tighten entries
     * (the governor is advisory). The cap applies only where the head can veto:
     * laneHasOwnAuthoritativeHead and laneOwnHeadAuthority6605 (the pWin gate).
     */
    fun currentAuthority(lane: String): AuthorityTier {
        val h = laneHeads[normalizeLane(lane)] ?: return globalAuthority()
        val rawTier = when {
            h.trained >= AUTHORITY_AUTHORITATIVE -> AuthorityTier.AUTHORITATIVE
            h.trained >= AUTHORITY_LEARNED       -> AuthorityTier.LEARNED
            h.trained >= AUTHORITY_ADVISORY      -> AuthorityTier.ADVISORY
            else                                  -> AuthorityTier.BOOTSTRAP
        }
        if (h.brierN >= 20L) {
            val brier = h.brierSum / h.brierN
            if (brier > BRIER_DRIFTING_MAX && rawTier != AuthorityTier.BOOTSTRAP) {
                calibrationDemoteCount.incrementAndGet()
                try { com.lifecyclebot.engine.SentienceOrchestrator.noteRuntimeEvent(
                    "AGI_BRAIN_DEMOTED",
                    "lane=${normalizeLane(lane)} brier=${"%.3f".format(brier)} from=${rawTier.name} brain=entry",
                    "WARN"
                ) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.SentientPersonality.injectAutonomousThought(
                    "Calibration drift on ${normalizeLane(lane)}. Brier=${"%.3f".format(brier)}. I'm pulling back to a lower tier and re-learning."
                ) } catch (_: Throwable) {}
                return when (rawTier) {
                    AuthorityTier.AUTHORITATIVE -> AuthorityTier.LEARNED
                    AuthorityTier.LEARNED       -> AuthorityTier.ADVISORY
                    AuthorityTier.ADVISORY      -> AuthorityTier.BOOTSTRAP
                    AuthorityTier.BOOTSTRAP     -> AuthorityTier.BOOTSTRAP
                }
            }
        }
        return rawTier
    }

    private fun globalAuthority(): AuthorityTier = when {
        trained >= AUTHORITY_AUTHORITATIVE -> AuthorityTier.AUTHORITATIVE
        trained >= AUTHORITY_LEARNED       -> AuthorityTier.LEARNED
        trained >= AUTHORITY_ADVISORY      -> AuthorityTier.ADVISORY
        else                                -> AuthorityTier.BOOTSTRAP
    }

    fun conviction(s: Signals): Double = conviction("STANDARD", s)
    fun conviction(lane: String, s: Signals): Double {
        return try {
            val laneKey = normalizeLane(lane)
            val h = laneHeads[laneKey]
            val auth = currentAuthority(laneKey)
            val trainedForRamp6077 = h?.trained ?: trained
            if (trainedForRamp6077 <= 0L && auth == AuthorityTier.BOOTSTRAP) return 1.0
            val p = if (h != null && h.trained >= 1L) rawProbLane(h, s.toArray()) else rawProbGlobal(s.toArray())
            advisoryUsageCount.incrementAndGet()
            val trade1Ramp6077 = if (auth == AuthorityTier.BOOTSTRAP)
                (trainedForRamp6077.toDouble() / AUTHORITY_ADVISORY.toDouble()).coerceIn(0.25, 1.0)
            else 1.0
            (1.0 + (p - 0.5) * 1.6 * trade1Ramp6077).coerceIn(MULT_FLOOR, MULT_CAP)
        } catch (_: Throwable) { 1.0 }
    }

    fun authoritativeConviction(s: Signals): Double? = authoritativeConviction("STANDARD", s)
    fun authoritativeConviction(lane: String, s: Signals): Double? {
        return try {
            val laneKey = normalizeLane(lane)
            val auth = currentAuthority(laneKey)
            if (auth == AuthorityTier.BOOTSTRAP || auth == AuthorityTier.ADVISORY) return null
            val h = laneHeads[laneKey]
            val p = if (h != null && h.trained >= 8L) rawProbLane(h, s.toArray()) else rawProbGlobal(s.toArray())
            val slope = if (auth == AuthorityTier.AUTHORITATIVE) 2.6 else 1.6
            val (floor, cap) = if (auth == AuthorityTier.AUTHORITATIVE)
                MULT_FLOOR_AUTH to MULT_CAP_AUTH
            else MULT_FLOOR to MULT_CAP
            authoritativeOverrideCount.incrementAndGet()
            (1.0 + (p - 0.5) * slope).coerceIn(floor, cap)
        } catch (_: Throwable) { null }
    }

    /** Production observation preserves the incumbent input-health meter, but no
     * mint-wide scratch observation is written: exact features travel with the ticket.
     * The serving weights remain frozen until the separate challenger earns proof. */
    internal fun observeActualInputs9866(s: Signals) {
        observeInputs7389(s.toArray())
    }

    /** Decision-time observation only; no outcome is attached here. (Legacy/test API.) */
    fun stamp(mint: String, s: Signals) { stamp(mint, "STANDARD", s) }
    fun stamp(mint: String, lane: String, s: Signals) {
        try {
            val laneKey = normalizeLane(lane)
            val x7389 = s.toArray()
            observeInputs7389(x7389) // V5.0.7389 — input degeneracy telemetry for the authority cap.
            pending.computeIfAbsent(mint) { java.util.concurrent.ConcurrentHashMap() }[laneKey] = x7389
            val now8144 = System.currentTimeMillis()
            pendingStampAt8144[mint] = now8144
            boundPending8144(now8144)
            requestSave8144()
        } catch (_: Throwable) {}
    }

    // ── V5.0.8144 — memory: one coalesced save, and a cap on observations no position ever bound ──
    // Every FDG stamp launched a full export (three modes, every pending observation, re-parsed per mode) and a
    // whole-file SharedPreferences rewrite on the side-effect pool; a busy scanner queued thousands of them. The
    // pre-open observations were removed only when a position bound or released them, so every candidate the bot
    // never bought stayed resident (and persisted) forever. Saves are now coalesced (one in flight, >= 10 s apart,
    // nothing left unsaved), and past [PENDING_CAP_8144] mints the oldest observations not re-stamped for 30 min go
    // (a buy is always re-stamped by the FDG that admits it; bound positions live in pendingByPosition6681, untouched).
    private const val PENDING_CAP_8144 = 3_000
    private const val PENDING_MIN_AGE_MS_8144 = 30L * 60_000L
    private val saveCoalescer8144 = MemorySaveCoalescer8144(10_000L)
    private val pendingStampAt8144 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val pendingEvictedCount8144 = java.util.concurrent.atomic.AtomicLong(0)
    @Volatile private var lastPendingBound8144 = 0L

    private fun requestSave8144() {
        val ctx = appContext ?: return
        if (!saveCoalescer8144.claim8144()) return
        try {
            GlobalScope.launch(AppDispatchers.sideEffect) {
                kotlinx.coroutines.delay(saveCoalescer8144.delayMs8144(System.currentTimeMillis()))
                saveCoalescer8144.begin8144(System.currentTimeMillis())
                save(ctx)
            }.invokeOnCompletion { cause -> if (cause != null) saveCoalescer8144.abort8144() }
        } catch (_: Throwable) { saveCoalescer8144.abort8144() }
    }

    private fun boundPending8144(nowMs: Long) {
        val p = pending
        if (p.size <= PENDING_CAP_8144 || nowMs - lastPendingBound8144 < 30_000L) return
        lastPendingBound8144 = nowMs
        val stamps = HashMap<String, Long>(p.size * 2)
        for (m in p.keys) stamps[m] = pendingStampAt8144[m] ?: 0L
        for (m in MemoryBounds8144.oldestBeyondCap8144(stamps, MemoryBounds8144.trimTarget8144(PENDING_CAP_8144), PENDING_MIN_AGE_MS_8144, nowMs)) {
            if (p.remove(m) != null) pendingEvictedCount8144.incrementAndGet()
        }
        pendingStampAt8144.keys.removeIf { k -> models7835.values.none { it.pending.containsKey(k) } }
    }

    /** V5.0.8144 — census: pre-open observations across modes, evictions, coalesced saves. */
    fun pendingCount8144(): Int = models7835.values.sumOf { it.pending.size }
    fun pendingEvicted8144(): Long = pendingEvictedCount8144.get()
    fun saveLine8144(): String = saveCoalescer8144.statusLine8144() + " pendingEvicted=${pendingEvictedCount8144.get()}"

    private fun ownerFeatureCandidateKeys6681(ownerLane: String): List<String> {
        val owner = normalizeLane(ownerLane)
        val keys = mutableListOf(owner)
        when (owner) {
            "BLUECHIP" -> keys += "BLUE_CHIP"
            "BLUE_CHIP" -> keys += "BLUECHIP"
        }
        if (owner in setOf(
                "QUALITY", "BLUECHIP", "BLUE_CHIP", "SHITCOIN", "CYCLIC", "EXPRESS", "CORE",
                "MOONSHOT", "PROJECT_SNIPER", "DIP_HUNTER", "MANIPULATED", "TREASURY", "CASHGEN",
            )
        ) {
            // FDG still has legacy TradingModeTag stamps (notably MEME_GENERIC /
            // BLUE_CHIP) in some paths. At the canonical open boundary we may
            // use that feature vector, but the TRAINING IDENTITY is always the
            // real ExecutionBook owner lane supplied by the canonical position.
            keys += "MEME_GENERIC"
        }
        keys += "STANDARD"
        return keys.distinct()
    }

    /**
     * V5.0.6681 — freeze the exact entry observation against the canonical
     * position ID. This is called only after an executable position exists.
     */
    @Synchronized
    fun bindPosition6681(positionId: String, mint: String, ownerLane: String): Boolean {
        if (positionId.isBlank() || mint.isBlank() || ownerLane.isBlank()) return false
        pendingByPosition6681[positionId]?.let { return it.mint == mint && it.ownerLane == normalizeLane(ownerLane) }
        return try {
            val observations = pending.remove(mint)
            if (observations == null || observations.isEmpty()) {
                causalMissCount6681.incrementAndGet()
                try { PipelineHealthCollector.labelInc("UNIFIED_POLICY_POSITION_BIND_MISSING_6681") } catch (_: Throwable) {}
                false
            } else {
                val owner = normalizeLane(ownerLane)
                var selected: DoubleArray? = null
                var sourceLane = ""
                for (k in ownerFeatureCandidateKeys6681(owner)) {
                    val x = observations[k]
                    if (x != null) { selected = x.copyOf(); sourceLane = k; break }
                }
                if (selected == null) {
                    causalMissCount6681.incrementAndGet()
                    try { PipelineHealthCollector.labelInc("UNIFIED_POLICY_POSITION_BIND_AMBIGUOUS_6681") } catch (_: Throwable) {}
                    false
                } else {
                    pendingByPosition6681[positionId] = BoundEntry6681(mint, owner, selected)
                    causalBoundCount6681.incrementAndGet()
                    try {
                        ForensicLogger.lifecycle(
                            "UNIFIED_POLICY_POSITION_BOUND_6681",
                            "positionId=$positionId mint=$mint ownerLane=$owner sourceLane=$sourceLane observations=${observations.keys.sorted().joinToString(",")}",
                        )
                        PipelineHealthCollector.labelInc("UNIFIED_POLICY_POSITION_BOUND_6681")
                    } catch (_: Throwable) {}
                    requestSave8144()
                    true
                }
            }
        } catch (_: Throwable) { false }
    }

    /**
     * V5.0.6713 — deterministic recovery for a valid canonical OPEN whose
     * transient UnifiedPolicy scratchpad observation was lost before position
     * binding. Inputs come only from the immutable pre-open AATE decision.
     */
    @Synchronized
    fun bindDecisionFallback6713(
        positionId: String,
        mint: String,
        ownerLane: String,
        scoreFinal: Double,
        pWin: Double?,
        expectedPnlPct: Double?,
        rugP: Double?,
        contributorEffect01: Double,
    ): Boolean {
        if (positionId.isBlank() || mint.isBlank() || ownerLane.isBlank()) return false
        pendingByPosition6681[positionId]?.let { return it.mint == mint && it.ownerLane == normalizeLane(ownerLane) }
        return try {
            val owner = normalizeLane(ownerLane)
            val score01 = (scoreFinal / 100.0).coerceIn(0.0, 1.0)
            // Missing fields in a recovered envelope are missing evidence,
            // not zero EV / zero rug probability. Bind a neutral feature value
            // so recovery preserves causality without manufacturing a signal.
            val ev01 = expectedPnlPct?.let { (0.5 + it / 200.0).coerceIn(0.0, 1.0) } ?: 0.5
            val win01 = pWin?.coerceIn(0.0, 1.0) ?: 0.5
            val safety01 = rugP?.let { (1.0 - it).coerceIn(0.0, 1.0) } ?: 0.5
            val signals = Signals(
                mlEntryConf = score01,
                symGreenLight = safety01,
                evRatio = ev01,
                metaConviction = contributorEffect01.coerceIn(0.0, 1.0),
                fwdPWin = win01,
                candConf = score01,
            )
            pendingByPosition6681[positionId] = BoundEntry6681(mint, owner, signals.toArray())
            causalBoundCount6681.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("UNIFIED_POLICY_DECISION_FALLBACK_BOUND_6713")
                ForensicLogger.lifecycle(
                    "UNIFIED_POLICY_DECISION_FALLBACK_BOUND_6713",
                    "positionId=$positionId mint=$mint ownerLane=$owner source=SEALED_AATE_DECISION",
                )
            } catch (_: Throwable) {}
            true
        } catch (_: Throwable) { false }
    }

    private fun trainOneOutcome6681(lane: String, x: DoubleArray, pnlPct: Double) {
        val y = if (pnlPct > 0.0) 1.0 else 0.0
        // V5.0.7349b §A_600X_IS_NOT_ONE_WIN. The label is win/loss, so a +59,900%
        // runner taught this head exactly what a +1% scratch did — and its output
        // vetoes entries (policyVeto7260). Winning samples now carry a bounded
        // importance weight, 1 + ln(1 + pnl/100) (~1.7 at 2x, ~4.6 at 100x, ~6.4
        // at 600x), so the features of big winners pull harder. Losses keep 1.0.
        val sampleW7349 = if (y > 0.0 && pnlPct.isFinite())
            1.0 + kotlin.math.ln(1.0 + pnlPct.coerceIn(0.0, com.lifecyclebot.engine.StrategyTelemetry.LEARNABLE_GAIN_CEILING_PCT_7349) / 100.0)
        else 1.0

        // Exactly ONE global update per terminal canonical position.
        val pG = rawProbGlobal(x)
        val errG = (pG - y) * sampleW7349
        for (i in 0 until NF) {
            val g = errG * (x[i] - featMean[i]) + L2 * w[i]
            w[i] -= LR * g
            featMean[i] += 0.01 * (x[i] - featMean[i])
        }
        bias -= LR * errG
        trained += 1

        // Exactly ONE owner-lane update. Contributors/read-only lanes are not
        // labelled as if they executed this trade.
        val h = getOrCreateLaneHead(lane)
        val pL = rawProbLane(h, x)
        val errL = (pL - y) * sampleW7349
        for (i in 0 until NF) {
            val g = errL * (x[i] - h.featMean[i]) + L2 * h.w[i]
            h.w[i] -= LR * g
            h.featMean[i] += 0.01 * (x[i] - h.featMean[i])
        }
        h.bias -= LR * errL
        h.trained += 1
        if (h.trained == AUTHORITY_ADVISORY || h.trained == AUTHORITY_LEARNED || h.trained == AUTHORITY_AUTHORITATIVE) {
            val tierName = when (h.trained) {
                AUTHORITY_ADVISORY      -> "ADVISORY"
                AUTHORITY_LEARNED       -> "LEARNED"
                AUTHORITY_AUTHORITATIVE -> "AUTHORITATIVE"
                else                     -> "?"
            }
            try { com.lifecyclebot.engine.SentienceOrchestrator.noteRuntimeEvent(
                "AGI_BRAIN_TIER_GRADUATED",
                "lane=$lane tier=$tierName n=${h.trained} brain=entry",
                "INFO"
            ) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.SentientPersonality.injectAutonomousThought(
                "I just leveled up on $lane. Tier=$tierName at n=${h.trained}. The signals are clearer now."
            ) } catch (_: Throwable) {}
        }
        h.brierSum += (pL - y) * (pL - y)
        h.brierN += 1
        if (h.brierN > 200L) {
            h.brierSum *= (200.0 / h.brierN)
            h.brierN = 200L
        }
    }

    /**
     * V5.0.7809 — Field Manual L356. The bound owner and the finalized lane are
     * the same owner when they are the same lane under one spelling
     * (BLUE_CHIP / BLUECHIP), or when the bound owner is the definitive
     * LaneAttributionLedger6427 entry lane for this position. The 6747 ledger
     * fallback in AateDecisionEnvelope6512.onFinalized binds the LEDGER owner and
     * then settles with env.lane, so every ledger-repaired bind used to miss
     * (UNIFIED_POLICY_CAUSAL_OUTCOME_MISSING_6681) by construction. Any other
     * disagreement is still a miss: a contributor lane is never trained.
     */
    private fun laneAlias7809(lane: String): String = normalizeLane(lane).replace("BLUE_CHIP", "BLUECHIP")

    private fun boundOwnerMatches7809(positionId: String, boundOwner: String, finalizedOwner: String): Boolean {
        if (laneAlias7809(boundOwner) == laneAlias7809(finalizedOwner)) return true
        val ledger = try {
            com.lifecyclebot.engine.truth.LaneAttributionLedger6427.getEntryLane(positionId)
        } catch (_: Throwable) { null } ?: return false
        val ok = laneAlias7809(ledger) == laneAlias7809(boundOwner)
        if (ok) try { PipelineHealthCollector.labelInc("UNIFIED_POLICY_LEDGER_OWNER_OUTCOME_7809") } catch (_: Throwable) {}
        return ok
    }

    /**
     * V5.0.7809 — a close the canonical bus excluded from learning never reaches
     * recordOutcome6681, so its frozen entry stayed in pendingByPosition6681
     * forever ("pending causal outcomes"). Release it without training.
     */
    fun releasePosition7809(positionId: String) {
        if (positionId.isBlank()) return
        try {
            if (pendingByPosition6681.remove(positionId) != null) {
                PipelineHealthCollector.labelInc("UNIFIED_POLICY_POSITION_RELEASED_UNTRAINABLE_7809")
                requestSave8144()
            }
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.6681 canonical training path. The position-bound entry snapshot must
     * match the finalized mint and owner lane; otherwise we SKIP rather than
     * poison the model with a guessed attribution.
     */
    fun recordOutcome6681(positionId: String, mint: String, ownerLane: String, pnlPct: Double): Boolean {
        return updateWithReceipt9288(positionId,mint,ownerLane,pnlPct) { receipt ->
            com.lifecyclebot.engine.truth.CoinPolicyReceipt9288.file(positionId,mint,LearningEnvironment7835.mode(),pnlPct,receipt)
        }
    }

    internal data class Update9288(val status: String, val owner: String, val before: Double? = null,
        val after: Double? = null, val features: DoubleArray? = null, val beforeHead: String = "", val afterHead: String = "")

    internal fun updateWithReceipt9288(positionId: String, mint: String, ownerLane: String, pnlPct: Double,
                                      record: (Update9288) -> Unit): Boolean {
        if (positionId.isBlank() || mint.isBlank() || ownerLane.isBlank() || !pnlPct.isFinite()) return false
        // Evidence I/O must never alter the outcome acknowledgement or cause training to be retried.
        fun report(update: Update9288) { try { record(update) } catch (_: Exception) { PipelineHealthCollector.labelInc("POLICY_RECEIPT_WRITE_FAILED_9288") } }
        return try {
            val bound = pendingByPosition6681.remove(positionId)
            // Discard any observations accumulated while this mint was already
            // open. They were not entry causes and must not leak into re-entry.
            pending.remove(mint)
            val finalizedOwner7809 = normalizeLane(ownerLane)
            val ownerMatch7809 = bound != null && bound.mint == mint &&
                boundOwnerMatches7809(positionId, bound.ownerLane, finalizedOwner7809)
            // V5.0.7809 — on a match, train the owner the entry was bound to.
            val owner = if (ownerMatch7809 && bound != null) bound.ownerLane else finalizedOwner7809
            if (!ownerMatch7809 || bound == null) {
                causalMissCount6681.incrementAndGet()
                try {
                    ForensicLogger.lifecycle(
                        "UNIFIED_POLICY_CAUSAL_OUTCOME_MISSING_6681",
                        "positionId=$positionId mint=$mint ownerLane=$owner boundMint=${bound?.mint ?: "none"} boundLane=${bound?.ownerLane ?: "none"}",
                    )
                    PipelineHealthCollector.labelInc("UNIFIED_POLICY_CAUSAL_OUTCOME_MISSING_6681")
                } catch (_: Throwable) {}
                report(Update9288(if (bound == null) "NO_BOUND_ENTRY_AT_DELIVERY" else "OWNER_OR_MINT_MISMATCH",owner))
                // V5.0.6717 §CAUSAL_LOOP_UNSEVERANCE.
                //
                // Prior behaviour returned false here, which cascaded up through
                // AateDecisionEnvelope6512.onFinalized (early return at
                // "memeOwner6713 && !policyAck6713"), so CausalFeedbackAuthority
                // 6715.markLearned was NEVER invoked, and the causal admission
                // gate kept the position stuck in pendingLearning FOREVER,
                // blocking every future admit for that lane/band with
                // TERMINAL_FEEDBACK_NOT_LEARNED_6715. That was the trade-one
                // freeze — 1 trade per lane per session → 8% winrate.
                //
                // Missing binding is NOT the same as failed ACK: it just means
                // there is no training sample for THIS canonical position. The
                // causalMissCount6681 counter above already measures that. Return
                // true so the terminal ACK flows through and the causal loop
                // stays alive; downstream learners (LanePolicy / RetrainingDecay
                // / ExplorationBudget / AutonomousMetaPolicy / Strategy
                // HypothesisEngine) still learn from the outcome via mint/lane
                // paths that do not require this per-position observation.
                true
            } else {
                val update = synchronized(trainingLock6681) {
                    val priorHead = laneHeads[owner]?.takeIf { it.trained >= 8L }
                    val before = priorHead?.let { rawProbLane(it,bound.features) } ?: rawProbGlobal(bound.features)
                    trainOneOutcome6681(owner, bound.features, pnlPct)
                    val nextHead = laneHeads[owner]?.takeIf { it.trained >= 8L }
                    val after = nextHead?.let { rawProbLane(it,bound.features) } ?: rawProbGlobal(bound.features)
                    Update9288("APPLIED",owner,before,after,bound.features,
                        if (priorHead == null) "GLOBAL" else "OWNER", if (nextHead == null) "GLOBAL" else "OWNER")
                }
                report(update)
                causalOutcomeCount6681.incrementAndGet()
                try {
                    ForensicLogger.lifecycle(
                        "UNIFIED_POLICY_CAUSAL_OUTCOME_6681",
                        "positionId=$positionId mint=$mint ownerLane=$owner pnlPct=$pnlPct globalTrained=$trained laneTrained=${laneOwnHeadTrainedCount6605(owner)}",
                    )
                    PipelineHealthCollector.labelInc("UNIFIED_POLICY_CAUSAL_OUTCOME_6681")
                } catch (_: Throwable) {}
                requestSave8144()
                true
            }
        } catch (_: Throwable) { false }
    }

    /**
     * Compatibility path for any old caller/test. It is intentionally strict:
     * if more than one lane observation exists, no guessed multi-lane training
     * occurs. Production finality uses recordOutcome6681(positionId,...).
     */
    fun recordOutcome(mint: String, pnlPct: Double) {
        // Mint-only callbacks cannot identify the entry or the whole-position result.
        legacyAmbiguousDropCount6681.incrementAndGet()
    }

    fun attachContext(context: Context) { try { appContext = context.applicationContext; load(context) } catch (_: Throwable) {} }

    private fun resetModelState6681() {
        synchronized(trainingLock6681) {
            for (i in 0 until NF) { w[i] = 0.0; featMean[i] = 0.5 }
            bias = 0.0
            trained = 0L
            laneHeads.clear()
        }
        pending.clear()
        pendingByPosition6681.clear()
    }

    /**
     * V5.0.7535 — full user learning reset. UnifiedPolicy persists in its own
     * SharedPreferences file, outside LearningPersistence's kv table; reset both
     * volatile authority and standalone persistence so old weights cannot keep
     * steering a supposedly fresh session.
     */
    fun resetAllLearning7535() {
        models7835.clear()
        resetModelState6681()
        synchronized(degenLock7389) {
            for (i in 0 until NF) {
                obsMean7389[i] = 0.5
                obsVar7389[i] = 0.0
                for (j in 0 until NF) obsDupDiff7389[i][j] = 0.0
            }
            obsCount7389 = 0L
            degenerateCount7389 = NF
        }
        advisoryUsageCount.set(0L)
        authoritativeOverrideCount.set(0L)
        calibrationDemoteCount.set(0L)
        causalBoundCount6681.set(0L)
        causalOutcomeCount6681.set(0L)
        causalMissCount6681.set(0L)
        legacyAmbiguousDropCount6681.set(0L)
        try { appContext?.getSharedPreferences("unified_policy_head", Context.MODE_PRIVATE)?.edit()?.clear()?.commit() } catch (_: Throwable) {}
        try {
            PipelineHealthCollector.labelInc("UNIFIED_POLICY_HEAD_RESET_7535")
            ForensicLogger.lifecycle("UNIFIED_POLICY_HEAD_RESET_7535", "trained=0 lanes=0 pending=0 authority=BOOTSTRAP")
        } catch (_: Throwable) {}
    }

    fun exportState(): String = JSONObject().apply {
        put("environmentSchema", 7835)
        for (mode in listOf("PAPER", "LIVE", "SHADOW")) {
            put(mode, LearningEnvironment7835.withMode(mode) { JSONObject(exportCurrent7835()) })
        }
    }.toString()

    fun importState(json: String) {
        if (json.isBlank()) return
        val root = try { JSONObject(json) } catch (_: Throwable) { return }
        // Pre-7835 weights have no reliable environment attribution.
        if (root.optInt("environmentSchema") != 7835) { models7835.clear(); return }
        for (mode in listOf("PAPER", "LIVE", "SHADOW")) {
            root.optJSONObject(mode)?.let { value ->
                LearningEnvironment7835.withMode(mode) { importCurrent7835(value.toString()) }
            }
        }
    }

    private fun exportCurrent7835(): String = try {
        JSONObject().apply {
            put("modelVersion", MODEL_VERSION_V6681)
            put("trained", trained); put("bias", bias)
            put("w", JSONArray().also { for (v in w) it.put(v) })
            put("fm", JSONArray().also { for (v in featMean) it.put(v) })
            put("lanes", JSONObject().also { ls ->
                for ((lane, h) in laneHeads) {
                    ls.put(lane, JSONObject().apply {
                        put("trained", h.trained); put("bias", h.bias)
                        put("w", JSONArray().also { for (v in h.w) it.put(v) })
                        put("fm", JSONArray().also { for (v in h.featMean) it.put(v) })
                        put("brierSum", h.brierSum); put("brierN", h.brierN)
                    })
                }
            })
            put("pending", JSONObject().also { po ->
                for ((mint, byLane) in pending) po.put(mint, JSONObject().also { lo ->
                    for ((lane, features) in byLane) lo.put(lane, JSONArray().also { a -> features.forEach(a::put) })
                })
            })
            put("boundPositions6681", JSONObject().also { bo ->
                for ((positionId, b) in pendingByPosition6681) {
                    bo.put(positionId, JSONObject().apply {
                        put("mint", b.mint)
                        put("ownerLane", b.ownerLane)
                        put("features", JSONArray().also { a -> b.features.forEach(a::put) })
                    })
                }
            })
        }.toString()
    } catch (_: Throwable) { "{}" }

    private fun importCurrent7835(json: String) {
        try {
            if (json.isBlank() || json == "{}") return
            val o = JSONObject(json)
            val savedVersion = o.optInt("modelVersion", 0)
            if (savedVersion < MODEL_VERSION_V6681) {
                resetModelState6681()
                try {
                    ForensicLogger.lifecycle(
                        "UNIFIED_POLICY_HEAD_CAUSAL_STATE_RESET_6681",
                        "savedModelVersion=$savedVersion currentModelVersion=$MODEL_VERSION_V6681 reason=multi_lane_outcome_contamination",
                    )
                    PipelineHealthCollector.labelInc("UNIFIED_POLICY_HEAD_CAUSAL_STATE_RESET_6681")
                } catch (_: Throwable) {}
                return
            }
            trained = o.optLong("trained", 0L); bias = o.optDouble("bias", 0.0)
            o.optJSONArray("w")?.let { for (i in 0 until minOf(NF, it.length())) w[i] = it.optDouble(i, 0.0) }
            o.optJSONArray("fm")?.let { for (i in 0 until minOf(NF, it.length())) featMean[i] = it.optDouble(i, 0.5) }
            laneHeads.clear()
            o.optJSONObject("lanes")?.let { lanes ->
                val keys = lanes.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val lo = lanes.optJSONObject(key) ?: continue
                    val h = LaneHead()
                    h.trained = lo.optLong("trained", 0L); h.bias = lo.optDouble("bias", 0.0)
                    lo.optJSONArray("w")?.let { for (i in 0 until minOf(NF, it.length())) h.w[i] = it.optDouble(i, 0.0) }
                    lo.optJSONArray("fm")?.let { for (i in 0 until minOf(NF, it.length())) h.featMean[i] = it.optDouble(i, 0.5) }
                    h.brierSum = lo.optDouble("brierSum", 0.0); h.brierN = lo.optLong("brierN", 0L)
                    laneHeads[key] = h
                }
            }
            pending.clear()
            o.optJSONObject("pending")?.let { po ->
                val mints = po.keys()
                while (mints.hasNext()) {
                    val mint = mints.next()
                    val lo = po.optJSONObject(mint) ?: continue
                    val byLane = java.util.concurrent.ConcurrentHashMap<String, DoubleArray>()
                    val lanesPending = lo.keys()
                    while (lanesPending.hasNext()) {
                        val lane = lanesPending.next()
                        val a = lo.optJSONArray(lane) ?: continue
                        byLane[lane] = DoubleArray(a.length()) { i -> a.optDouble(i, 0.0) }
                    }
                    if (byLane.isNotEmpty()) pending[mint] = byLane
                }
            }
            pendingByPosition6681.clear()
            o.optJSONObject("boundPositions6681")?.let { bo ->
                val ids = bo.keys()
                while (ids.hasNext()) {
                    val positionId = ids.next()
                    val b = bo.optJSONObject(positionId) ?: continue
                    val mint = b.optString("mint", "")
                    val ownerLane = normalizeLane(b.optString("ownerLane", ""))
                    val a = b.optJSONArray("features") ?: continue
                    if (mint.isBlank() || ownerLane.isBlank() || a.length() != NF) continue
                    pendingByPosition6681[positionId] = BoundEntry6681(
                        mint, ownerLane, DoubleArray(NF) { i -> a.optDouble(i, 0.0) }
                    )
                }
            }
        } catch (_: Throwable) {}
    }

    private fun save(context: Context) { try { context.getSharedPreferences("unified_policy_head", Context.MODE_PRIVATE).edit().putString("state", exportState()).apply() } catch (_: Throwable) {} }
    private fun load(context: Context) {
        try { val s = context.getSharedPreferences("unified_policy_head", Context.MODE_PRIVATE).getString("state", null); if (!s.isNullOrBlank()) importState(s) } catch (_: Throwable) {}
    }

    fun formatForPipelineDump(): String {
        return try {
            if (trained < 1 && laneHeads.isEmpty() && pendingByPosition6681.isEmpty()) return ""
            val names = listOf("mlConf","symGreen","evRatio","metaConv","fwdPWin","candConf")
            val sb = StringBuilder("\n===== Unified Policy Head (V5.9.1262, multi-head AGI V5.0.6681) — position-bound owner learning =====\n")
            sb.append("  provenance9866=FROZEN_LEGACY_UNVERIFIED challenger=SEPARATE_NO_SERVING_AUTHORITY\n")
            sb.append("  global: trained=$trained  bias=${"%+.2f".format(bias)}  authority=${globalAuthority().name}\n  ")
            for (i in 0 until NF) sb.append("${names[i]}=${"%+.2f".format(w[i])}  ")
            sb.append("\n")
            sb.append("  authority hits: advisoryUsage=${advisoryUsageCount.get()}  authoritativeOverrides=${authoritativeOverrideCount.get()}  calibrationDemotes=${calibrationDemoteCount.get()}\n")
            sb.append("  causal6681: bound=${causalBoundCount6681.get()} outcomes=${causalOutcomeCount6681.get()} misses=${causalMissCount6681.get()} pendingPositions=${pendingByPosition6681.size} legacyAmbiguousDrops=${legacyAmbiguousDropCount6681.get()}\n")
            if (laneHeads.isNotEmpty()) {
                sb.append("  per-lane heads:\n")
                laneHeads.entries.sortedByDescending { it.value.trained }.forEach { (lane, h) ->
                    val brier = if (h.brierN > 0L) h.brierSum / h.brierN else 0.25
                    val brierTag = when {
                        h.brierN < 20L          -> "(warming)"
                        brier <= BRIER_HEALTHY_MAX -> "(calibrated)"
                        brier <= BRIER_DRIFTING_MAX -> "(monitoring)"
                        else                     -> "(drifting → demoted)"
                    }
                    sb.append("    $lane  n=${h.trained}  auth=${currentAuthority(lane).name}  bias=${"%+.2f".format(h.bias)}  brier=${"%.3f".format(brier)} $brierTag\n")
                }
            }
            sb.toString()
        } catch (_: Throwable) { "" }
    }
}
