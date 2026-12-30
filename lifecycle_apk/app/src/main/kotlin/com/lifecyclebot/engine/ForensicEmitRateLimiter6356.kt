package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.6356 — FORENSIC EMIT RATE LIMITER.
 *
 * OPERATOR SYMPTOM
 *   The V5.0.6308-era emergency report showed ENTRY_PROBABILITY_RAPID_PIVOT_SHAPED_4572
 *   / ENTRY_PROBABILITY_SIZE_SHAPE_5999 / ENTRY_PROBABILITY_RAW_REALITY_CLAMP_6000
 *   firing 30-50 times per single ms tick. Each call writes a
 *   ForensicLogger.lifecycle row to disk, so the events bombing at
 *   30/ms is a direct ANR source (max frame gap 46723ms in the same
 *   report; loop cycles blew up to 123435ms max).
 *
 * FIX PHILOSOPHY
 *   The three labels above fire per LANE_EVAL, which runs thousands of
 *   times per session (V5.0.6308 report: 5711 lane evals in 3432s
 *   uptime). Same message repeated per eval carries no new information
 *   — we already have the label counter for per-eval frequency data.
 *   The ForensicLogger row's value is showing the current shape state
 *   AT INTERVALS, not on every eval.
 *
 *   [shouldEmit] returns true if we haven't emitted for the (label, key)
 *   pair inside the last [cooldownMs] and false otherwise. Callers keep
 *   the PipelineHealthCollector.labelInc call (cheap in-memory) and
 *   wrap only the ForensicLogger.lifecycle call in the shouldEmit gate.
 *
 * DEFAULT COOLDOWN
 *   30 seconds. Matches operator's cadence for reading pipeline dumps
 *   — anything more frequent is disk churn without information gain.
 *
 * V5.0.9582 — THE STAMPS LEAVE WHEN THEY CAN NO LONGER SUPPRESS ANYTHING
 *   The stamp map was only ever written. Callers key it by mint (BASIS_BREAK_8019,
 *   PROFIT_EXIT_TRUTH_8163, STAGE_SOFT_MISMATCH_4162 and others), so it kept one
 *   entry for every (label, coin) the run ever logged: the phone's heap maps name
 *   it at 3.0 MB 85 minutes into a run and 4.9 MB at 174 minutes, in no memory
 *   count and reached by no trim. A stamp older than the longest cooldown any
 *   caller has asked for cannot suppress a call, so [bound9582] drops it; a burst
 *   of fresh keys is held to [MAX_KEYS_9582], oldest first. What a caller sees
 *   inside its cooldown is unchanged.
 */
object ForensicEmitRateLimiter6356 {

    private const val DEFAULT_COOLDOWN_MS: Long = 30_000L

    /** V5.0.9582 — most (label, scope) stamps kept at once; past it the oldest leave first. */
    internal const val MAX_KEYS_9582 = 4_096

    /** V5.0.9582 — how often a write sweeps the stamps that can no longer suppress a call. */
    private const val SWEEP_EVERY_MS_9582: Long = 30_000L

    /** "LABEL|scope" -> the wall clock of its last emit. */
    private val lastEmitAtMs = ConcurrentHashMap<String, Long>()

    /** V5.0.9582 — the longest cooldown any caller has passed: a stamp older than this suppresses nothing. */
    @Volatile private var longestCooldownMs9582: Long = DEFAULT_COOLDOWN_MS
    @Volatile private var lastSweepMs9582: Long = 0L

    /**
     * Returns true if the caller should emit, and stamps the emission time. The key is
     * "LABEL|scope"; scope is normally the lane / mint / bucket so a hot lane doesn't starve
     * out cool lanes. Two threads racing on one key may both emit (an extra row on a rare race
     * costs less than a compare-and-set loop). Never throws: it fails open, so an observability
     * rate limiter cannot break the caller's hot path.
     */
    fun shouldEmit(label: String, scope: String = "", cooldownMs: Long = DEFAULT_COOLDOWN_MS): Boolean =
        shouldEmitAt9582(label, scope, cooldownMs, System.currentTimeMillis())

    /** [shouldEmit] at a given clock (the clock is a parameter so the bound can be tested without sleeping). */
    internal fun shouldEmitAt9582(label: String, scope: String, cooldownMs: Long, nowMs: Long): Boolean {
        return try {
            val key = "$label|$scope"
            val prev = lastEmitAtMs[key]
            if (prev != null && nowMs - prev < cooldownMs) {
                try { PipelineHealthCollector.labelInc("FORENSIC_EMIT_SUPPRESSED_6356") } catch (_: Throwable) {}
                return false
            }
            lastEmitAtMs[key] = nowMs
            if (cooldownMs > longestCooldownMs9582) longestCooldownMs9582 = cooldownMs
            if (lastEmitAtMs.size > MAX_KEYS_9582 || nowMs - lastSweepMs9582 >= SWEEP_EVERY_MS_9582) bound9582(nowMs)
            true
        } catch (_: Throwable) { true }
    }

    /**
     * V5.0.9582 — drop every stamp older than the longest cooldown any caller has asked for (it can suppress
     * no call), then hold the map to [MAX_KEYS_9582] with the oldest leaving first. Returns the stamps removed.
     * Called from the write path and from the memory guard's trim.
     */
    fun bound9582(nowMs: Long = System.currentTimeMillis()): Int {
        val before = lastEmitAtMs.size
        val keepMs = longestCooldownMs9582
        try { lastEmitAtMs.entries.removeIf { nowMs - it.value >= keepMs } } catch (_: Throwable) {}
        try {
            com.lifecyclebot.engine.truth.MemoryBounds8289.capByAge8289(lastEmitAtMs, MAX_KEYS_9582, keepMs, nowMs) { it }
        } catch (_: Throwable) {}
        lastSweepMs9582 = nowMs
        return (before - lastEmitAtMs.size).coerceAtLeast(0)
    }

    /** V5.0.9582 — stamps held now (the memory count reads this). */
    fun count9582(): Int = lastEmitAtMs.size

    /** Test-only reset. */
    internal fun resetForTest() {
        lastEmitAtMs.clear()
        longestCooldownMs9582 = DEFAULT_COOLDOWN_MS
        lastSweepMs9582 = 0L
    }
}
