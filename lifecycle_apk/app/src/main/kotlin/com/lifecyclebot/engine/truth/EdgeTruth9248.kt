package com.lifecyclebot.engine.truth

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9248 §THE_EDGE_MODEL_IS_GRADED_ON_THE_COINS_REAL_PATHS
 *
 * Owner, 4 Dec 17:41: "scoring, vetos, pockets etc have been on your old bad data reads not the correct ones that actually
 * see the winning coins". Measured: every edge-dataset decision 22 Nov - 4 Dec (275,872 rows) joined to the bot's own launch
 * tape (57,077 launch paths of 10 s bars, every print's high and low; 963 with 24 h tails); 29,842 decisions with a fill
 * within a minute, each played as one managed unit on the real path (entry the first print 5 s after the decision, stop
 * -15 %, trail 15 % off the high once +25 %, 30 min, 3 % round trip):
 *
 *   - the deployed model (MIND8842, epoch 8801) forecast >= 0: n7,030 +0.09 % (sd 71); forecast < 0: n22,326 +1.05 %
 *     (sd 105); the coins it refuses did as well as the ones it keeps (difference -0.96 +/- 1.10); rank IC +0.02; the
 *     forecasts of +15 % or more were the worst bucket (n583 -5.0 %); forecast >= 0 was the worse half on 5 of 9 days.
 *   - its own labels read 4.7 points below the real path on average, and 2,453 decisions they filed below -10 % ran +100 %
 *     on the tape within 30 minutes.
 *
 * So the model's calls (EDGE_MODEL_NEGATIVE_8537, the 8865 / 9140 forecast-loss refusals, EDGE_MODEL_PROVEN_8537 and the
 * picks built on Call.POSITIVE) stand aside while its grade on the real paths says it does not separate; they bind again
 * the moment it does. The grade starts from the measurement above (this model's epoch only) and is replaced by the phone's
 * own once each side holds [MIN_N_9248] decisions graded here: every decision the model scores on a coin the tape follows
 * is played on that coin's prints 31 minutes later (LaunchHour8628.prints9248). A model without any grade (another epoch,
 * a test process) keeps its existing authority. The model keeps predicting and learning throughout; nothing is switched off.
 */
object EdgeTruth9248 {
    internal const val ENTRY_DELAY_MS_9248 = 5_000L
    private const val ENTRY_WINDOW_MS_9248 = 60_000L
    private const val HORIZON_MS_9248 = 30 * 60_000L
    private const val STOP_PCT_9248 = 15.0
    private const val TRAIL_ARM_PCT_9248 = 25.0
    private const val TRAIL_GIVE_PCT_9248 = 15.0
    private const val COST_PCT_9248 = 3.0
    private const val MIN_N_9248 = 200
    private const val DEDUPE_MS_9248 = 10 * 60_000L
    private const val PENDING_CAP_9248 = 20_000
    private const val GRADE_EVERY_MS_9248 = 5 * 60_000L
    private const val FILE_9248 = "edge_truth_9248.txt"

    /** One side of the model's record on real paths: count, sum and sum of squares of the managed net (%). */
    class Side9248(@Volatile var n: Long = 0L, @Volatile var sum: Double = 0.0, @Volatile var sumSq: Double = 0.0) {
        fun mean(): Double = if (n > 0L) sum / n else Double.NaN
        fun variance(): Double = if (n > 1L) ((sumSq - sum * sum / n) / (n - 1)).coerceAtLeast(0.0) else Double.NaN
        @Synchronized fun add(x: Double) { n++; sum += x; sumSq += x * x }
    }

    enum class Grade9248 { UNGRADED, SEPARATES, DOES_NOT_SEPARATE }

    /** The measured grade of the deployed model (epoch [EdgeModel8537.MODEL_EPOCH_8642] = 8801), see the header. */
    internal const val SEED_EPOCH_9248 = 8801
    internal fun seedNeg9248() = Side9248(22_326L, 23_342.7, 247_654_902.1)
    internal fun seedPos9248() = Side9248(7_030L, 614.7, 35_634_827.7)

    private val neg = Side9248()
    private val pos = Side9248()
    @Volatile private var seeded9248 = false
    @Volatile private var loaded9248 = false
    private val pending = ConcurrentLinkedQueue<Pending9248>()
    private val pendingN = AtomicInteger(0)
    private val lastByKey = ConcurrentHashMap<String, Long>()
    private val recorded = AtomicLong(0L)
    private val unfilled = AtomicLong(0L)
    private val noTape = AtomicLong(0L)
    private val stoodAside = AtomicLong(0L)
    @Volatile private var worker: Thread? = null

