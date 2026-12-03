package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9231 §EVERY_STRONG_COIN_SAYS_WHERE_IT_STOPPED — owner, 4 Dec 00:58: "nope gone backwards again … surely you can back
 * test changes statistically against the compiled datasets before building them". Backtest of the 00:58 exports: admitted
 * coins the per-token rank calls STRONG under $100k paid +18.4 / +29.6 / +27.3 % (1, 2, 3 Dec, 15-min managed net, first
 * decision per coin), yet the 00:55 report shows 36 STRONG admissions and 0 final-gate allows. The read-only code trace named
 * the checks that can still stop such a coin (the micro-cap holder gate after the STRONG mark, the final gate's fresh
 * re-assessment, entry-timing and stage waits, sizing, the authorizer, the executor's terminals) but which one fired per
 * coin was not in the report. This records it: measurement only, nothing here changes a decision.
 *
 * A trail opens when a LIVE admission carries the STRONG mark on a coin under $100k; each later stage the coin reaches
 * (the chain's own terminal, every final-gate verdict, the authorizer, the buy's phases) is appended with its reason and
 * the seconds since the STRONG mark. The report lists the newest trails and counts where each one last stood.
 */
object StrongTrail9231 {
    private const val MAX_TRAILS = 400
    private const val MAX_STEPS = 14
    private const val OPEN_MS = 10L * 60_000L
    private const val CAP_USD_9231 = 100_000.0

    private class Trail(val mint: String, val lane: String, val mcapUsd: Double, val atMs: Long) {
        val steps = ArrayList<String>(MAX_STEPS)
        @Volatile var last = "STRONG"
        @Volatile var bought = false
    }

    private val trails = ConcurrentHashMap<String, Trail>()
    private val opened = AtomicLong()
    private val lastStage = ConcurrentHashMap<String, AtomicLong>()

    /** Pure: does an admission [trace] / [reason] carry the per-token STRONG mark? */
    internal fun strong9231(trace: String, reason: String): Boolean =
        reason == PerTokenRank9144.ADMIT_STRONG_9144 || trace.contains(PerTokenRank9144.TRACE_9144 + " verdict=STRONG")

    /** Pure: the short stage name a reason is counted under. */
    internal fun stage9231(kind: String, reason: String): String =
        "$kind:" + reason.removePrefix("CANDIDATE_ADMISSION_8136_").substringBefore(':').substringBefore('|').take(40)

    /** CandidateAdmission8136 (end of the LIVE chain, not shadow): the chain's final word on [mint]. */
    fun onAdmission9231(mint: String, lane: String, mcapUsd: Double, live: Boolean, terminal: String, reason: String, trace: String, nowMs: Long) {
        if (!live || mint.isBlank()) return
        try {
            val old = trails[mint]
            val t: Trail = if (old != null && nowMs - old.atMs <= OPEN_MS) old else {
                if (!strong9231(trace, reason) || !(mcapUsd > 0.0 && mcapUsd < CAP_USD_9231)) {
                    if (old != null) trails.remove(mint, old)
                    return
                }
                if (trails.size >= MAX_TRAILS) trails.entries.minByOrNull { it.value.atMs }?.let { trails.remove(it.key) }
                Trail(mint, lane, mcapUsd, nowMs).also { trails[mint] = it; opened.incrementAndGet() }
            }
            step(t, if (terminal == "ADMIT") "ADMIT:${reason.take(40)}" else stage9231(terminal, reason), nowMs)
        } catch (_: Throwable) {}
    }

    /** FinalDecisionGate.rememberFdgVerdict: the final gate's verdict on a coin with an open trail. */
    fun onFdg9231(mint: String, allow: Boolean, reason: String?, nowMs: Long = System.currentTimeMillis()) {
        val t = trails[mint] ?: return
        step(t, if (allow) "FDG_ALLOW" else stage9231("FDG", reason ?: "-"), nowMs)
    }

    /** TradeAuthorizer.authorize: the authorizer's answer. */
    fun onAuth9231(mint: String, ok: Boolean, reason: String, nowMs: Long = System.currentTimeMillis()) {
        val t = trails[mint] ?: return
        step(t, if (ok) "AUTH_OK" else stage9231("AUTH", reason), nowMs)
    }

    /** LiveTradeLogStore.log: a LIVE buy phase on a coin with an open trail (quote, build, send, confirm, failure). */
    fun onBuyPhase9231(mint: String, phase: String, message: String, nowMs: Long = System.currentTimeMillis()) {
        val t = trails[mint] ?: return
        when (phase) {
            "BUY_QUOTE_OK", "BUY_TX_BUILT", "TX_SUBMIT_ATTEMPTED" -> step(t, phase, nowMs)
            "BUY_CONFIRMED", "BUY_VERIFIED_LANDED" -> { t.bought = true; step(t, phase, nowMs) }
            "BUY_FAILED", "BUY_QUOTE_FAIL", "BUY_SIM_FAIL", "BUY_PHANTOM" -> step(t, "$phase:${message.take(36).replace(' ', '_')}", nowMs)
        }
    }

    private fun step(t: Trail, s: String, nowMs: Long) {
        synchronized(t) {
            if (t.steps.isNotEmpty() && t.steps.last().substringAfter('@').let { it == s }) return
            val prev = t.last
            if (t.steps.size >= MAX_STEPS) t.steps.removeAt(1)
            t.steps.add("+${(nowMs - t.atMs) / 1000}s@$s")
            t.last = s
            lastStage.computeIfAbsent(s) { AtomicLong() }.incrementAndGet()
            if (prev != "STRONG") lastStage[prev]?.decrementAndGet()
        }
        if (lastStage.size > 200) lastStage.entries.removeIf { it.value.get() <= 0L }
    }

    internal fun resetForTest9231() { trails.clear(); lastStage.clear(); opened.set(0L) }
    internal fun trailForTest9231(mint: String): List<String>? = trails[mint]?.let { synchronized(it) { it.steps.toList() } }

    fun statusLine9231(nowMs: Long = System.currentTimeMillis()): String {
        val stood = lastStage.entries.filter { it.value.get() > 0L }.sortedByDescending { it.value.get() }.take(14)
            .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        val newest = trails.values.sortedByDescending { it.atMs }.take(12).joinToString(" ") { t ->
            "${t.mint.take(6)}/${t.lane}/\$${(t.mcapUsd / 1000).toInt()}k${if (t.bought) "/BOUGHT" else ""}{${synchronized(t) { t.steps.joinToString(">") }}}"
        }.ifBlank { "-" }
        val bought = trails.values.count { it.bought }
        return "strongTrail9231[opened=${opened.get()} open=${trails.size} bought=$bought lastStood{$stood} newest{$newest} " +
            "rule=every LIVE STRONG admission under \$100k is followed through the chain's terminal, the final gate, the authorizer " +
            "and the buy's phases; measurement only]"
    }
}
