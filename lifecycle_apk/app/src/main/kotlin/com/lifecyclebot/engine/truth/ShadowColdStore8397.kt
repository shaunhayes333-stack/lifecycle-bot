package com.lifecyclebot.engine.truth

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.util.LinkedHashMap
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

/** Per-key durable shadow state. No SharedPreferences instance or whole-book value map is opened. */
internal class ShadowColdStore8397(internal val db: SQLiteDatabase, private val namespace: String) {
    fun read(key: String): String? = db.rawQuery(
        "SELECT payload FROM shadow_kv WHERE namespace=? AND key=?", arrayOf(namespace, key)
    ).use { if (it.moveToFirst()) it.getString(0) else null }

    fun keys(): Set<String> = db.rawQuery(
        "SELECT key FROM shadow_kv WHERE namespace=? ORDER BY key", arrayOf(namespace)
    ).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    /** Keys only are retained while restore walks one value at a time. */
    fun entries(): Sequence<Pair<String, String>> = keys().asSequence().mapNotNull { k -> read(k)?.let { k to it } }

    fun write(batch: Map<String, String?>): Boolean = try {
        transaction {
            for ((key, value) in batch) if (value == null)
                db.execSQL("DELETE FROM shadow_kv WHERE namespace=? AND key=?", arrayOf(namespace, key))
            else db.execSQL("INSERT OR REPLACE INTO shadow_kv(namespace,key,payload) VALUES(?,?,?)", arrayOf(namespace, key, value))
        }
        true
    } catch (_: Exception) { false }

    /** A close's cohort updates and deduplication receipt commit together, before its ticket can be retired. */
    data class Receipt(val inserted: Boolean, val terminal: String)
    internal fun appendReceipt(event: String, payloads: Map<String, String>, terminal: String): Receipt = transaction {
        val prior = db.rawQuery("SELECT terminal FROM shadow_receipts WHERE namespace=? AND event=?", arrayOf(namespace, event))
            .use { if (it.moveToFirst()) it.getString(0) else null }
        if (prior != null) return@transaction Receipt(false, prior)
        for ((key, value) in payloads)
            db.execSQL("INSERT OR REPLACE INTO shadow_kv(namespace,key,payload) VALUES(?,?,?)", arrayOf(namespace, key, value))
        db.execSQL("INSERT INTO shadow_receipts(namespace,event,terminal) VALUES(?,?,?)", arrayOf(namespace, event, terminal))
        Receipt(true, terminal)
    }

    private fun <T> transaction(action: () -> T): T {
        db.beginTransaction()
        try { val result = action(); db.setTransactionSuccessful(); return result }
        finally { db.endTransaction() }
    }

