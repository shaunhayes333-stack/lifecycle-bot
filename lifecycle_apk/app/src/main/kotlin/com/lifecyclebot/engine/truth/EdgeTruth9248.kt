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
    private const val FILE_9248 = "edge_truth_decision_9470.txt"
    private const val LEGACY_FILE_9308 = "edge_truth_9248.txt"
    internal const val PATH_BASIS_9308 = PathCompletion9308.BASIS
    internal const val HORIZON_EXIT_WINDOW_MS_9308 = PathCompletion9308.HORIZON_WITNESS_MS
    internal fun pathEnd9308(atMs: Long): Long = atMs + ENTRY_DELAY_MS_9248 + ENTRY_WINDOW_MS_9248 + HORIZON_MS_9248 + HORIZON_EXIT_WINDOW_MS_9308

    /** One side of the model's record on real paths: count, sum and sum of squares of the managed net (%). */
    class Side9248(@Volatile var n: Long = 0L, @Volatile var sum: Double = 0.0, @Volatile var sumSq: Double = 0.0) {
        @Synchronized fun mean(): Double = if (n > 0L) sum / n else Double.NaN
        @Synchronized fun variance(): Double = if (n > 1L) ((sumSq - sum * sum / n) / (n - 1)).coerceAtLeast(0.0) else Double.NaN
        @Synchronized fun snapshot9308(): Side9248 = Side9248(n, sum, sumSq)
        @Synchronized fun add(x: Double) {
            if (!x.isFinite() || n == Long.MAX_VALUE || !(sum + x).isFinite() || !(sumSq + x * x).isFinite()) return
            n++; sum += x; sumSq += x * x
        }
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
    private val lastByKey = ConcurrentHashMap<Context9470, Long>()
    private val recorded = AtomicLong(0L)
    private val unfilled = AtomicLong(0L)
    private val incomplete9308 = AtomicLong(0L)
    @Volatile private var legacyRetained9308 = false
    @Volatile private var loadState9308 = "NOT_LOADED"
    @Volatile private var persistenceAllowed9308 = true
    private val noTape = AtomicLong(0L)
    private val stoodAside = AtomicLong(0L)
    @Volatile private var worker: Thread? = null

    private data class Context9470(val mint: String, val lane: String, val setup: String, val mode: String, val model: String)
    private class Pending9248(val key: Context9470, val atMs: Long, val pred: Double) {
        val mint get() = key.mint
    }
    private val traceFailures9470 = AtomicLong()
    private val capacityMisses9470 = AtomicLong()

    /** Pure: is one side's mean above the other's by two standard errors (each side [MIN_N_9248] or more)? */
    internal fun separates9248(n: Side9248, p: Side9248): Boolean {
        val negative = n.snapshot9308(); val positive = p.snapshot9308()
        if (!validSide9308(negative) || !validSide9308(positive) || negative.n < MIN_N_9248 || positive.n < MIN_N_9248) return false
        val se = Math.sqrt(negative.variance() / negative.n + positive.variance() / positive.n)
        return se.isFinite() && positive.mean() - negative.mean() - 2.0 * se > 0.0
    }

    /** The model's grade now: the phone's own once both sides are full, else the measured seed, else none. */
    fun grade9248(): Grade9248 {
        load9248()
        if (neg.n >= MIN_N_9248 && pos.n >= MIN_N_9248) return if (separates9248(neg, pos)) Grade9248.SEPARATES else Grade9248.DOES_NOT_SEPARATE
        if (seeded9248 && EdgeModel8537.MODEL_EPOCH_8642 == SEED_EPOCH_9248)
            return if (separates9248(seedNeg9248(), seedPos9248())) Grade9248.SEPARATES else Grade9248.DOES_NOT_SEPARATE
        return if (seeded9248) Grade9248.DOES_NOT_SEPARATE else Grade9248.UNGRADED
    }

    /** Do the model's calls stand aside (graded on real paths and not separating)? */
    fun standsAside9248(): Boolean = grade9248() == Grade9248.DOES_NOT_SEPARATE

    fun noteStoodAside9248() { stoodAside.incrementAndGet() }

    /** A decision the model scored: kept to be played on the coin's real path (one per coin, lane, fired setup, mode and model per 10 min). */
    fun record9248(mint: String, lane: String, pred: Double, nowMs: Long,
                   setup: String? = null, mode: String = "UNKNOWN", model: String = "UNKNOWN") {
        if (mint.length !in 32..44 || lane.isBlank() || !pred.isFinite() || nowMs <= 0L ||
            nowMs > Long.MAX_VALUE - pathEnd9308(0L)) return
        val key = Context9470(mint, lane, setup.orEmpty(), mode, model)
        // Admission can race on a mint. A rejected reservation consumes no dedupe window.
        synchronized(lastByKey) {
            val last = lastByKey[key]
            if (last != null && nowMs - last < DEDUPE_MS_9248) return
            if (pendingN.get() >= PENDING_CAP_9248) { capacityMisses9470.incrementAndGet(); return }
            lastByKey[key] = nowMs
            pendingN.incrementAndGet()
            pending.add(Pending9248(key, nowMs, pred))
            recorded.incrementAndGet()
        }
        if (lastByKey.size > 40_000) lastByKey.entries.removeIf { nowMs - it.value > DEDUPE_MS_9248 }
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

    // One line per matured decision, including missing paths. Append on the existing grading
    // worker, with a bounded local log and one previous generation. Never in the admission loop.
    private fun trace9470(rows: StringBuilder) {
        if (rows.isEmpty()) return
        val dir = file9248()?.parentFile ?: return
        try {
            val file = File(dir, "edge_decisions_9470.tsv")
            if (file.length() > 8L * 1024 * 1024) {
                val old = File(dir, "edge_decisions_9470.previous.tsv")
                check(file.renameTo(old))
            }
            file.appendText(rows.toString())
        } catch (_: Exception) { traceFailures9470.incrementAndGet() }
    }

    /** Play every decision whose horizon has passed on its coin's prints ([prints] = mint, from, to -> prints or null). */
    internal fun gradeDue9248(nowMs: Long, prints: (String, Long, Long) -> List<Pair<Long, Double>>?) {
        load9248()
        val keep = ArrayList<Pending9248>()
        val traces = StringBuilder()
        var changed = false
        while (true) {
            val p = pending.poll() ?: break
            if (nowMs < pathEnd9308(p.atMs)) { keep.add(p); continue }
            pendingN.decrementAndGet()
            val path = try { prints(p.mint, p.atMs, pathEnd9308(p.atMs)) } catch (_: Throwable) { null }
            val replay = if (path.isNullOrEmpty()) null else gradedReplay10019(path, p.atMs)
            val status = replay?.status ?: if (path.isNullOrEmpty()) "NO_TAPE" else "UNFILLED"
            val k = p.key
            traces.append(listOf(k.mint,k.lane,k.setup,k.mode,k.model,p.atMs,p.pred,nowMs,status,
                replay?.entryMs,replay?.deadlineMs,replay?.quoteMs,replay?.witnessMs,replay?.maxGapMs,
                replay?.completedNet).joinToString("\t") { it?.toString()?.replace('\t',' ')?.replace('\n',' ')?.replace('\r',' ').orEmpty() }).append('\n')
            if (traces.length >= 65536) { trace9470(traces); traces.setLength(0) }
            if (path.isNullOrEmpty()) { noTape.incrementAndGet(); continue }
            if (replay == null) { unfilled.incrementAndGet(); continue }
            val net = replay.completedNet
            if (net == null) { incomplete9308.incrementAndGet(); continue }
            (if (p.pred < 0.0) neg else pos).add(net); changed = true
        }
        keep.forEach { pending.add(it) }
        trace9470(traces)
        if (changed) save9248()
    }

    /** A replay result keeps a still-open mark separate from a witnessed modeled completion. */
    internal data class Replay9308(val completedNet: Double?, val markedNet: Double?, val status: String,
        val entryMs: Long, val deadlineMs: Long, val quoteMs: Long, val witnessMs: Long?, val maxGapMs: Long,
        val entryPrice: Double?)

    /**
     * Stop/trail fills retain the observed price, including a market gap. A time exit uses an observed quote at/before
     * its deadline only after a nearby boundary witness; it never takes a later peak or loss as the deadline price.
     * Equal chain times have no execution ordering: advance only when all price orders agree, otherwise stay unknown.
     */
    internal fun replay9308(prints: List<Pair<Long, Double>>, atMs: Long): Replay9308? {
        if (atMs < 0L || atMs > Long.MAX_VALUE - 2L * HORIZON_MS_9248 || !PathCompletion9308.ordered(prints)) return null
        val i0 = prints.indexOfFirst { it.first >= atMs + ENTRY_DELAY_MS_9248 }
        if (i0 < 0 || prints[i0].first > atMs + ENTRY_DELAY_MS_9248 + ENTRY_WINDOW_MS_9248) return null
        val entry = prints[i0].second
        if (!entry.isFinite() || entry <= 0.0) return null
        val entryMs = prints[i0].first
        val end = entryMs + HORIZON_MS_9248
        var i = i0 + 1
        var entryAmbiguous = false
        while (i < prints.size && prints[i].first == entryMs) {
            if (!prints[i].second.isFinite() || prints[i].second <= 0.0) return null
            if (prints[i].second != entry) entryAmbiguous = true
            i++
        }
        if (entryAmbiguous) return Replay9308(null, null, "AMBIGUOUS_TIME", entryMs, end, entryMs, entryMs, 0L, null)
        var peak = entry
        var last: Double? = entry
        var lastMs = entryMs
        var maxGap = 0L
        fun netPct9668(px: Double): Double = ((px / entry - 1.0) * 100.0 - COST_PCT_9248).coerceAtLeast(-100.0)
        fun result(net: Double?, status: String, quote: Long = lastMs, witness: Long? = null) =
            Replay9308(net, last?.let { netPct9668(it) }, status,
                entryMs, end, quote, witness, maxGap, entry)
        fun stopAt(high: Double): Double = maxOf(entry * (1.0 - STOP_PCT_9248 / 100.0),
            if (high / entry - 1.0 >= TRAIL_ARM_PCT_9248 / 100.0) high * (1.0 - TRAIL_GIVE_PCT_9248 / 100.0) else 0.0)
        while (i < prints.size) {
            val t = prints[i].first
            if (t < lastMs) return result(null, "INVALID_ORDER", witness = t)
            var j = i
            var lo = Double.POSITIVE_INFINITY; var hi = 0.0
            while (j < prints.size && prints[j].first == t) {
                val px = prints[j].second
                if (!px.isFinite() || px <= 0.0) return result(null, "INVALID_PRICE", witness = t)
                lo = minOf(lo, px); hi = maxOf(hi, px); j++
            }
            maxGap = maxOf(maxGap, t - lastMs)
            if (t > end) {
                if (!PathCompletion9308.witnessedHorizon(lastMs, t, end)) return result(null, "STALE_HORIZON", witness = t)
                val quote = last ?: return result(null, "AMBIGUOUS_TIME", witness = t)
                val net = netPct9668(quote)
                return if (net.isFinite()) result(net, "HORIZON_MARK", witness = t) else null
            }
            // At the time exit, choosing the first price from a conflicting tie would choose an arbitrary exit price.
            if (t == end && lo != hi) return result(null, "AMBIGUOUS_TIME", witness = t)
            val oldStop = stopAt(peak)
            val nextPeak = maxOf(peak, hi)
            val possibleStop = stopAt(nextPeak)
            if (lo == hi) {
                last = lo; lastMs = t
                val net = netPct9668(lo)
                if (!net.isFinite()) return null
                if (lo <= oldStop) return result(net, "STOP_OR_TRAIL", witness = t)
                peak = nextPeak
                if (t == end) return result(net, "HORIZON_MARK", witness = t)
            } else if (lo > possibleStop) {
                // Every ordering survives and has the same high. The group's final mark is not uniquely known.
                peak = nextPeak; last = null; lastMs = t
            } else if (lo <= oldStop) {
                // An exit is unavoidable. It is identifiable only when every possible first-exit price is identical.
                var exitPrice: Double? = null
                for (k in i until j) if (prints[k].second <= possibleStop) {
                    val px = prints[k].second
                    if (exitPrice != null && exitPrice != px) return result(null, "AMBIGUOUS_TIME", witness = t)
                    exitPrice = px
                }
                last = exitPrice; lastMs = t
                val net = exitPrice?.let { netPct9668(it) }
                return if (net != null && net.isFinite()) result(net, "STOP_OR_TRAIL", witness = t) else null
            } else return result(null, "AMBIGUOUS_TIME", witness = t)
            i = j
        }
        return result(null, "OPEN")
    }

    /**
     * V5.0.10019 — a tie at the entry instant on a well-witnessed path (10+ prints) left every such row ungradeable
     * (AMBIGUOUS_TIME, maxGap 0). Fill at the highest of the tied prices (the worst buy) and replay; all else unchanged.
     */
    internal fun gradedReplay10019(prints: List<Pair<Long, Double>>, atMs: Long): Replay9308? {
        val replay = replay9308(prints, atMs) ?: return null
        if (replay.status != "AMBIGUOUS_TIME" || replay.entryPrice != null || replay.maxGapMs != 0L || prints.size < 10) return replay
        val worst = prints.filter { it.first == replay.entryMs }.maxOf { it.second }
        return replay9308(prints.map { if (it.first == replay.entryMs) it.first to worst else it }, atMs)
    }

    /** Completed modeled return by default; explicit false is a diagnostic mark and carries no completion authority. */
    internal fun managedNet9248(prints: List<Pair<Long, Double>>, atMs: Long, requireCompleteHorizon: Boolean = true): Double? {
        val replay = replay9308(prints, atMs) ?: return null
        return replay.completedNet ?: if (!requireCompleteHorizon && replay.status in setOf("OPEN", "STALE_HORIZON")) replay.markedNet else null
    }

    // ── persistence: the phone's own grade survives restarts ──

    private fun file9248(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE_9248) } } catch (_: Throwable) { null }

    private fun load9248() {
        if (loaded9248) return
        synchronized(this) {
            if (loaded9248) return
            val f = file9248() ?: run { loadState9308 = "NO_APP"; return }   // a test process keeps existing model authority
            seeded9248 = true
            try {
                legacyRetained9308 = File(f.parentFile, LEGACY_FILE_9308).exists() || File(f.parentFile, "edge_truth_9308.txt").exists()
                if (!f.exists()) { loadState9308 = "FRESH_CORRECTED_BASIS"; return }
                val parsed = decode9308(f.readText())
                if (parsed == null) {
                    persistenceAllowed9308 = preserveInvalid9308(f)
                    loadState9308 = if (persistenceAllowed9308) "INVALID_CURRENT_RETAINED" else "INVALID_CURRENT_WRITE_BLOCKED"
                    return
                }
                val (n, p) = parsed
                neg.n = n.n; neg.sum = n.sum; neg.sumSq = n.sumSq
                pos.n = p.n; pos.sum = p.sum; pos.sumSq = p.sumSq
                loadState9308 = "LOADED_CORRECTED_BASIS"
            } catch (_: Throwable) { loadState9308 = "LOAD_ERROR_WRITE_BLOCKED"; persistenceAllowed9308 = false }
            finally { loaded9248 = true }
        }
    }

    internal fun validSide9308(s: Side9248): Boolean = s.n >= 0L && s.sum.isFinite() && s.sumSq.isFinite() && s.sumSq >= 0.0 &&
        (if (s.n == 0L) s.sum == 0.0 && s.sumSq == 0.0 else s.sum * s.sum / s.n <= s.sumSq + maxOf(1.0, s.sumSq) * 1e-10)

    internal fun decode9308(text: String): Pair<Side9248, Side9248>? = try {
        val v = text.trim().split(',')
        if (v.size != 8 || v[0] != PATH_BASIS_9308 || v[1].toIntOrNull() != EdgeModel8537.MODEL_EPOCH_8642) null
        else {
            val n = Side9248(v[2].toLong(), v[3].toDouble(), v[4].toDouble())
            val p = Side9248(v[5].toLong(), v[6].toDouble(), v[7].toDouble())
            if (validSide9308(n) && validSide9308(p)) n to p else null
        }
    } catch (_: Exception) { null }

    /** Keep invalid original bytes before a later clean checkpoint can replace the current filename. */
    internal fun preserveInvalid9308(source: File): Boolean {
        var retained: File? = null
        return try {
            retained = File.createTempFile("edge_truth_9308_invalid_", ".txt", source.parentFile)
            if (source.renameTo(retained)) true else { retained.delete(); false }
        } catch (_: Exception) { retained?.delete(); false }
    }

    private fun save9248() {
        if (!persistenceAllowed9308) return
        var tmp: File? = null
        try {
            val f = file9248() ?: return
            val n = neg.snapshot9308(); val p = pos.snapshot9308()
            if (!validSide9308(n) || !validSide9308(p)) return
            tmp = File.createTempFile("edge_truth_9308_", ".tmp", f.parentFile)
            tmp.outputStream().use { out ->
                out.write("$PATH_BASIS_9308,${EdgeModel8537.MODEL_EPOCH_8642},${n.n},${n.sum},${n.sumSq},${p.n},${p.sum},${p.sumSq}".toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            check(tmp.renameTo(f)) { "edge truth publication failed" }
        } catch (_: Throwable) { /* Keep the previous corrected file and the untouched legacy evidence. */ }
        finally { tmp?.delete() }
    }

    fun statusLine9248(): String {
        val g = grade9248()
        fun side(s: Side9248) = if (s.n > 0L) "n${s.n}/${"%+.1f".format(s.mean())}%" else "n0"
        val sn = seedNeg9248(); val sp = seedPos9248()
        return "edgeTruth9248[grade=$g modelCalls=${if (g == Grade9248.DOES_NOT_SEPARATE) "STAND_ASIDE" else "BIND"} " +
            "phone{clock=decision9470 basis=$PATH_BASIS_9308 state=$loadState9308 forecastLoss=${side(neg)} forecastGain=${side(pos)} needs n$MIN_N_9248 each} " +
            "legacyCompatibility{notPooled=true retainedFile=$legacyRetained9308 forecastLoss=n${sn.n}/${"%+.2f".format(sn.mean())}% forecastGain=n${sp.n}/${"%+.2f".format(sp.mean())}%} " +
            "traceWriteErrors=${traceFailures9470.get()} capacityMisses=${capacityMisses9470.get()} recorded=${recorded.get()} pending=${pendingN.get()} unfilled=${unfilled.get()} incomplete=${incomplete9308.get()} noTape=${noTape.get()} stoodAside=${stoodAside.get()} " +
            "rule=the edge model's calls bind only while its forecasts separate the coins' real outcomes (the tape's prints, one " +
            "managed unit: stop 15 %, trail 15 % from +25 %, 30 min, 3 % cost) by two standard errors]"
    }

    internal fun resetForTest9248() {
        neg.n = 0L; neg.sum = 0.0; neg.sumSq = 0.0; pos.n = 0L; pos.sum = 0.0; pos.sumSq = 0.0
        traceFailures9470.set(0); capacityMisses9470.set(0); pending.clear(); pendingN.set(0); lastByKey.clear(); recorded.set(0); unfilled.set(0); noTape.set(0); stoodAside.set(0); incomplete9308.set(0); legacyRetained9308 = false; loadState9308 = "TEST_EMPTY"; persistenceAllowed9308 = true; seeded9248 = false; loaded9248 = true
    }

    /** Test hook: the grade as a phone with the measured seed reads it. */
    internal fun seedForTest9248() { seeded9248 = true; loaded9248 = true }
}
