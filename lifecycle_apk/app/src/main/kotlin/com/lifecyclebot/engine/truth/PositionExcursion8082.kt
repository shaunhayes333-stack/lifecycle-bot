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
    data class Excursion(val mfePct: Double, val maePct: Double, val mfeAtMs: Long, val maeAtMs: Long, val samples: Int, val source: String)

    private val book = ConcurrentHashMap<String, Excursion>()
    private val lastSaveMs = ConcurrentHashMap<String, Long>()
    private const val SAVE_DEBOUNCE_MS = 5_000L
    private const val MAX_TRACKED = 2_000
    private fun key(positionId: String) = "position_excursion_8082_$positionId"

    fun observe(positionId: String, gainPct: Double, source: String, nowMs: Long = System.currentTimeMillis()) {
        if (positionId.isBlank() || !gainPct.isFinite()) return
        if (book.size >= MAX_TRACKED && !book.containsKey(positionId)) return
        if (!book.containsKey(positionId)) restore(positionId)
        // The held supervisor and tick path may accept marks concurrently. A read/max/write
        // can lose the earlier high (and its source); serialize the accepted excursion per position.
        var toSave9426: Excursion? = null
        book.compute(positionId) { _, prev ->
            val next = if (prev == null) Excursion(gainPct, gainPct, nowMs, nowMs, 1, source) else Excursion(
                mfePct = maxOf(prev.mfePct, gainPct), maePct = minOf(prev.maePct, gainPct),
                mfeAtMs = if (gainPct > prev.mfePct) nowMs else prev.mfeAtMs,
                maeAtMs = if (gainPct < prev.maePct) nowMs else prev.maeAtMs,
                samples = prev.samples + 1, source = if (gainPct > prev.mfePct) source else prev.source,
            )
            val extreme = prev == null || next.mfePct != prev.mfePct || next.maePct != prev.maePct
            if (extreme && nowMs - (lastSaveMs[positionId] ?: 0L) >= SAVE_DEBOUNCE_MS) {
                lastSaveMs[positionId] = nowMs
                toSave9426 = next   // V5.0.9426 — written after the bin lock is released, on the excursion writer
            }
            next
        }
        toSave9426?.let { persistLater9426(positionId, it) }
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
                        .put("mfeAt", latest.mfeAtMs).put("maeAt", latest.maeAtMs).put("n", latest.samples).put("src", latest.source).toString())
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
        book.remove(positionId); lastSaveMs.remove(positionId)
        pending9426.remove(positionId)   // V5.0.9426 — an unwritten save of a released hold is dropped
        writeInOrder9426 { LearningPersistence.save(key(positionId), "") }   // V5.0.9426 — behind any write already queued
    }

    private fun restore(positionId: String): Excursion? = try {
        val raw = LearningPersistence.load(key(positionId))
        if (raw.isNullOrBlank()) null else JSONObject(raw).let { j ->
            val mfe = j.optDouble("mfe", Double.NaN); val mae = j.optDouble("mae", Double.NaN)
            if (!mfe.isFinite() || !mae.isFinite()) null
            else Excursion(mfe, mae, j.optLong("mfeAt"), j.optLong("maeAt"), j.optInt("n"), j.optString("src"))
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
                        o.optLong("mfeAt"), o.optLong("maeAt"), o.optInt("n"), o.optString("src"))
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
                .put("mfeAt", v.mfeAtMs).put("maeAt", v.maeAtMs).put("n", v.samples).put("src", v.source))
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

    /** Pure: the hold columns of a sell row — [ex] measured from entry at [entryMs]; exit gross [exitGrossPct] (NaN unknown). */
    internal fun holdColumns9397(ex: Excursion?, entryMs: Long, exitGrossPct: Double): List<String> {
        if (ex == null || !ex.mfePct.isFinite() || !ex.maePct.isFinite()) return List(HOLD_COLUMNS_9397.size) { "" }
        fun f(v: Double) = "%.1f".format(java.util.Locale.US, v)
        fun at(ms: Long) = if (entryMs > 0L && ms >= entryMs) ((ms - entryMs) / 1000L).toString() else ""
        return listOf(f(ex.mfePct), at(ex.mfeAtMs), f(ex.maePct), at(ex.maeAtMs), ex.samples.toString(), ex.source,
            if (exitGrossPct.isFinite()) f(ex.mfePct - exitGrossPct) else "")
    }

    internal fun clearForTest() { book.clear(); lastSaveMs.clear(); pending9426.clear() }
}