    /** Stream the old XML transactionally. A failed parse/commit neither marks migration nor removes the original. */
    fun migrate(legacy: File) {
        val done = db.rawQuery("SELECT 1 FROM shadow_migrations WHERE namespace=?", arrayOf(namespace)).use { it.moveToFirst() }
        if (!done) transaction {
            val backup = File(legacy.path + ".bak")
            val source = if (backup.isFile) backup else legacy
            if (source.isFile) {
                val factory = SAXParserFactory.newInstance()
                factory.isNamespaceAware = false
                // Android and the JVM both support SAX. External content is never part of a preference document.
                for (feature in listOf("http://xml.org/sax/features/external-general-entities",
                    "http://xml.org/sax/features/external-parameter-entities"))
                    try { factory.setFeature(feature, false) } catch (_: Exception) {}
                val handler = object : DefaultHandler() {
                    private var key: String? = null
                    private var value: StringBuilder? = null
                    override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes) {
                        if (qName == "string") { key = attrs.getValue("name"); value = StringBuilder() }
                    }
                    override fun characters(ch: CharArray, start: Int, length: Int) {
                        value?.let { v ->
                            check(v.length + length <= 2 * 1024 * 1024) { "Oversized shadow value" }
                            v.append(ch, start, length)
                        }
                    }
                    override fun endElement(uri: String?, localName: String?, qName: String?) {
                        if (qName == "string") {
                            val k = key ?: error("Shadow preference without key")
                            db.execSQL("INSERT OR IGNORE INTO shadow_kv(namespace,key,payload) VALUES(?,?,?)",
                                arrayOf(namespace, k, value.toString()))
                            key = null; value = null
                        }
                    }
                }
                source.inputStream().buffered().use { factory.newSAXParser().parse(it, handler) }
            }
            db.execSQL("INSERT INTO shadow_migrations(namespace) VALUES(?)", arrayOf(namespace))
        }
        // Archive only after the commit. The original remains available for recovery, but Android never loads it.
        for (file in listOf(legacy, File(legacy.path + ".bak"))) if (file.isFile) {
            val archive = File(file.path + ".migrated8397")
            if (!archive.exists()) file.renameTo(archive)
        }
    }

    companion object {
        internal const val DB_NAME = "shadow_cold_8397.db"
        @Volatile private var shared: SQLiteDatabase? = null
        private class Helper(ctx: Context) : SQLiteOpenHelper(ctx, DB_NAME, null, 1) {
            override fun onCreate(db: SQLiteDatabase) = createSchema(db)
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
        }
        internal fun createSchema(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS shadow_kv(namespace TEXT NOT NULL,key TEXT NOT NULL,payload TEXT NOT NULL,PRIMARY KEY(namespace,key))")
            db.execSQL("CREATE TABLE IF NOT EXISTS shadow_receipts(namespace TEXT NOT NULL,event TEXT NOT NULL,terminal TEXT NOT NULL,PRIMARY KEY(namespace,event))")
            db.execSQL("CREATE TABLE IF NOT EXISTS shadow_migrations(namespace TEXT PRIMARY KEY)")
        }
        @Synchronized fun open(ctx: Context, legacyName: String): ShadowColdStore8397 {
            val db = shared ?: Helper(ctx.applicationContext).also { it.setWriteAheadLoggingEnabled(true) }.writableDatabase.also { shared = it }
            return ShadowColdStore8397(db, legacyName).also {
                it.migrate(File(ctx.applicationInfo.dataDir, "shared_prefs/$legacyName.xml"))
            }
        }
    }
}

internal class ShadowStorageUnavailable8397(cause: Throwable? = null) : RuntimeException("Shadow storage unavailable; retain receipt", cause)

