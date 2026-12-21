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
     * V5.0.9651 — returns true only when a non-open, non-urgent pass carries the exact same evidence
     * fingerprint (revision, history size, price bucket, liquidity, mcap, V3 score, open flag, and
     * 30 s clock bucket) as the mint's previous completed pass. Any evidence change, new clock bucket,
     * open position, or armed fire always runs.
     */
    fun shouldSkipUnchanged9651(mint: String, fp: Long?, origin: String, isOpen: Boolean): Boolean {
        if (isOpen || fp == null || mint.isBlank()) return false
        if (origin in NON_SKIPPABLE_ORIGINS_9651) return false
        val prev = last[mint] ?: return false
        if (prev.fp != fp) return false
        skippedUnchanged9651.incrementAndGet()
        return true
    }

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

    fun line9414(): String = "passInputs9414{passes=${passes.get()} skippedUnchanged9651=${skippedUnchanged9651.get()} sameInputsAsPrevious{" +
        same.entries.sortedByDescending { it.value.get() }.joinToString(" ") { "${it.key}=${it.value.get()}" } + "} ofThoseSameGate{" +
        sameGate.entries.sortedByDescending { it.value.get() }.joinToString(" ") { "${it.key}=${it.value.get()}" } +
        "} rule=a pass whose evidence revision, history, price, liquidity, cap, V3, position and 30 s clock all match the coin's previous pass; non-urgent unchanged flat passes skip (9651)}"
}
