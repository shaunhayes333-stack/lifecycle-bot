package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9414 §HOW_MANY_PASSES_SEE_NOTHING_NEW — owner, 11 Dec 05:09 ("work thru every item"; Base44 P0-1: "the app is frozen in
 * garbage collection about 75 % of the time"). 04:08 report (5.0.9402, 33 min): 8,017 per-coin passes at about 3.6 MB each,
 * roughly a third of all allocation; 05:08 (5.0.9405, 10 min): 643 metered passes, LANE_ELECTION_9361 2,554 KB + TAIL 2,050 KB
 * a pass. Repair 8 of the memory study ("skip passes whose complete inputs did not change") had no number: nobody counted how
 * many passes read exactly what the coin's previous completed pass read. Measurement only: every pass's inputs are folded
 * into one fingerprint — the coin's evidence revision (FeatureRevision8283: every print, chain answer, safety and holder
 * landing advances it), its history size, its price (10 bp buckets), liquidity, cap, V3 score, open position, and a 30 s
 * clock bucket (so a time-driven boundary is never counted as "nothing new") — and compared with the coin's previous
 * completed pass; when it matches, whether the pass then ended at the SAME gate is counted too. The next report says how
 * many passes (and which origin) a decision-identical skip would save, and whether their outcomes were in fact identical.
 */
object PassInputs9414 {
    internal const val CLOCK_BUCKET_MS_9414 = 30_000L
    private const val CAP_9414 = 6_000

    private class Last(val fp: Long, val gate: String)
    private val last = ConcurrentHashMap<String, Last>()
    private val passes = AtomicLong(0L)
    private val same = ConcurrentHashMap<String, AtomicLong>()
    private val sameGate = ConcurrentHashMap<String, AtomicLong>()

    /**
     * Keep the diagnostic origin bounded while separating the clock fallback under test from every
     * other fast-lane wake. Raw origins can contain per-fire suffixes, so using them as map keys
     * would turn measurement into an unbounded heap owner.
     */
    internal fun origin9640(fastLane: Boolean, origin: String?): String = when {
        !fastLane -> origin ?: "SUPERVISOR"
        origin == "HEARD_NUDGE_9079" -> "FAST_LANE_HEARD_NUDGE_9079"
        else -> "FAST_LANE_OTHER"
    }

    /** Pure: the inputs a pass reads, folded into one number (same algorithm as a list hash, widened). */
    internal fun fold9414(revision: Long, historySize: Int, price: Double, liquidityUsd: Double, mcapUsd: Double,
                          v3Score: Any?, open: Boolean, nowMs: Long): Long {
        var h = 1L
        h = 31L * h + revision
        h = 31L * h + historySize
        h = 31L * h + (if (price > 0.0 && price.isFinite()) (kotlin.math.ln(price) * 1_000.0).toLong() else 0L)
        h = 31L * h + (if (liquidityUsd.isFinite()) liquidityUsd.toLong() else -1L)
        h = 31L * h + (if (mcapUsd.isFinite()) mcapUsd.toLong() else -1L)
        h = 31L * h + v3Score.hashCode()
        h = 31L * h + (if (open) 1L else 0L)
        h = 31L * h + nowMs / CLOCK_BUCKET_MS_9414
        return h
    }

    fun fingerprint9414(ts: TokenState?, nowMs: Long): Long? {
        if (ts == null) return null
        return try {
            fold9414(com.lifecyclebot.engine.truth.FeatureRevision8283.revision8283(ts.mint), ts.history.size, ts.lastPrice,
                ts.lastLiquidityUsd, ts.lastMcap, ts.lastV3Score, ts.position.isOpen, nowMs)
        } catch (_: Throwable) { null }
    }

    private val skippedUnchanged9651 = AtomicLong(0L)
    private val NON_SKIPPABLE_ORIGINS_9651 = setOf(
        "LAUNCH_RULE_8949", "BASE_BREAKOUT_8995", "LAUNCH_AGE_9073", "COPY_SIGNAL", "ZONE_CROSS_10K_9628",
        "ENTRY_HYDRATION_LANDED_9641", "PROOF_LANDED_9409",
    )

    /**
     * V5.0.9672 — restored to measurement-only (reverts 5.0.9651 skip authority).
     * A 30 s evidence-hash bucket cannot prove execution readiness (wallet, balance, liquidity proof,
     * cooldown or slot availability) is unchanged, so PassInputs9414 must never veto a decision pass.
     */
    fun shouldSkipUnchanged9651(mint: String, fp: Long?, origin: String, isOpen: Boolean): Boolean = false

    /**
     * V5.0.9728 §THE_SECOND_LOOK_NEEDS_SOMETHING_NEW — a fast-lane event is followed 1.5 s later by an automatic second full pass.
     * True when the pass it follows read exactly these inputs and stopped at a named gate before the lanes: 5.0.9727 (24 Dec)
     * counted 326 such repeats and 326 of them ended at the same gate. A pass that reached the lanes is always followed (its
     * wallet, slot and cooldown can have changed without the coin changing: 9672), and every event with news still runs.
     */
    fun nothingNew9728(mint: String, fp: Long?): Boolean {
        val prev = last[mint] ?: return false
        return (fp != null && prev.fp == fp && prev.gate != "LANES" && prev.gate != "RETURNED_BEFORE_LANES" && prev.gate.isNotBlank()).also { if (it) repeatsNotRun9728.incrementAndGet() }
    }
    private val repeatsNotRun9728 = AtomicLong(0L)