/** Only a bounded parsed working set is resident. Every cohort remains discoverable and readable on disk. */
internal class ShadowCohortBook8397(private val fields: Int, private val maxRows: Int = 300, private val hotCapacity: Int = 64) {
    private val hot = LinkedHashMap<String, List<DoubleArray>>(16, .75f, true)
    // A scalar proof is far smaller than its 300-row history. Reading every lane's
    // cohorts thrashed the 64-entry parsed-row cache and decoded unchanged numbers
    // again on every choice/report pass. Keep bounded derived reads until that
    // exact key changes; no outcomes or cold rows become resident through this cache.
    private data class ProjectionKey9302(val cohort: String, val cutoff: Long, val type: Class<*>, val externalRevision: Long)
    private val projections9302 = LinkedHashMap<ProjectionKey9302, Any>(64, .75f, true)
    private val projectionKeys9302 = HashMap<String, MutableSet<ProjectionKey9302>>()
    private val projectionHits9302 = java.util.concurrent.atomic.AtomicLong()
    private val projectionLocks9302 = Array(64) { Any() }
    private val PROJECTION_CAP_9302 = 8_192
    private var store: ShadowColdStore8397? = null
    // V5.0.8398 — every key the store holds, resident. Keys are short; the values were the memory the cold store removed.
    // Runtime 5.0.8397/8398: the operator report fell to the 20 s watchdog fallback twice because `keys` re-ran a full
    // key query per call and the status walks (per lane × per cohort dimension) made hundreds of such calls, each read
    // then missing a 64-entry hot cache; the same monitor serialised the trading path's appends behind that walk.
    private val keyIndex = HashSet<String>()
    private var revision8401 = 0L
    private var sourceGeneration9302 = 0L
    private val keyRevisions9302 = HashMap<String, Long>()
    private data class ContentRevision9302(val generation: Long, val revision: Long)
    /** Called under this book's monitor; unrelated cohort writes cannot invalidate this read. */
    private fun contentRevision9302(key: String): ContentRevision9302 =
        ContentRevision9302(sourceGeneration9302, keyRevisions9302[key] ?: 0L)
    private fun current9302(key: String, captured: ContentRevision9302): Boolean =
        captured.generation == sourceGeneration9302 && captured.revision == (keyRevisions9302[key] ?: 0L)
    // V5.0.8418 — per-lane content revision: the lane's last booked revision (monotone, unique). A cached choice computed at
    // revision r is current while laneRevision8418(lane) == r; attach (restore) and clear raise the floor for every lane.
    // Lock-free reads: the assess thread asks this on every choice read and must never wait behind a durable append.
    private val laneRevisions8418 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile private var revisionFloor8418 = 0L
    // V5.0.8398b — where the time goes: cold reads, monitor waits and append (durable write) time, for the report walk RCA.
    private val coldReads8398 = java.util.concurrent.atomic.AtomicLong()
    private val lockWaitNs8398 = java.util.concurrent.atomic.AtomicLong()
    private val appendNs8398 = java.util.concurrent.atomic.AtomicLong()
    private val appends8398 = java.util.concurrent.atomic.AtomicLong()
    fun stats8398(): String = "keys=${keyIndex.size} hot=${hot.size} coldReads=${coldReads8398.get()} lockWaitMs=${lockWaitNs8398.get() / 1_000_000L} " +
        "appends=${appends8398.get()} appendMs=${appendNs8398.get() / 1_000_000L} " +
        "proofReads9302=${projectionHits9302.get()} retainedProofs9302=${projections9302.size}"
    data class AppendResult(val inserted: Boolean, val terminal: DoubleArray)
    private data class Early(val keys: List<String>, val row: DoubleArray, val terminal: DoubleArray)
    private val preAttachReceipts = LinkedHashMap<String, Early>()

    @Synchronized fun attach(cold: ShadowColdStore8397) {
        // Preserve any early process-local closes; do not let init overwrite observations made during startup.
        // Keep the event identities as well as rows. Retrying a partial attach cannot contribute the same close twice.
        try {
            for ((event, early) in preAttachReceipts) {
                val payloads = early.keys.associateWith { k -> encode((decode(cold.read(k)) + listOf(early.row)).takeLast(maxRows)) }
                cold.appendReceipt(event, payloads, early.terminal.joinToString(","))
            }
        } catch (failure: Exception) { throw ShadowStorageUnavailable8397(failure) }
        revision8401++; revisionFloor8418 = revision8401
        sourceGeneration9302++; keyRevisions9302.clear()
        store = cold; hot.clear(); projections9302.clear(); projectionKeys9302.clear(); preAttachReceipts.clear(); keysSnap9031 = null
        keyIndex.clear(); try { keyIndex.addAll(cold.keys()) } catch (failure: Exception) { throw ShadowStorageUnavailable8397(failure) }
    }

    /**
     * V5.0.8949 — rows split on ';' and line breaks, fields on ',', each number parsed in place: no list of strings per row
     * and no boxed Double per field (the 23:40 CPU sample: Double.valueOf 790 ms of 30 s under this decode). The rules are
     * 8818's: a row needs a parsed time (field 0) and a finite net (field 1); a malformed other field reads 0.0; the last
     * [maxRows] rows are kept.
     */
    private fun decode(value: String?): List<DoubleArray> {
        val s = value.orEmpty()
        val out = ArrayList<DoubleArray>()
        var a = 0
        while (a <= s.length) {
            var b = a
            while (b < s.length && s[b] != ';' && s[b] != '\n' && s[b] != '\r') b++
            row8949(s, a, b)?.let { out.add(it) }
            a = b + 1
        }
        return if (out.size > maxRows) ArrayList(out.subList(out.size - maxRows, out.size)) else out
    }