    private class Pending9248(val mint: String, val atMs: Long, val pred: Double)

    /** Pure: is one side's mean above the other's by two standard errors (each side [MIN_N_9248] or more)? */
    internal fun separates9248(n: Side9248, p: Side9248): Boolean {
        if (n.n < MIN_N_9248 || p.n < MIN_N_9248) return false
        val se = Math.sqrt(n.variance() / n.n + p.variance() / p.n)
        return se.isFinite() && p.mean() - n.mean() - 2.0 * se > 0.0
    }

    /** The model's grade now: the phone's own once both sides are full, else the measured seed, else none. */
    fun grade9248(): Grade9248 {
        load9248()
        if (neg.n >= MIN_N_9248 && pos.n >= MIN_N_9248) return if (separates9248(neg, pos)) Grade9248.SEPARATES else Grade9248.DOES_NOT_SEPARATE
        if (seeded9248 && EdgeModel8537.MODEL_EPOCH_8642 == SEED_EPOCH_9248)
            return if (separates9248(seedNeg9248(), seedPos9248())) Grade9248.SEPARATES else Grade9248.DOES_NOT_SEPARATE
        return Grade9248.UNGRADED
    }

    /** Do the model's calls stand aside (graded on real paths and not separating)? */
    fun standsAside9248(): Boolean = grade9248() == Grade9248.DOES_NOT_SEPARATE

    fun noteStoodAside9248() { stoodAside.incrementAndGet() }

    /** A decision the model scored: kept to be played on the coin's real path (one per coin and lane per 10 min). */
    fun record9248(mint: String, lane: String, pred: Double, nowMs: Long = System.currentTimeMillis()) {
        if (mint.length !in 32..44 || !pred.isFinite()) return
        val key = mint + "|" + lane
        val last = lastByKey[key]
        if (last != null && nowMs - last < DEDUPE_MS_9248) return
        lastByKey[key] = nowMs
        if (lastByKey.size > 40_000) lastByKey.entries.removeIf { nowMs - it.value > DEDUPE_MS_9248 }
        if (pendingN.get() >= PENDING_CAP_9248) return
        pending.add(Pending9248(mint, nowMs, pred)); pendingN.incrementAndGet(); recorded.incrementAndGet()
        if (worker == null) startWorker9248()
    }

    @Synchronized private fun startWorker9248() {
        if (worker != null || com.lifecyclebot.AATEApp.appContextOrNull() == null) return
        worker = Thread({
            while (true) {
                try { Thread.sleep(GRADE_EVERY_MS_9248) } catch (_: InterruptedException) {}
                try { gradeDue9248(System.currentTimeMillis()) { m, a, b -> LaunchHour8628.prints9248(m, a, b) } } catch (_: Throwable) {}
            }
        }, "edge-truth-9248").apply { isDaemon = true; start() }
    }

    /** Play every decision whose horizon has passed on its coin's prints ([prints] = mint, from, to -> prints or null). */
    internal fun gradeDue9248(nowMs: Long, prints: (String, Long, Long) -> List<Pair<Long, Double>>?) {
        load9248()
        val keep = ArrayList<Pending9248>()
        var changed = false
        while (true) {
            val p = pending.poll() ?: break
            pendingN.decrementAndGet()
            if (nowMs - p.atMs < HORIZON_MS_9248 + ENTRY_WINDOW_MS_9248 + 60_000L) { keep.add(p); continue }
            val path = try { prints(p.mint, p.atMs, p.atMs + ENTRY_WINDOW_MS_9248 + HORIZON_MS_9248 + 10_000L) } catch (_: Throwable) { null }
            if (path.isNullOrEmpty()) { noTape.incrementAndGet(); continue }
            val net = managedNet9248(path, p.atMs)
            if (net == null) { unfilled.incrementAndGet(); continue }
            (if (p.pred < 0.0) neg else pos).add(net); changed = true
        }
        keep.forEach { pending.add(it); pendingN.incrementAndGet() }
        if (changed) save9248()
    }

