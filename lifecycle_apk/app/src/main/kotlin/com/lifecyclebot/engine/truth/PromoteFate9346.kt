package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9346 — 9 Dec 13:52 (5.0.9345, 52 min): launchPrints8942 notWatched=893 against intakeAdmitted8945=27, 1,535 heard
 * nudges against 162 fast-lane runs, and half the coins first heard on a print never decided. Nothing in the report said
 * what the promotion of an unwatched launch ended on. Each promotion (heat, print milestone, heard nudge, runner pick) is
 * counted here by its origin and its end; measurement only.
 */
object PromoteFate9346 {
    private val fates = ConcurrentHashMap<String, AtomicLong>()

    /** Pure: the end of a promotion that left no watch row. */
    // V5.0.9730 — a banned Mayhem coin says so (5.0.9729: 278 unexplained priced refusals beside 300 Mayhem intakes refused)
    internal fun fateOf9346(hardReject: String?, pxSol: Double, liqUsd: Double, capUsd: Double, bannedMayhem: Boolean = false, inProbation9764: Boolean = false): String = when {
        bannedMayhem -> "MAYHEM_BANNED"
        !hardReject.isNullOrBlank() -> "HARD_REJECT:" + hardReject.substringBefore(':').take(28)
        !(pxSol > 0.0) -> "NO_PRICE"
        liqUsd.isNaN() -> "NON_PUMP_DEPTH_UNREAD"
        liqUsd < 1.0 && !(capUsd >= 10.0) -> "DUST_OR_UNREAD"
        inProbation9764 -> "PROBATION_WATCHED_9764"   // V5.0.9764 — parked, and its own trades now wake it (ChartTurn9727)
        else -> "INTAKE_REFUSED_PRICED"
    }

    fun note9346(source: String, fate: String) {
        val k = source.substringBefore("_89").take(24) + ">" + fate
        if (fates.size < 96 || fates.containsKey(k)) fates.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet()
    }

    fun line9346(): String = "promoteFate9346{" + fates.entries.sortedByDescending { it.value.get() }.take(24)
        .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
        " rule=what each promotion of a launch (heat / print milestone / heard nudge / runner pick) ended on; measurement only}"

    internal fun resetForTest9346() { fates.clear() }
}