    /** One row s[from, to): null unless field 0 parses and field 1 parses finite. */
    private fun row8949(s: String, from: Int, to: Int): DoubleArray? {
        val out = DoubleArray(fields)
        var i = 0; var a = from; var at = false; var net = false
        while (true) {
            var b = a
            while (b < to && s[b] != ',') b++
            var ok = true
            val v = try { num8949(s, a, b) } catch (_: NumberFormatException) { ok = false; 0.0 }
            if (i == 0) at = ok
            if (i == 1) net = ok && v.isFinite()
            if (i < fields && ok) out[i] = v
            i++
            if (b >= to) break
            a = b + 1
        }
        return if (at && net) out else null
    }

    /**
     * V5.0.8818 — Kotlin's toDoubleOrNull screens every string with a floating-point regex before parsing; the rows are this
     * book's own compact numbers, parsed directly; a blank or space-padded field is malformed exactly as before.
     */
    private fun num8949(s: String, from: Int, to: Int): Double {
        if (to <= from || s[from].isWhitespace() || s[to - 1].isWhitespace()) throw NumberFormatException()
        return java.lang.Double.parseDouble(s.substring(from, to))
    }

    private fun encode(rows: List<DoubleArray>): String = rows.joinToString(";") { ShadowPersist8355.compactRow8396(it) }
    private fun putHot(key: String, rows: List<DoubleArray>) {
        hot[key] = rows
        while (hot.size > hotCapacity) { val it = hot.entries.iterator(); it.next(); it.remove() }
    }

    operator fun get(key: String): List<DoubleArray>? {
        repeat(3) {
            val source = synchronized(this) {
                hot[key]?.let { return it }
                val cold = store ?: return null
                if (key !in keyIndex) return null
                cold to contentRevision9302(key)
            }
            // Read and decode without the append monitor. Never install a snapshot over a concurrent close.
            coldReads8398.incrementAndGet()
            val value = try { source.first.read(key) } catch (failure: Exception) { throw ShadowStorageUnavailable8397(failure) }
            val rows = value?.let { decode(it) }
            synchronized(this) {
                hot[key]?.let { return it }
                if (store === source.first && current9302(key, source.second)) {
                    if (rows != null) putHot(key, rows)
                    return rows
                }
            }
        }
        // Busy writers win. An incomplete read must not masquerade as an empty cohort.
        throw ShadowStorageUnavailable8397()
    }