    /**
     * Pure: one managed unit on a coin's real prints (time, price): entry the first print [ENTRY_DELAY_MS_9248] after
     * [atMs] (within [ENTRY_WINDOW_MS_9248]); stop [STOP_PCT_9248] under entry; once +[TRAIL_ARM_PCT_9248] a trail
     * [TRAIL_GIVE_PCT_9248] under the high; a print through the stop fills at that print (the gap is the market's);
     * [HORIZON_MS_9248] after entry the last print; net of [COST_PCT_9248]. Null when no print filled the entry.
     */
    internal fun managedNet9248(prints: List<Pair<Long, Double>>, atMs: Long, requireCompleteHorizon: Boolean = false): Double? {
        val i0 = prints.indexOfFirst { it.first >= atMs + ENTRY_DELAY_MS_9248 }
        if (i0 < 0 || prints[i0].first > atMs + ENTRY_DELAY_MS_9248 + ENTRY_WINDOW_MS_9248) return null
        val entry = prints[i0].second
        if (!entry.isFinite() || entry <= 0.0) return null
        val end = prints[i0].first + HORIZON_MS_9248
        var peak = entry
        var last = entry
        for (i in i0 + 1 until prints.size) {
            val (t, px) = prints[i]
            if (t > end && !requireCompleteHorizon) break
            if (!px.isFinite() || px <= 0.0) continue
            if (requireCompleteHorizon && t >= end) return (px / entry - 1.0) * 100.0 - COST_PCT_9248
            var stop = entry * (1.0 - STOP_PCT_9248 / 100.0)
            if (peak / entry - 1.0 >= TRAIL_ARM_PCT_9248 / 100.0) stop = maxOf(stop, peak * (1.0 - TRAIL_GIVE_PCT_9248 / 100.0))
            if (px <= stop) return (px / entry - 1.0) * 100.0 - COST_PCT_9248
            peak = maxOf(peak, px); last = px
        }
        // R13's new trial must not call a short, still-open positive path a completed 30-minute win.
        // A witnessed stop or the first valid print at/after the horizon above closes the unit.
        if (requireCompleteHorizon) return null
        return (last / entry - 1.0) * 100.0 - COST_PCT_9248
    }

    // ── persistence: the phone's own grade survives restarts ──

    private fun file9248(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE_9248) } } catch (_: Throwable) { null }

    private fun load9248() {
        if (loaded9248) return
        synchronized(this) {
            if (loaded9248) return
            loaded9248 = true
            val f = file9248() ?: return   // no app (a test process): ungraded, the model keeps its authority
            seeded9248 = true
            try {
                if (!f.exists()) return
                val v = f.readText().trim().split(',')
                if (v.size != 7 || v[0].toIntOrNull() != EdgeModel8537.MODEL_EPOCH_8642) return
                neg.n = v[1].toLong(); neg.sum = v[2].toDouble(); neg.sumSq = v[3].toDouble()
                pos.n = v[4].toLong(); pos.sum = v[5].toDouble(); pos.sumSq = v[6].toDouble()
            } catch (_: Throwable) {}
        }
    }

    private fun save9248() {
        try { file9248()?.writeText("${EdgeModel8537.MODEL_EPOCH_8642},${neg.n},${neg.sum},${neg.sumSq},${pos.n},${pos.sum},${pos.sumSq}") } catch (_: Throwable) {}
    }

    fun statusLine9248(): String {
        val g = grade9248()
        fun side(s: Side9248) = if (s.n > 0L) "n${s.n}/${"%+.1f".format(s.mean())}%" else "n0"
        val sn = seedNeg9248(); val sp = seedPos9248()
        return "edgeTruth9248[grade=$g modelCalls=${if (g == Grade9248.DOES_NOT_SEPARATE) "STAND_ASIDE" else "BIND"} " +
            "phone{forecastLoss=${side(neg)} forecastGain=${side(pos)} needs n$MIN_N_9248 each} " +
            "measured{forecastLoss=n${sn.n}/${"%+.2f".format(sn.mean())}% forecastGain=n${sp.n}/${"%+.2f".format(sp.mean())}%} " +
            "recorded=${recorded.get()} pending=${pendingN.get()} unfilled=${unfilled.get()} noTape=${noTape.get()} stoodAside=${stoodAside.get()} " +
            "rule=the edge model's calls bind only while its forecasts separate the coins' real outcomes (the tape's prints, one " +
            "managed unit: stop 15 %, trail 15 % from +25 %, 30 min, 3 % cost) by two standard errors]"
    }

    internal fun resetForTest9248() {
        neg.n = 0L; neg.sum = 0.0; neg.sumSq = 0.0; pos.n = 0L; pos.sum = 0.0; pos.sumSq = 0.0
        pending.clear(); pendingN.set(0); lastByKey.clear(); seeded9248 = false; loaded9248 = true
    }

    /** Test hook: the grade as a phone with the measured seed reads it. */
    internal fun seedForTest9248() { seeded9248 = true; loaded9248 = true }
}
