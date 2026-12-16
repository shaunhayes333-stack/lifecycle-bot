package com.lifecyclebot.engine.truth

/**
 * V5.0.8535 §P1-12 — the missed-runner register stratified by WHERE the opportunity was lost, from the decision trace
 * (AdmissionRunnerTrace8144) and its 8144 verdict, with a separately labelled hindsight scenario.
 *
 * 8529: ~33 detected 4x+ opportunities, one held at the important moment; "WRONGLY_REFUSED" alone does not say whether
 * the coin was never seen, seen late, refused, elected out, allowed but never bought, or bought and sold early.
 *   NEVER_DETECTED   no detection stamp at all
 *   DETECTED_LATE    detected more than [LATE_MS_8535] after first seen (the run was already on)
 *   WRONGLY_REFUSED  the 8144 verdict on decision-time evidence
 *   ELECTED_OUT      a qualified lane lost the election / ownership
 *   NO_BUY_ATTEMPT   the FDG allowed and nothing downstream reached a ticket / execution
 *   FILLED_LATE      filled (downstream `FILLED@+x%`) after a large part of the run
 *   SOLD_PREMATURELY held, then sold (`SOLD@+x%`) far below the observed peak
 *   HELD_UNVERIFIED a held-at-peak flag without an exact realised receipt
 *   CAPTURED         reserved for an exact realised receipt (not presently supplied by Trace8144)
 *   CORRECT_AT_DECISION / DATA_GAP / NOT_EVALUATED  as the 8144 verdict says
 * Pure; the downstream tokens are optional evidence (absent = not attributed to those two buckets).
 */
object RunnerFunnel8535 {

    enum class Bucket { NEVER_DETECTED, DETECTED_LATE, WRONGLY_REFUSED, ELECTED_OUT, NO_BUY_ATTEMPT, FILLED_LATE, SOLD_PREMATURELY,
        HELD_UNVERIFIED, CAPTURED, CORRECT_AT_DECISION, DATA_GAP, NOT_EVALUATED }

    const val LATE_MS_8535 = 5L * 60_000L
    const val FILLED_LATE_PCT_8535 = 100.0
    const val SOLD_EARLY_SHARE_8535 = 0.25

    /** Pure: the `KEY@+x%` figure in a downstream string, or NaN. */
    fun pctToken8535(downstream: String, key: String): Double {
        val i = downstream.indexOf("$key@")
        if (i < 0) return Double.NaN
        val s = downstream.substring(i + key.length + 1).takeWhile { it == '+' || it == '-' || it == '.' || it.isDigit() }
        return s.toDoubleOrNull() ?: Double.NaN
    }

    fun bucketOf8535(t: AdmissionRunnerTrace8144.Trace8144, v: AdmissionRunnerTrace8144.Verdict8144): Bucket {
        val filledAt = pctToken8535(t.downstream, "FILLED")
        val soldAt = pctToken8535(t.downstream, "SOLD")
        if (t.held || v.miss == AdmissionRunnerTrace8144.Miss8144.CAPTURED) {
            if (soldAt.isFinite() && t.peakPct.isFinite() && t.peakPct > 0.0 && soldAt < t.peakPct * SOLD_EARLY_SHARE_8535) return Bucket.SOLD_PREMATURELY
            if (filledAt.isFinite() && filledAt >= FILLED_LATE_PCT_8535) return Bucket.FILLED_LATE
            // V5.0.9537 — Trace8144's held bit says only that the wallet held
            // the mint at the forward-label observation. It has no position id,
            // terminal economic event, proceeds or reconciled after-cost cash.
            // Calling that CAPTURED promoted an observed peak into an achieved
            // runner. Keep the observation, but reserve CAPTURED for a future
            // exact realised-receipt join.
            return Bucket.HELD_UNVERIFIED
        }
        if (t.detectedAtMs <= 0L && t.nativeAtMs <= 0L) return Bucket.NEVER_DETECTED
        val g = v.gate.uppercase()
        if (g.contains("ELECTION") || g.contains("NOT_PRIMARY") || g.contains("OWNER")) return Bucket.ELECTED_OUT
        if (v.gate == "ADMITTED>NO_BUY_ATTEMPT" && t.downstream.isBlank()) return Bucket.NO_BUY_ATTEMPT
        return when (v.miss) {
            AdmissionRunnerTrace8144.Miss8144.WRONGLY_REFUSED -> Bucket.WRONGLY_REFUSED
            AdmissionRunnerTrace8144.Miss8144.CORRECT_AT_DECISION -> Bucket.CORRECT_AT_DECISION
            AdmissionRunnerTrace8144.Miss8144.DATA_GAP -> Bucket.DATA_GAP
            AdmissionRunnerTrace8144.Miss8144.NOT_EVALUATED ->
                if (t.detectedAtMs > 0L && t.firstSeenMs > 0L && t.detectedAtMs - t.firstSeenMs > LATE_MS_8535) Bucket.DETECTED_LATE else Bucket.NOT_EVALUATED
            AdmissionRunnerTrace8144.Miss8144.CAPTURED -> Bucket.HELD_UNVERIFIED
        }
    }

    /**
     * Pure: a hindsight scenario from an observed peak on the runner ladder (RunnerExitProfile7277 shape: a quarter banked at
     * +50 %, a quarter at +100 %, a quarter at +200 %, the rest trailing 30 % below the peak), net of [costPct]. A peak
     * below the first rung banks the trailing read only. Never the hindsight peak itself.
     */
    fun bankablePct8535(peakPct: Double, costPct: Double): Double {
        if (!peakPct.isFinite() || peakPct <= 0.0) return 0.0
        val cost = costPct.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val rungs = doubleArrayOf(50.0, 100.0, 200.0)
        var banked = 0.0
        var share = 1.0
        for (r in rungs) if (peakPct >= r) { banked += 0.25 * r; share -= 0.25 }
        val trail = (1.0 + peakPct / 100.0) * 0.70 - 1.0
        banked += share * (trail * 100.0).coerceAtLeast(-100.0)
        return banked - cost
    }

    /** Counts by bucket. Sum of hypothetical peak scenarios has no account or realized basis. */
    fun line8535(traces: List<AdmissionRunnerTrace8144.Trace8144>, costPct: Double = 4.4): String {
        if (traces.isEmpty()) return "funnel8535{runners=0}"
        val rows = traces.map { it to bucketOf8535(it, AdmissionRunnerTrace8144.classify8144(it)) }
        val counts = Bucket.values().joinToString(" ") { b -> "${b.name.lowercase()}=${rows.count { it.second == b }}" }
        // The historical peak ladder is a scenario. It has no entry, chronology, landed slices or capital series.
        val scenario = rows.filter { it.second != Bucket.CAPTURED }.sumOf { bankablePct8535(it.first.peakPct, costPct).coerceAtLeast(0.0) }
        return "funnel8535{$counts bankableMissedPctOfTicket=UNKNOWN peakScenarioSumPct=${"%.0f".format(scenario)} " +
            "basis=hindsight_ladder25/25/25+trail30 assumedCostPct=${"%.1f".format(costPct)} " +
            "capturedBasis=EXACT_REALIZED_RECEIPT_REQUIRED realizedEvidence=false}"
    }
}