    /**
     * V5.0.9730 §ONE_ANSWER_STANDS_UNTIL_THE_FACTS_MOVE — owner, 25 Dec: "theres too much being reread constantly that has no use
     * or benefit". The regular sweep re-ran the whole check of a coin whose facts had not moved: 2,458 such repeats in the last
     * four reports, 2,449 of them stopped at the very same gate (5.0.9729: 895 of 895). True when this coin's last pass read
     * exactly these inputs less than 30 s ago and stopped at a named gate before the lanes. Any print, chain answer, safety or
     * holder answer, price step, pool or cap change, or the 30 s clock step makes the inputs new and the coin is read again at
     * once. A pass that reached the lanes (where the wallet, a slot or a cooldown decides: 9672), a held coin and every event's
     * own pass are never skipped.
     */
    fun sweepRepeats9730(mint: String, fp: Long?, held: Boolean): Boolean {
        if (held || fp == null) return false
        val prev = last[mint] ?: return false
        return (prev.fp == fp && prev.gate != "LANES" && prev.gate != "RETURNED_BEFORE_LANES" && prev.gate.isNotBlank()).also { if (it) sweepsNotRepeated9730.incrementAndGet() }
    }
    private val sweepsNotRepeated9730 = AtomicLong(0L)

    /**
     * V5.0.9972 §A_WAKE_WITH_NOTHING_NEW_IS_NOT_A_PASS — owner 1 Jan on 5.0.9969 ("much improvement"; the memory work goes on):
     * the fast lane ran 10,834 times at about 280 KB a run in 26 minutes; 950 of its passes read exactly the inputs the coin's
     * previous pass read, and 949 of those stopped at the very same gate (passInputs9414). A plain wake of a coin (no event of
     * its own: no fire, hand-off, offer, review, crossing, chart turn, wallet review, replay or copy signal) whose inputs have
     * not moved since its last pass stopped at a named gate before the lanes is not started, the same test the sweep (9730)
     * and the second look (9728) already pass. A coin that reached the lanes, a held coin, a new print or chain answer (its
     * evidence revision), a price, pool or cap step and the 30 s clock all read it again at once.
     */
    fun firstLookRepeats9972(mint: String, fp: Long?, held: Boolean, origin: String): Boolean {
        if (held || fp == null || origin in NON_SKIPPABLE_ORIGINS_9651 || origin in LANDED_ORIGINS_9972) return false
        val prev = last[mint] ?: return false
        return (prev.fp == fp && prev.gate != "LANES" && prev.gate != "RETURNED_BEFORE_LANES" && prev.gate.isNotBlank()).also { if (it) firstLooksNotRun9972.incrementAndGet() }
    }
    private val firstLooksNotRun9972 = AtomicLong(0L)
    /** Wakes that carry an answer of their own (a landed read whose arrival may not move the inputs above): always run. */
    private val LANDED_ORIGINS_9972 = setOf("COPY_SIGNAL", "EVIDENCE_WAIT_8948", "STAGE_READ_8950", "CHAIN_ANSWER_8957", "WALLET_RECOVERED")

    /** A pass of [mint] from [origin] that read [fp] ended at [gate] (null gate = it reached the lanes without a named stop). */
    fun completed9414(mint: String, origin: String, fp: Long?, gate: String?) {
        if (fp == null || mint.isBlank()) return
        passes.incrementAndGet()
        val g = gate ?: "LANES"
        val prev = last[mint]
        if (prev != null && prev.fp == fp) {
            same.getOrPut(origin) { AtomicLong() }.incrementAndGet()
            if (prev.gate == g) sameGate.getOrPut(origin) { AtomicLong() }.incrementAndGet()
        }
        if (last.size > CAP_9414 && !last.containsKey(mint)) last.clear()
        last[mint] = Last(fp, g)
    }

    fun line9414(): String = "passInputs9414{passes=${passes.get()} skippedUnchanged9651=${skippedUnchanged9651.get()} secondLooksNotRun9728=${repeatsNotRun9728.get()} sweepsNotRepeated9730=${sweepsNotRepeated9730.get()} firstLooksNotRun9972=${firstLooksNotRun9972.get()} sameInputsAsPrevious{" +
        same.entries.sortedByDescending { it.value.get() }.joinToString(" ") { "${it.key}=${it.value.get()}" } + "} ofThoseSameGate{" +
        sameGate.entries.sortedByDescending { it.value.get() }.joinToString(" ") { "${it.key}=${it.value.get()}" } +
        "} rule=a sweep or automatic second look is not repeated on facts a named gate has just answered; a pass that reached the lanes, a held coin and every event always run (9672, 9728, 9730)}"
}