    /** Exact immutable derived read. A concurrent append/restore cannot publish an older
     * result over its new rows. Callers retain only scalar summaries, never the supplied rows. */
    fun <T : Any> project9302(key: String, cutoff: Long, type: Class<T>, externalRevision: Long = 0L,
                            derive: (List<DoubleArray>) -> T): T =
        synchronized(projectionLocks9302[key.hashCode() and (projectionLocks9302.size - 1)]) projection@ {
        val projectionKey = ProjectionKey9302(key, cutoff, type, externalRevision)
        repeat(3) {
            val revision = synchronized(this) {
                projections9302[projectionKey]?.let {
                    projectionHits9302.incrementAndGet()
                    return@projection type.cast(it)
                }
                contentRevision9302(key)
            }
            val value = derive(get(key).orEmpty())
            synchronized(this) {
                if (current9302(key, revision)) {
                    projections9302[projectionKey] = value
                    projectionKeys9302.getOrPut(key) { HashSet(2) }.add(projectionKey)
                    while (projections9302.size > PROJECTION_CAP_9302) {
                        val oldest = projections9302.entries.iterator()
                        val expired = oldest.next().key
                        oldest.remove()
                        projectionKeys9302[expired.cohort]?.let { keys ->
                            keys.remove(expired)
                            if (keys.isEmpty()) projectionKeys9302.remove(expired.cohort)
                        }
                    }
                    return@projection value
                }
            }
        }
        throw ShadowStorageUnavailable8397()
    }
    // V5.0.9031 §THE_KEY_SET_IS_NOT_COPIED_PER_READ — the 26 Nov 21:00 heap map: 5.1 MB of dropped LinkedHashSets at one instant
    // (40 % of the garbage it sampled), and the 9023 out-of-memory trace ended in this getter (ExploreShadow8347.bestCohort8360).
    // It copied every key (7,824 on that phone) into a new set on each read, and the choice computer and the status walk read
    // it per lane and per cohort dimension. Once a store is attached every hot key is in keyIndex (attach clears hot; a read
    // or an append puts a key in both), and keyIndex only grows between attach / clear, so a copy taken at one size is the
    // key set until the size changes. The copy is rebuilt then; with no store the hot keys are copied as before.
    private var keysSnap9031: Set<String>? = null
    val keys: Set<String> @Synchronized get() {
        if (store == null) return hot.keys.toSet()
        keysSnap9031?.let { if (keysSnapCurrent9031(it.size, keyIndex.size)) return it }
        return (keyIndex + hot.keys).also { keysSnap9031 = it }
    }
    @Synchronized fun containsKey(key: String): Boolean = hot.containsKey(key) || (store != null && key in keyIndex)

    /** One event's variants/cohorts are atomic and idempotent, including replay after a crash before ticket deletion. */
    fun append(keys: Collection<String>, row: DoubleArray, event: String, terminal: DoubleArray = row): AppendResult {
        val t0 = System.nanoTime()
        synchronized(this) {
            lockWaitNs8398.addAndGet(System.nanoTime() - t0)
            try { return appendLocked8398(keys, row, event, terminal) } finally { appends8398.incrementAndGet(); appendNs8398.addAndGet(System.nanoTime() - t0) }
        }
    }

    private fun appendLocked8398(keys: Collection<String>, row: DoubleArray, event: String, terminal: DoubleArray): AppendResult {
        if (keys.isEmpty()) return AppendResult(false, terminal)
        val cold = store
        if (cold == null) preAttachReceipts[event]?.let { return AppendResult(false, it.terminal.copyOf()) }
        if (cold == null && preAttachReceipts.size >= 1024) throw ShadowStorageUnavailable8397()
        if (cold == null && (hot.keys + keys).size > hotCapacity) throw ShadowStorageUnavailable8397()
        // V5.0.8949 — a key held hot is updated as rows (as before); a key held only in the store gets the new row appended
        // to its stored text, trimmed to the last [maxRows] rows, without decoding and re-encoding the whole record. The
        // 23:40 CPU sample: the append path's cold read + decode + encode of up to 300 rows per key per close was ~17 % of
        // the app's own CPU and its garbage fed a GC that took 61 % of the CPU. Readers decode it as before when they ask.
        val distinct = keys.distinct()
        val hotRows = LinkedHashMap<String, List<DoubleArray>>()
        val payloads = LinkedHashMap<String, String>()
        val rowText = ShadowPersist8355.compactRow8396(row)
        for (k in distinct) {
            val held = hot[k]
            if (cold == null || held != null) {
                val rows = (held.orEmpty() + listOf(row.copyOf())).takeLast(maxRows)
                hotRows[k] = rows
                if (cold != null) payloads[k] = encode(rows)
            } else {
                val raw = if (k in keyIndex) {
                    coldReads8398.incrementAndGet()
                    try { cold.read(k) } catch (failure: Exception) { throw ShadowStorageUnavailable8397(failure) }
                } else null
                payloads[k] = appendRow8949(raw, rowText, maxRows)
                // V5.0.8952 — a key with nothing stored yet holds exactly this row: it is kept hot (one row, no decode)
                if (raw.isNullOrEmpty()) hotRows[k] = listOf(row.copyOf())
            }
        }
        try {
            if (cold != null) {
                val result = cold.appendReceipt(event, payloads, terminal.joinToString(","))
                if (!result.inserted) return AppendResult(false, result.terminal.split(',').map { it.toDouble() }.toDoubleArray())
            }
        } catch (failure: Exception) { throw ShadowStorageUnavailable8397(failure) }
        revision8401++
        for (key in distinct) keyRevisions9302[key] = revision8401
        for (key in distinct) projectionKeys9302.remove(key)?.forEach { projections9302.remove(it) }
        for (k in distinct) laneRevisions8418[laneOfKey8418(k)] = revision8401
        hotRows.forEach { (k, v) -> putHot(k, v) }
        if (cold != null) keyIndex.addAll(distinct)
        if (cold == null) preAttachReceipts[event] = Early(distinct, row.copyOf(), terminal.copyOf())
        return AppendResult(true, terminal.copyOf())
    }

