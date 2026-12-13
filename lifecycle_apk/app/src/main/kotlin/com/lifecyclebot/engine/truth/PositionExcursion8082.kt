package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.LearningPersistence
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8082 §OBSERVED_EXCURSION. Per-position maximum favourable / adverse excursion, observed only from
 * marks the peak authority accepts (PositionDisplayTruth8078.ratchetPeak8080: the chain/route-verified
 * EXIT_ECONOMIC mark for LIVE, the paper market price for PAPER). The canonical terminal carries these into
 * every learner. A position that was never observed reports NaN (unknown), never 0 and never its final return.
 * Persisted per position (debounced) so a restart mid-hold keeps the path; released once the terminal is durable.
 */
object PositionExcursion8082 {
    data class Excursion(val mfePct: Double, val maePct: Double, val mfeAtMs: Long, val maeAtMs: Long, val samples: Int, val source: String,
                         val returnBasis9465: String = ExitReturnBasis9465.fromSource(source), val denominator9465: Double = Double.NaN)

    private val book = ConcurrentHashMap<String, Excursion>()
    private val lastSaveMs = ConcurrentHashMap<String, Long>()
    private const val SAVE_DEBOUNCE_MS = 5_000L
    private const val MAX_TRACKED = 2_000
    private fun key(positionId: String) = "position_excursion_8082_$positionId"

    fun observe(positionId: String, gainPct: Double, source: String, nowMs: Long = System.currentTimeMillis(),
                returnBasis9465: String = ExitReturnBasis9465.fromSource(source), denominator9465: Double = Double.NaN) {
        if (positionId.isBlank() || !gainPct.isFinite()) return
        if (book.size >= MAX_TRACKED && !book.containsKey(positionId)) return
        if (!book.containsKey(positionId)) restore(positionId)
        // The held supervisor and tick path may accept marks concurrently. A read/max/write
        // can lose the earlier high (and its source); serialize the accepted excursion per position.
        var toSave9426: Excursion? = null
        book.compute(positionId) { _, prev ->
            val sameUnit9465 = prev != null && ExitReturnBasis9465.sameDenominator(prev.denominator9465, denominator9465)
            val unitChanged9465 = prev != null && prev.denominator9465.isFinite() && denominator9465.isFinite() && !sameUnit9465
            val next = if (prev == null) Excursion(gainPct, gainPct, nowMs, nowMs, 1, source, returnBasis9465, denominator9465) else Excursion(
                mfePct = maxOf(prev.mfePct, gainPct), maePct = minOf(prev.maePct, gainPct),
                mfeAtMs = if (gainPct > prev.mfePct) nowMs else prev.mfeAtMs,
                maeAtMs = if (gainPct < prev.maePct) nowMs else prev.maeAtMs,
                samples = prev.samples + 1, source = if (gainPct > prev.mfePct) source else prev.source,
                returnBasis9465 = if (unitChanged9465) ExitReturnBasis9465.MIXED else ExitReturnBasis9465.combine(prev.returnBasis9465, returnBasis9465),
                denominator9465 = if (sameUnit9465) prev.denominator9465 else Double.NaN,
            )
            val extreme = prev == null || next.mfePct != prev.mfePct || next.maePct != prev.maePct
            val basisChanged9465 = prev != null && (prev.returnBasis9465 != next.returnBasis9465 ||
                (prev.denominator9465.isFinite() && !next.denominator9465.isFinite()))
            if (basisChanged9465 || (extreme && nowMs - (lastSaveMs[positionId] ?: 0L) >= SAVE_DEBOUNCE_MS)) {
                lastSaveMs[positionId] = nowMs
                toSave9426 = next   // V5.0.9426 — written after the bin lock is released, on the excursion writer
            }
            next
        }
        toSave9426?.let { persistLater9426(positionId, it) }
        try { appendPath9428(positionId, nowMs, gainPct) } catch (_: Throwable) {}   // V5.0.9428 — the hold's path
    }

