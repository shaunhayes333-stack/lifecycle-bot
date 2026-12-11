package com.lifecyclebot.engine.truth

/** First accepted mark at each target/stop; never a fill or a live authority. */
internal class RunnerTargetPath9049 private constructor(
    val decisionMs: Long, val entryMs: Long, val stopPct: Double, val costPct: Double, private val thresholds: IntArray
) {
    private var lastMs = maxOf(decisionMs, entryMs)
    private var observations = 0
    private var maxGapMs = 0L
    private var stopMs = 0L
    private val firstMs = LongArray(thresholds.size)
    // The uninterrupted prefix ends permanently at the first excessive gap.
    private var prefixLast = lastMs
    private var prefixN = 0
    // V5.0.9439 — what the stop crossing looked like: the gross of the first mark at or past the stop, the mark before it
    //    and the gap between them. A backtest of a stop then reads the observed crossing level, not a best case (the stop
    //    level) or a worst case (the hold's low): owner 12 Dec 00:34, the 10-20k pockets pass or fail on exactly this.
    private var prevGross9439 = Double.NaN
    private var stopGross9439 = Double.NaN
    private var stopPrevGross9439 = Double.NaN
    private var stopGapMs9439 = -1L

    @Synchronized fun observe(atMs: Long, grossPct: Double) {
        if (atMs <= lastMs || atMs > decisionMs + HORIZON_MS ||
            !grossPct.isFinite() || grossPct < -100.0) return
        val gap = atMs - lastMs
        if (prefixLast == lastMs && gap <= RunnerBarrierLearning9051.GAP) {
            prefixLast = atMs; prefixN++
        }
        maxGapMs = maxOf(maxGapMs, gap)
        lastMs = atMs
        observations++
        if (stopMs == 0L && grossPct <= -stopPct) {
            stopMs = atMs
            stopGross9439 = grossPct; stopPrevGross9439 = prevGross9439; stopGapMs9439 = gap   // V5.0.9439
        }
        prevGross9439 = grossPct
        val net = grossPct - costPct
        for (i in thresholds.indices) if (firstMs[i] == 0L && net >= thresholds[i]) firstMs[i] = atMs
    }

    @Synchronized fun labels9098(delay: Long): IntArray = RunnerBarrierLearning9051.prefixLabels9057(
        decisionMs,entryMs,delay,lastMs,maxGapMs,observations,stopMs,firstMs,prefixLast,prefixN)

    private val version get() = if (thresholds.size == RunnerBarrierLearning9051.targets.size) 2 else 3

    /** Compact restart checkpoint. v1 without a reconstructible prefix stays unknown. */
    @Synchronized fun pack(): String = listOf(version, decisionMs, entryMs, stopPct, costPct,
        lastMs, observations, maxGapMs, stopMs).joinToString("|") + "|" + firstMs.joinToString("|") +
        "|" + prefixLast + "|" + prefixN

    /** Marks only; consumers must evaluate temporal coverage and independent evidence. */
    @Synchronized fun json(): String {
        fun stamp(t: Long) = if (t > 0L) t.toString() else "null"
        return "{\"v\":" + version + ",\"kind\":\"OBSERVED_MARK_ORDER_ONLY\",\"decisionMs\":" + decisionMs +
            ",\"entryMs\":" + entryMs + ",\"horizonMs\":" + HORIZON_MS + ",\"stopPct\":" + stopPct +
            ",\"costPct\":" + costPct + ",\"lastMs\":" + lastMs + ",\"n\":" + observations +
            ",\"maxGapMs\":" + maxGapMs + ",\"endGapMs\":" + (decisionMs + HORIZON_MS - lastMs) +
            ",\"firstStopMs\":" + stamp(stopMs) + ",\"targetsNetPct\":[" + thresholds.joinToString(",") +
            "],\"firstTargetMs\":[" + firstMs.joinToString(",") { stamp(it) } + "],\"prefixLast9057\":" + prefixLast +
            ",\"prefixN9057\":" + prefixN + stopCrossing9439() + ",\"liveAuthority\":false}"
    }

    /** V5.0.9439 — the observed stop crossing (null where no stop was crossed in this run or the path was restored). */
    private fun stopCrossing9439(): String {
        fun num(d: Double) = if (d.isFinite()) "%.3f".format(java.util.Locale.US, d) else "null"
        return ",\"stopGrossPct9439\":" + num(stopGross9439) + ",\"stopPrevGrossPct9439\":" + num(stopPrevGross9439) +
            ",\"stopGapMs9439\":" + (if (stopGapMs9439 >= 0L) stopGapMs9439.toString() else "null")
    }

    companion object {
        private const val HORIZON_MS = 3_600_000L

        fun start(decisionMs: Long, entryMs: Long, stopPct: Double, costPct: Double): RunnerTargetPath9049? =
            create(decisionMs, entryMs, stopPct, costPct, RunnerBarrierLearning9051.extendedTargets)

        private fun create(decisionMs: Long, entryMs: Long, stopPct: Double, costPct: Double, thresholds: IntArray): RunnerTargetPath9049? =
            if (decisionMs > 0L && decisionMs <= Long.MAX_VALUE - HORIZON_MS &&
                entryMs in (decisionMs - 5_000L).coerceAtLeast(1L)..(decisionMs + HORIZON_MS) &&
                stopPct.isFinite() && stopPct > 0.0 && stopPct <= 100.0 &&
                costPct.isFinite() && costPct in 0.0..100.0)
                RunnerTargetPath9049(decisionMs, entryMs, stopPct, costPct, thresholds) else null

        fun unpack(raw: String, decisionMs: Long, entryMs: Long): RunnerTargetPath9049? {
            if (raw.length > 512) return null
            return try {
                val p = raw.split('|')
                val thresholds = when (p.firstOrNull()) {
                    "1", "2" -> RunnerBarrierLearning9051.targets
                    "3" -> RunnerBarrierLearning9051.extendedTargets
                    else -> return null
                }
                if (p.size != thresholds.size + (if (p[0] == "1") 9 else 11) ||
                    p[1].toLong() != decisionMs || p[2].toLong() != entryMs) return null
                val r = create(decisionMs, entryMs, p[3].toDouble(), p[4].toDouble(), thresholds) ?: return null
                val start = maxOf(decisionMs, entryMs)
                r.lastMs = p[5].toLong()
                r.observations = p[6].toInt()
                r.maxGapMs = p[7].toLong()
                r.stopMs = p[8].toLong()
                for (i in thresholds.indices) r.firstMs[i] = p[9+i].toLong()
                if (r.lastMs !in start..(decisionMs + HORIZON_MS) ||
                    r.observations < 0 || r.maxGapMs !in 0L..(r.lastMs-start) ||
                    (r.observations == 0 && r.lastMs != start) ||
                    (r.observations > 0 && r.lastMs == start)) return null
                fun valid(t: Long) = t == 0L || t in (start+1)..r.lastMs
                if (!valid(r.stopMs) || r.firstMs.any { !valid(it) }) return null
                if (!RunnerBarrierLearning9051.validTargetOrder(r.firstMs)) return null
                if (p[0] != "1") {
                    r.prefixLast = p[9+thresholds.size].toLong()
                    r.prefixN = p[10+thresholds.size].toInt()
                } else if (r.maxGapMs <= RunnerBarrierLearning9051.GAP) {
                    r.prefixLast = r.lastMs; r.prefixN = r.observations
                }
                // A legacy path containing a gap has no recoverable continuous prefix.
                if (!RunnerBarrierLearning9051.validPrefix9057(start,r.lastMs,r.maxGapMs,r.observations,r.prefixLast,r.prefixN)) return null
                r
            } catch (_: Exception) { null }
        }
    }
}