    @Synchronized fun trim(): Int { val n = hot.size; if (store != null) { hot.clear(); projections9302.clear(); projectionKeys9302.clear() }; return if (store != null) n else 0 }
    @Synchronized fun hotCount(): Int = hot.size
    @Synchronized fun bytes(): Long = hot.entries.sumOf { (k, v) -> 64L + k.length * 2L + v.sumOf { 32L + it.size * 8L } } +
        preAttachReceipts.entries.sumOf { (k, v) -> 96L + k.length * 2L + v.row.size * 8L + v.keys.sumOf { 32L + it.length * 2L } } +
        projections9302.entries.sumOf { (k, _) -> 352L + k.cohort.length * 2L } + projectionKeys9302.size * 96L + keyRevisions9302.size * 48L
    /** V5.0.8418 — the revision of [lane]'s rows (variant, cohort and fill-rate keys); changes whenever any of them changes. */
    fun laneRevision8418(lane: String): Long =
        maxOf(laneRevisions8418[lane.trim().uppercase()] ?: 0L, revisionFloor8418)

    @Synchronized fun clear() {
        revision8401++; revisionFloor8418 = revision8401; sourceGeneration9302++; keyRevisions9302.clear()
        hot.clear(); projections9302.clear(); projectionKeys9302.clear(); preAttachReceipts.clear(); keyIndex.clear(); keysSnap9031 = null
    } // test-local reset; durable learning is never evicted
}

/** V5.0.8418 — the lane a book key belongs to: `lane|E|X`, `C|lane|E|X|dim:value`, `U|<either>` (fill-rate rows). */
internal fun laneOfKey8418(key: String): String {
    var k = key
    if (k.startsWith("U|")) k = k.removePrefix("U|")
    if (k.startsWith("C|")) k = k.removePrefix("C|")
    return k.substringBefore('|').trim().uppercase()
}

/**
 * V5.0.8949 — Pure: a stored record [raw] (rows split on ';' or line breaks) with [rowText] appended, keeping the last
 * [maxRows] rows; the text of the kept rows is unchanged.
 */
internal fun appendRow8949(raw: String?, rowText: String, maxRows: Int): String {
    val base = raw.orEmpty()
    val joined = if (base.isBlank()) rowText else "$base;$rowText"
    var rows = 1
    for (ch in joined) if (ch == ';' || ch == '\n') rows++
    if (rows <= maxRows) return joined
    var drop = rows - maxRows
    var i = 0
    while (drop > 0 && i < joined.length) { val ch = joined[i]; if (ch == ';' || ch == '\n') drop--; i++ }
    return joined.substring(i)
}

/** Pure (V5.0.9031): a key-set copy taken at [snapSize] is still the whole set while the index holds exactly that many keys. */
internal fun keysSnapCurrent9031(snapSize: Int, indexSize: Int): Boolean = snapSize == indexSize