    // ── V5.0.9428 §EVERY_LIVE_SELL_ROW_CARRIES_ITS_HOLD_PATH — owner, 11 Dec 05:09: "back test everything"; the per-coin
    //    give-back levels he approved for backtesting need each hold's path in order. The 9397 columns give a hold's peak and
    //    low and when, never what came between, and the bank's runner study marks a selected coin every ~6.5 min (median gap
    //    393 s; 18,327 paths, median 2 marks), so no trail acting in seconds can be replayed on it. Every accepted mark this
    //    object already sees is now kept as a change point (a move of >= [PATH_STEP_PCT_9428] points, or [PATH_HEARTBEAT_MS_9428]
    //    since the last point; at most [PATH_MAX_POINTS_9428], then counted truncated) and written once on release (the
    //    excursion writer), so the trade journal's live SELL row carries "Hold Path (s:%)". Measurement only. ──
    internal const val PATH_STEP_PCT_9428 = 0.5
    internal const val PATH_HEARTBEAT_MS_9428 = 15_000L
    internal const val PATH_MAX_POINTS_9428 = 1_500
    private const val PATH_ARCHIVE_MAX_9428 = 300
    private fun pathKey9428(positionId: String) = "position_path_9428_$positionId"
    val PATH_COLUMNS_9428 = listOf("Hold Path (s:%)")

    /** A hold's change points: ms and gain %, in order. */
    internal class HoldPath9428 {
        private var ms = LongArray(64); private var pct = FloatArray(64); private var n = 0
        @Volatile var truncated = false; private set
        @Synchronized fun add(atMs: Long, gainPct: Double): Boolean {
            if (n > 0 && atMs < ms[n - 1]) return false
            if (n > 0 && kotlin.math.abs(gainPct - pct[n - 1]) < PATH_STEP_PCT_9428 && atMs - ms[n - 1] < PATH_HEARTBEAT_MS_9428) return false
            if (n >= PATH_MAX_POINTS_9428) { truncated = true; return false }
            if (n == ms.size) { ms = ms.copyOf(n * 2); pct = pct.copyOf(n * 2) }
            ms[n] = atMs; pct[n] = gainPct.toFloat(); n++
            return true
        }
        @Synchronized fun points(): List<Pair<Long, Float>> = (0 until n).map { ms[it] to pct[it] }
    }

    private val paths9428 = ConcurrentHashMap<String, HoldPath9428>()
    private val pathArchive9428 = object : LinkedHashMap<String, String>(64, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
            val drop = size > PATH_ARCHIVE_MAX_9428
            if (drop && eldest != null) { val k = pathKey9428(eldest.key); writeInOrder9426 { LearningPersistence.save(k, "") } }
            return drop
        }
    }

    private fun appendPath9428(positionId: String, nowMs: Long, gainPct: Double) {
        if (paths9428.size >= MAX_TRACKED && !paths9428.containsKey(positionId)) return
        paths9428.getOrPut(positionId) { HoldPath9428() }.add(nowMs, gainPct)
    }

    /** Pure: a path as "seconds-from-entry:gain%" points joined by ';' ([entryMs] <= 0: from the first point); "~" marks a cap. */
    internal fun pathText9428(points: List<Pair<Long, Float>>, entryMs: Long, truncated: Boolean = false): String {
        if (points.isEmpty()) return ""
        val base = if (entryMs > 0L && points.first().first >= entryMs) entryMs else points.first().first
        return points.joinToString(";") { (t, p) -> "${(t - base) / 1000L}:${"%.1f".format(java.util.Locale.US, p)}" } + if (truncated) ";~" else ""
    }

    /** The hold path of [positionId] for a journal row: open, archived this session, or written at release. */
    fun path9428(positionId: String, entryMs: Long): String = pathBefore9496(positionId, entryMs, null)

    @Synchronized internal fun pathBefore9496(positionId: String, entryMs: Long, beforeMs: Long?): String {
        fun render(points: List<Pair<Long, Float>>, truncated: Boolean): String {
            if (beforeMs == null) return pathText9428(points, entryMs, truncated)
            if (entryMs <= 0L || beforeMs <= entryMs) return ""
            return pathText9428(points.filter { it.first >= entryMs && it.first < beforeMs }, entryMs, truncated)
        }
        if (positionId.isBlank()) return ""
        paths9428[positionId]?.let { return render(it.points(), it.truncated) }
        val raw = pathArchive9428[positionId] ?: try { LearningPersistence.load(pathKey9428(positionId)) } catch (_: Throwable) { null }
        if (raw.isNullOrBlank()) return ""
        return try {
            val j = JSONObject(raw)
            val t = j.optJSONArray("t"); val g = j.optJSONArray("g")
            if (t == null || g == null || t.length() != g.length()) "" else
                render((0 until t.length()).map { t.optLong(it) to g.optDouble(it).toFloat() }, j.optBoolean("cut"))
        } catch (_: Throwable) { "" }
    }

    /** V5.0.9441 — the hold's change points of [positionId] (open, archived this session, or written at release); empty when none. */
    @Synchronized fun points9441(positionId: String): List<Pair<Long, Float>> {
        if (positionId.isBlank()) return emptyList()
        paths9428[positionId]?.let { return it.points() }
        val raw = pathArchive9428[positionId] ?: try { LearningPersistence.load(pathKey9428(positionId)) } catch (_: Throwable) { null }
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val j = JSONObject(raw)
            val t = j.optJSONArray("t"); val g = j.optJSONArray("g")
            if (t == null || g == null || t.length() != g.length()) emptyList() else (0 until t.length()).map { t.optLong(it) to g.optDouble(it).toFloat() }
        } catch (_: Throwable) { emptyList() }
    }

    @Synchronized private fun archivePath9428(positionId: String) {
        val path = paths9428.remove(positionId) ?: return
        val pts = path.points()
        if (pts.isEmpty()) return
        val raw = JSONObject().put("t", org.json.JSONArray(pts.map { it.first })).put("g", org.json.JSONArray(pts.map { it.second.toDouble() }))
            .put("cut", path.truncated).toString()
        pathArchive9428[positionId] = raw
        val k = pathKey9428(positionId)
        writeInOrder9426 { LearningPersistence.save(k, raw) }
    }

    // ── V5.0.9426 §NO_DATABASE_WRITE_UNDER_THE_TICK_LOCK — the 14:40 report (5.0.9424): lastStall=STALLED phase=tick_lock:81sN5BCk
    //    (BADGER) inFlightMs=31331 thread=AATE-HeldHotPath-7807 state=BLOCKED at ConcurrentHashMap.compute < PositionExcursion8082.observe
    //    < PositionDisplayTruth8078.ratchetPeak8080 < BotService.openPositionTickLoop; hot ticks maxGapMs=35504, scheduler
    //    cadenceBreaches=38. BADGER peaked +24.1 % and was sold at -5.3 % (RAPID_TRAILING_STOP, 29.4 points given back). The
    //    excursion's debounced save (LearningPersistence -> a SQLite transaction, which waits behind any other writer's transaction)
    //    ran inside compute, so the map's bin stayed locked for the whole write and the open-position tick loop waited on it. The
    //    save now runs after compute on one daemon writer; per position only the newest excursion is written, and a released
    //    position's blank row is queued behind any pending save so the order of writes is unchanged. ──
    private val pending9426 = ConcurrentHashMap<String, Excursion>()
    private val writes9426 = java.util.concurrent.atomic.AtomicLong(0L)
    private val coalesced9426 = java.util.concurrent.atomic.AtomicLong(0L)
    private val writer9426 by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "excursion-writer-9426").apply { isDaemon = true } }
    }

    private fun persistLater9426(positionId: String, ex: Excursion) {
        if (pending9426.put(positionId, ex) != null) { coalesced9426.incrementAndGet(); return }   // the queued write carries the newest
        try {
            writer9426.execute {
                val latest = pending9426.remove(positionId) ?: return@execute
                writes9426.incrementAndGet()
                try {
                    LearningPersistence.save(key(positionId), JSONObject().put("mfe", latest.mfePct).put("mae", latest.maePct)
                        .put("mfeAt", latest.mfeAtMs).put("maeAt", latest.maeAtMs).put("n", latest.samples).put("src", latest.source)
                        .put("returnBasis9465", latest.returnBasis9465)
                        .put("denominator9465", latest.denominator9465.takeIf { it.isFinite() } ?: JSONObject.NULL).toString())
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) { pending9426.remove(positionId) }
    }

    /** Runs [write] on the excursion writer, after every write already queued (falls back to the caller's thread). */
    private fun writeInOrder9426(write: () -> Unit) {
        try { writer9426.execute { try { write() } catch (_: Throwable) {} } } catch (_: Throwable) { try { write() } catch (_: Throwable) {} }
    }

    fun line9426(): String = "excursionWriter9426{writes=${writes9426.get()} coalesced=${coalesced9426.get()} pending=${pending9426.size} " +
        "rule=the hold's excursion is saved after the tick lock is released, never inside it}"

    fun forClose(positionId: String): Excursion? = if (positionId.isBlank()) null else book[positionId] ?: restore(positionId)
    fun mfeFor(positionId: String): Double = forClose(positionId)?.mfePct ?: Double.NaN
    fun maeFor(positionId: String): Double = forClose(positionId)?.maePct ?: Double.NaN

    /** The terminal is durable (CanonicalFinalityPersistence6486 carries mfe/mae): drop the hold-path state. */
    fun release(positionId: String) {
        if (positionId.isBlank()) return
        try { book[positionId]?.let { archive9397(positionId, it) } } catch (_: Throwable) {}   // V5.0.9397
        try { archivePath9428(positionId) } catch (_: Throwable) {}   // V5.0.9428 — the hold's path, written once
        book.remove(positionId); lastSaveMs.remove(positionId)
        pending9426.remove(positionId)   // V5.0.9426 — an unwritten save of a released hold is dropped
        writeInOrder9426 { LearningPersistence.save(key(positionId), "") }   // V5.0.9426 — behind any write already queued
    }

    private fun restore(positionId: String): Excursion? = try {
        val raw = LearningPersistence.load(key(positionId))
        if (raw.isNullOrBlank()) null else JSONObject(raw).let { j ->
            val mfe = j.optDouble("mfe", Double.NaN); val mae = j.optDouble("mae", Double.NaN)
            if (!mfe.isFinite() || !mae.isFinite()) null
            else Excursion(mfe, mae, j.optLong("mfeAt"), j.optLong("maeAt"), j.optInt("n"), j.optString("src"),
                j.optString("returnBasis9465", ExitReturnBasis9465.fromSource(j.optString("src"))), j.optDouble("denominator9465", Double.NaN))
                .let { restored -> book.putIfAbsent(positionId, restored) ?: restored }
        }
    } catch (_: Throwable) { null }

    /**
     * V5.0.9397 §EVERY_SELL_ROW_CARRIES_ITS_HOLD — owner 11 Dec 02:11: "most of these coins were up at some point but sold
     * into a loss. the sliding profit locks are totally off". The trade file named a hold's peak only when a profit lock
     * wrote it into its reason (TICK_PROFIT_LOCK_peak16_now7 sold OPSEC at -6.9 % net); the other sells carried none, so no
     * row could show what a hold reached before it was sold. The excursion this object records was dropped at the
     * terminal. A released position's excursion is now kept (the newest [ARCHIVE_MAX_9397], persisted) so every live
     * SELL row of the trade journal shows its own hold: peak, when, low, when, and how many marks it was read on.
     */
    private const val ARCHIVE_MAX_9397 = 800
    private const val ARCHIVE_KEY_9397 = "position_excursion_archive_9397"
    private val archive9397 = object : LinkedHashMap<String, Excursion>(64, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Excursion>?): Boolean = size > ARCHIVE_MAX_9397
    }
    @Volatile private var archiveLoaded9397 = false

    @Synchronized private fun loadArchive9397() {
        if (archiveLoaded9397) return
        archiveLoaded9397 = true
        try {
            val raw = LearningPersistence.load(ARCHIVE_KEY_9397)
            if (!raw.isNullOrBlank()) {
                val j = JSONObject(raw)
                for (k in j.keys()) j.optJSONObject(k)?.let { o ->
                    archive9397[k] = Excursion(o.optDouble("mfe", Double.NaN), o.optDouble("mae", Double.NaN),
                        o.optLong("mfeAt"), o.optLong("maeAt"), o.optInt("n"), o.optString("src"),
                        o.optString("returnBasis9465", ExitReturnBasis9465.fromSource(o.optString("src"))), o.optDouble("denominator9465", Double.NaN))
                }
            }
        } catch (_: Throwable) {}
    }

    @Synchronized private fun archive9397(positionId: String, ex: Excursion) {
        loadArchive9397()
        archive9397[positionId] = ex
        try {
            val j = JSONObject()
            for ((k, v) in archive9397) j.put(k, JSONObject().put("mfe", v.mfePct).put("mae", v.maePct)
                .put("mfeAt", v.mfeAtMs).put("maeAt", v.maeAtMs).put("n", v.samples).put("src", v.source)
                .put("returnBasis9465", v.returnBasis9465).put("denominator9465", v.denominator9465.takeIf { it.isFinite() } ?: JSONObject.NULL))
            val text = j.toString()
            writeInOrder9426 { LearningPersistence.save(ARCHIVE_KEY_9397, text) }   // V5.0.9426 — the 800-hold archive is written off the close path
        } catch (_: Throwable) {}
    }

    /** V5.0.9397 — the hold of [positionId], open or released; null when it was never observed. */
    @Synchronized fun hold9397(positionId: String): Excursion? {
        if (positionId.isBlank()) return null
        book[positionId]?.let { return it }
        loadArchive9397()
        return archive9397[positionId] ?: restore(positionId)
    }

    val HOLD_COLUMNS_9397 = listOf("Hold Peak (%)", "Hold Peak At (s)", "Hold Low (%)", "Hold Low At (s)", "Hold Marks", "Hold Peak Source", "Peak To Exit (pts)")

    /** Pure: the hold columns of a sell row. [exitGrossPct] is already in [ex]'s return basis (NaN unknown).
     * superseded by V5.0.9465 — callers must not pass raw price return for a SOL-economic hold. */
    internal fun holdColumns9397(ex: Excursion?, entryMs: Long, exitGrossPct: Double): List<String> {
        if (ex == null || !ex.mfePct.isFinite() || !ex.maePct.isFinite()) return List(HOLD_COLUMNS_9397.size) { "" }
        fun f(v: Double) = "%.1f".format(java.util.Locale.US, v)
        fun at(ms: Long) = if (entryMs > 0L && ms >= entryMs) ((ms - entryMs) / 1000L).toString() else ""
        return listOf(f(ex.mfePct), at(ex.mfeAtMs), f(ex.maePct), at(ex.maeAtMs), ex.samples.toString(), ex.source,
            if (exitGrossPct.isFinite()) f(ex.mfePct - exitGrossPct) else "")
    }

    internal fun clearForTest() { book.clear(); lastSaveMs.clear(); pending9426.clear(); paths9428.clear() }
}
