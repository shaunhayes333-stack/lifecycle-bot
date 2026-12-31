package com.lifecyclebot.engine.truth

import android.content.Context
import android.database.CharArrayBuffer
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.lifecyclebot.AATEApp
import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Append-only decision history. The full case-sensitive asset ID and decision instance are never pooled. */
object CoinGrades9286 {
    internal data class Key(val mint: String, val mode: String, val lane: String, val setup: String)
    internal data class Event(val key: Key, val at: Long, val kind: String, val id: String, val observed: Long,
                              val payload: String, val net: Double? = null, val fence: java.util.concurrent.CountDownLatch? = null)
    // Historical sealed identities include alternate strategies and the decision version in this column.
    private const val PRIMARY_SETUP = "trim(substr(setup,1,min(instr(setup||';',';'),instr(setup||'#','#'))-1))"
    private fun Key.primary(): Key {
        val name = com.lifecyclebot.engine.cortex.CortexOutcomeRoute8144.setupOf8144(setup)
        return if (name == setup) this else copy(setup = name)
    }

    private const val TABLE = "coin_events"
    internal const val SCHEMA = """CREATE TABLE coin_events (
        mint TEXT NOT NULL COLLATE BINARY, mode TEXT NOT NULL, lane TEXT NOT NULL, setup TEXT NOT NULL,
        at_ms INTEGER NOT NULL, kind TEXT NOT NULL, event_id TEXT NOT NULL, observed_ms INTEGER NOT NULL,
        payload TEXT NOT NULL, managed_net REAL, changed_seq INTEGER NOT NULL DEFAULT 0,
        PRIMARY KEY(mint,mode,lane,setup,at_ms,kind,event_id)) WITHOUT ROWID"""
    // V5.0.9817 (R275) — version 3 numbers every write (changed_seq) so a report Save exports only the rows written or
    // changed since the last Save that landed. 29 Dec 00:44 report sample: the Save's full ORDER BY read of this table
    // held 15.0 s of the 33.3 s sampled CPU (SQLite cursor fill under CoinGrades9286.export).
    private class Store(ctx: Context) : SQLiteOpenHelper(ctx, "permanent_coin_grades.db", null, 3) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(SCHEMA)
            db.execSQL("CREATE INDEX settled_coin ON coin_events(mint,mode,lane,setup,at_ms DESC) WHERE managed_net IS NOT NULL")
            db.execSQL("CREATE TABLE imports (name TEXT PRIMARY KEY)")
            pathTable(db)
            changeTables9817(db)
        }
        private fun changeTables9817(db: SQLiteDatabase) {
            db.execSQL("CREATE INDEX IF NOT EXISTS coin_changed ON coin_events(changed_seq)")
            db.execSQL("CREATE TABLE IF NOT EXISTS export_mark(id INTEGER PRIMARY KEY CHECK(id=1), seq INTEGER NOT NULL)")
        }
        private fun pathTable(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS path_due(mint TEXT NOT NULL, at_ms INTEGER NOT NULL, outcome TEXT, PRIMARY KEY(mint,at_ms))")
            db.execSQL("CREATE INDEX IF NOT EXISTS path_pending ON path_due(at_ms) WHERE outcome IS NULL")
        }
        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
            if (old < 2) pathTable(db)
            // Rows from before 9817 carry 0 and leave in the first Save after the upgrade, once.
            if (old < 3) { db.execSQL("ALTER TABLE coin_events ADD COLUMN changed_seq INTEGER NOT NULL DEFAULT 0"); changeTables9817(db) }
        }
    }
    private val store by lazy { Store(requireNotNull(AATEApp.appContextOrNull()).applicationContext).apply { setWriteAheadLoggingEnabled(true) } }
    private val storeIdentity by lazy {
        val db = store.writableDatabase
        db.execSQL("CREATE TABLE IF NOT EXISTS store_identity(id INTEGER PRIMARY KEY CHECK(id=1), value TEXT NOT NULL)")
        db.execSQL("INSERT OR IGNORE INTO store_identity VALUES(1,lower(hex(randomblob(16))))")
        db.rawQuery("SELECT value FROM store_identity WHERE id=1", null).use { check(it.moveToFirst()); it.getString(0) }
    }
    @Volatile private var storeIdentity9320 = "NOT_LOADED"
    // V5.0.9322 — the identity closes its own bracket, as 9293 published it and the device restart check reads it
    // (ci/runtime_device_checks_8418: coinGradeStore[identity=<32 hex>]); 9320 put the queue counters inside the bracket and
    // every 9321 device report failed that check. The queue counters follow, unchanged.
    internal fun storeStatus() = "coinGradeStore[identity=$storeIdentity9320] gradeQueue9320{${queue.status()}}"

    private val queue = LosslessEventQueue9320<Event>(2048)
    /** Every write takes the next number inside [writes9817], so numbers commit in order and an export's top number has no gap below it. */
    private val writes9817 = Any()
    private val seq9817 by lazy {
        AtomicLong(store.writableDatabase.rawQuery("SELECT COALESCE(MAX(changed_seq),0) FROM coin_events", null)
            .use { check(it.moveToFirst()); it.getLong(0) })
    }
    @Volatile private var writer9320: Thread? = null
    private val started = AtomicBoolean()
    private val importing = AtomicBoolean()
    private val reads = object : LinkedHashMap<Key, Event>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Event>?) = size > 512
    }
    private fun fail() { runCatching { PipelineHealthCollector.labelInc("PERMANENT_COIN_GRADE_IO_FAILED_9286") } }
    private fun save(db: SQLiteDatabase, e: Event): Event {
        val k = e.key
        if (e.kind == "RECOVERED_CLOSE" && db.rawQuery("SELECT 1 FROM coin_events WHERE mint=? AND mode=? AND lane=? AND $PRIMARY_SETUP=? AND kind='FINALIZED' AND managed_net IS NOT NULL AND event_id=? LIMIT 1",
            arrayOf(k.mint,k.mode,k.lane,k.primary().setup,e.id)).use { it.moveToFirst() }) return e
        if (e.kind == "FINALIZED") {
            // A repeated publication of a pre-9293 composite setup is the same position.
            // Keep its original row and economics. An exact receipt can restore its exit trigger.
            db.rawQuery("""SELECT setup,at_ms,payload,observed_ms,managed_net FROM coin_events WHERE mint=? AND mode=? AND lane=? AND $PRIMARY_SETUP=?
                AND kind='FINALIZED' AND event_id=? AND managed_net IS NOT NULL LIMIT 1""",
                arrayOf(k.mint,k.mode,k.lane,k.primary().setup,e.id)).use { row ->
                if (row.moveToFirst()) {
                    var acceptedPayload = row.getString(2)
                    val original = JSONObject(acceptedPayload)
                    val incoming = JSONObject(e.payload)
                    val eventId = incoming.optString("economicEventId")
                    val trigger = incoming.optString("exitReason")
                    if (eventId.isNotBlank() && eventId == original.optString("economicEventId") &&
                        trigger.isNotBlank() && trigger != original.optString("exitReason") &&
                        com.lifecyclebot.engine.sell.ExitReason.values().none { it.name == trigger } &&
                        original.optString("exitReason") in setOf("HARD_STOP", "RUG_DRAIN", "UNKNOWN", "")) {
                        original.put("exitReason",trigger)
                        acceptedPayload = original.toString()
                        db.execSQL("""UPDATE coin_events SET payload=?,changed_seq=? WHERE mint=? AND mode=? AND lane=? AND setup=?
                            AND at_ms=? AND kind='FINALIZED' AND event_id=?""",
                            arrayOf(acceptedPayload,seq9817.incrementAndGet(),k.mint,k.mode,k.lane,row.getString(0),row.getLong(1),e.id))
                    }
                    // Publish the row SQLite retained, including its original clocks and economics.
                    return e.copy(key=k.copy(setup=row.getString(0)), at=row.getLong(1),
                        observed=row.getLong(3), payload=acceptedPayload, net=row.getDouble(4))
                }
            }
        }
        val args = arrayOf<Any?>(k.mint,k.mode,k.lane,k.setup,e.at,e.kind,e.id,e.observed,e.payload,e.net,seq9817.incrementAndGet())
        db.execSQL("INSERT OR IGNORE INTO coin_events(mint,mode,lane,setup,at_ms,kind,event_id,observed_ms,payload,managed_net,changed_seq) VALUES (?,?,?,?,?,?,?,?,?,?,?)", args)
        // A corrected, qualified path can resolve a previously unpriced horizon. A duplicate cannot demote it.
        if (e.net != null && (e.kind == "FINALIZED" || e.kind == "RECOVERED_CLOSE")) settled9961.add(k.mint)   // V5.0.9961 (R621)
        if (e.net != null) db.execSQL("UPDATE coin_events SET observed_ms=?,payload=?,managed_net=?,changed_seq=? WHERE mint=? AND mode=? AND lane=? AND setup=? AND at_ms=? AND kind=? AND event_id=? AND managed_net IS NULL",
            arrayOf(e.observed,e.payload,e.net,seq9817.incrementAndGet(),k.mint,k.mode,k.lane,k.setup,e.at,e.kind,e.id))
        return e
    }
    private fun publish(e: Event) {
        if (e.net == null || (e.kind != "FINALIZED" && e.kind != "RECOVERED_CLOSE")) return
        val key = e.key.primary()
        synchronized(reads) {
            val old = reads[key]
            if (old == null || e.observed > old.observed ||
                (e.observed == old.observed && (old.kind != "FINALIZED" || e.kind == "FINALIZED"))) {
                reads[key] = if (key == e.key) e else e.copy(key = key)
            }
        }
    }
    /** Available on the next evaluation after the first disk lookup. Current evidence always runs on a cold mint. */
    internal fun prior(key: Key, decisionMs: Long): Event? = synchronized(reads) {
        reads[key.primary()]?.takeIf { it.at < decisionMs && it.observed <= decisionMs }
    }
    private fun warm(db: SQLiteDatabase, e: Event) {
        val k = e.key.primary()
        if (k.setup.isBlank() || k.setup == "UNKNOWN" || k.mode == "UNKNOWN") return
        if (!maySettled9961(db, k.mint)) return
        db.rawQuery("""SELECT at_ms,observed_ms,managed_net,event_id,payload,kind FROM coin_events
            WHERE mint=? AND mode=? AND lane=? AND $PRIMARY_SETUP=? AND kind IN ('FINALIZED','RECOVERED_CLOSE') AND managed_net IS NOT NULL AND at_ms<? AND observed_ms<=?
            ORDER BY observed_ms DESC, (kind='FINALIZED') DESC, at_ms DESC LIMIT 1""", arrayOf(k.mint,k.mode,k.lane,k.setup,e.at.toString(),e.at.toString())).use {
            if (it.moveToFirst()) publish(Event(k,it.getLong(0),it.getString(5),it.getString(3),it.getLong(1),it.getString(4),it.getDouble(2)))
        }
    }
    /** Save an actual prior win and loss independently. This observation has no execution authority. */
    private fun recordComparableCases(db: SQLiteDatabase, decision: Event, detail: JSONObject) {
        val at = decision.at
        if (listOf("priceAt", "liqAt", "mcapAt").any { stamp ->
                val t = detail.optLong(stamp, 0L)
                t <= 0 || at - t !in 0L..5_000L
            }) return
        val k = decision.key.primary()
        val price = detail.optDouble("price")
        val liq = detail.optDouble("liqObserved")
        val cap = detail.optDouble("mcapObserved")
        val examples = LinkedHashMap<String, JSONObject>(2)
        db.rawQuery("""SELECT event_id,observed_ms,managed_net,payload FROM coin_events
            WHERE mint=? AND mode=? AND lane=? AND $PRIMARY_SETUP=? AND kind='FINALIZED' AND managed_net IS NOT NULL
              AND at_ms<? AND observed_ms<=? ORDER BY at_ms DESC,event_id LIMIT 32""",
            arrayOf(k.mint,k.mode,k.lane,k.setup,at.toString(),at.toString())).use { cursor ->
            while (cursor.moveToNext() && examples.size < 2) {
                val net = cursor.getDouble(2)
                val side = if (net > 0) "win" else if (net < 0) "loss" else continue
                if (side in examples) continue
                val old = JSONObject(cursor.getString(3))
                if (!com.lifecyclebot.engine.cortex.CortexCombiner9122.comparable(old, price, liq, cap)) continue
                examples[side] = JSONObject().put("positionId",cursor.getString(0)).put("settledAt",cursor.getLong(1))
                    .put("realizedPct",net).put("entryPrice",old.optDouble("entryPrice")).put("entryLiq",old.optDouble("entryLiq"))
                    .put("entryMcap",old.optDouble("entryMcap")).put("exitReason",old.optString("exitReason"))
            }
        }
        if (examples.isEmpty()) return
        val payload = JSONObject().put("price",price).put("liq",liq).put("mcap",cap)
            .put("purpose","OBSERVATION_ONLY").put("maxPriorPositions",32)
        for ((side, example) in examples) payload.put(side, example)
        save(db, decision.copy(kind="MATCHED_LIVE_CASES", observed=System.currentTimeMillis(), payload=payload.toString()))
    }

    /**
     * V5.0.9961 (R621) — 5.0.9955: this writer was 1.3 % of the app's CPU frames. Every coin heard and every decision asked
     * the table for the coin's settled lots, and almost every coin has none. The coins that have one are kept in a set outside
     * the heap (filled from the table once, then by every settled save); the rest are not asked. A table the set cannot be
     * filled from (a JVM test's mock) is asked every time, as before.
     */
    private val settled9961 = NativeKeySet9961("settledCoins9961")
    @Volatile private var settledState9961 = 0   // 0 not filled, 1 filled, 2 cannot be filled
    @Volatile private var settledDb9968: SQLiteDatabase? = null   // V5.0.9968: the set belongs to the store it was filled from
    private fun maySettled9961(db: SQLiteDatabase, mint: String): Boolean {
        if (settledDb9968 !== db) { settled9961.clear(); settledState9961 = 0; settledDb9968 = db }
        if (settledState9961 == 0) settledState9961 = try {
            db.rawQuery("SELECT DISTINCT mint FROM coin_events WHERE kind IN ('FINALIZED','RECOVERED_CLOSE') AND managed_net IS NOT NULL", null)
                .use { c -> while (c.moveToNext()) settled9961.add(c.getString(0)) }
            1
        } catch (_: Throwable) { 2 }
        return settledState9961 != 1 || settled9961.mayHold(mint)
    }

    private fun warmOnDiscovery(db: SQLiteDatabase, mint: String, at: Long) {
        if (!maySettled9961(db, mint)) return
        // Load the most recent finalized lots for this asset while its native inputs are being hydrated.
        db.rawQuery("""SELECT mode,lane,setup,at_ms,event_id,observed_ms,payload,managed_net,kind FROM coin_events
            WHERE mint=? AND kind IN ('FINALIZED','RECOVERED_CLOSE') AND managed_net IS NOT NULL AND at_ms<? AND observed_ms<=?
            ORDER BY at_ms DESC LIMIT 24""",arrayOf(mint,at.toString(),at.toString())).use { c ->
            while (c.moveToNext()) publish(Event(Key(mint,c.getString(0),c.getString(1),c.getString(2)),c.getLong(3),
                c.getString(8),c.getString(4),c.getLong(5),c.getString(6),c.getDouble(7)))
        }
    }

    /** Only the writer reaches this path; a commit and all dependent work precede a fence acknowledgement. */
    private fun persistAndProcess9320(batch: List<Event>) = synchronized(writes9817) {
        val db = store.writableDatabase
        storeIdentity9320 = storeIdentity
        val accepted = ArrayList<Event>(batch.size)
        db.beginTransaction()
        try {
            for (event in batch) accepted.add(if (event.fence == null) save(db,event) else event)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        for (e in accepted) {
            if (e.kind != "RECOVERED_CLOSE") publish(e)
            when (e.kind) {
                "HEARD" -> warmOnDiscovery(db,e.key.mint,e.at)
                "DECISION" -> {
                    warm(db,e)
                    if (e.key.mode == "LIVE") {
                        val detail = JSONObject(e.payload)
                        if (prior(e.key, e.at) != null) recordComparableCases(db, e, detail)
                        if (detail.optString("terminal") == "REFUSE") {
                            val door = PerCoinTruth9256.priorDoorWouldStandAside9290(detail.optString("reason"))
                            if (door != null) save(db, e.copy(kind="DOOR_REPLAY", id=door,
                                observed=System.currentTimeMillis(), payload=JSONObject().put("door",door)
                                    .put("actual","REFUSED").put("priorPolicyAtReview","STANDS_ASIDE").toString()))
                        }
                    }
                }
            }
            e.fence?.countDown()
        }
    }

    fun start() {
        if (AATEApp.appContextOrNull() == null) return
        if (started.compareAndSet(false,true)) {
            val worker = Thread({
                val batch = ArrayList<Event>(128)
                // Process lifetime owner: stopping a scanner must not discard its already submitted receipts.
                while (true) {
                    try {
                        if (batch.isEmpty()) { batch.add(queue.take()); queue.drainTo(batch,127) }
                        persistAndProcess9320(batch)
                        batch.clear()
                    } catch (_: InterruptedException) {
                        // An interrupt neither acknowledges nor clears the retained batch.
                    } catch (_: Exception) {
                        fail()
                        try { Thread.sleep(1000) } catch (_: InterruptedException) { }
                    }
                }
            }, "coin-grade-writer").apply { isDaemon = true }
            writer9320 = worker
            try { worker.start() } catch (error: Throwable) {
                writer9320 = null; started.set(false); throw error
            }
        }
    }
    internal fun note(e: Event) {
        if (e.key.mint.isBlank() || e.at <= 0 || AATEApp.appContextOrNull() == null) return
        start()
        // Reentrant derived work stays on the storage owner; it must never wait behind its own full queue.
        if (Thread.currentThread() === writer9320) { persistAndProcess9320(listOf(e)); return }
        // Every accepted event follows the same save/publication/HEARD/DECISION path. No producer-side SQLite.
        queue.put(e)
    }
    /** Only explicit, signed-off gate exemptions may be replayed. A refusal mention is not a waiver. */
    private val CLEARED_DOORS_9728 = Regex("""(?:^|[ ;|,])(?:stoodAside|passed|advisory)=([A-Z0-9_@]+)(?=$|[ ;|,])""")
    internal fun clearedDoors(reason: String): org.json.JSONArray {
        val found = org.json.JSONArray()
        for (match in CLEARED_DOORS_9728.findAll(reason))
            found.put(match.groupValues[1])
        return found
    }

    fun decision(mint: String, lane: String, setup: String?, mode: String, at: Long, kind: String,
                 id: String = "", detail: JSONObject) {
        note(Event(Key(mint,mode,lane,setup?.ifBlank { "UNKNOWN" } ?: "UNKNOWN"),at,kind,id,at,detail.toString()))
    }
    /** A modeled exit can train a lane only for that lane's recorded design and horizon. */
    internal fun modeledNet9290(row: JSONObject): Double? {
        val quality = ResearchEvidence9043.read9043(row).quality
        if (quality !in setOf(ResearchEvidence9043.Quality.PRICED, ResearchEvidence9043.Quality.UNPRICED) ||
            ResearchRows8877.underObserved9191(row.optJSONObject("diag8891")?.optInt("accepted", -1) ?: -1)) return null
        val exit = row.optJSONObject("laneExit9077") ?: return null
        val design = LaneGrade9077.DESIGNS_9077[row.optString("lane").uppercase()] ?: return null
        if (row.optLong("horizonMs") != LaneGrade9077.recordHorizonMs9077(design.holdMs) ||
            exit.optString("design") != design.tag() || exit.optInt("basis9286") != 1 ||
            !PathCompletion9308.acceptsLaneExit(row, exit, design.holdMs) ||
            exit.optString("kind") !in setOf("SL","TRAIL","DEAD","TIME","TP") ||
            !row.optDouble("cost").let { it.isFinite() && it >= 0.0 }) return null
        return exit.optDouble("net").takeIf { it.isFinite() }?.let { RobustLabelRead8185.clampLabel8187(it) }
    }

    internal fun outcome(row: JSONObject, observed: Long): Event? {
        val asset9472 = ResearchAsset9085.identity(row)
        val mint = asset9472.ifBlank { row.optString("mint") }; val lane = row.optString("lane")
        val at = row.optLong("t"); val h = row.optLong("horizonMs")
        if (mint.isBlank() || lane.isBlank() || at <= 0 || h <= 0 || observed < at) return null
        val p = row.optJSONObject("precursor9049")?.takeIf { it.optString("assetId") == mint && it.optString("lane") == lane && it.optLong("atMs") == at }
        val key = Key(mint,p?.optString("mode9286")?.takeIf { it in setOf("PAPER","LIVE","SHADOW") } ?: "UNKNOWN",lane,row.optString("setup").ifBlank { "UNKNOWN" })
        val body = JSONObject()
        for (field in listOf("admitted","stage","reason","cost","net","gross","peakPct","minPct","liq","mcap","age","quality9043","verdict9075","laneExit9077","pred","v3")) {
            if (row.has(field)) body.put(field,row.get(field))
        }
        val exit = row.optJSONObject("laneExit9077")
        val accepted = row.optJSONObject("diag8891")?.optInt("accepted",-1) ?: -1
        val valid = ResearchEvidence9043.read9043(row).net.isFinite() && !ResearchRows8877.underObserved9191(accepted)
        body.put("validEndpoint",valid)
        // The later endpoint and an independently witnessed earlier managed exit have different observation clocks.
        // NO_PRICE at the endpoint cannot erase either a prior stop loss or a prior target; quality/coverage still bind.
        val managedValid = modeledNet9290(row) != null && exit != null &&
            exit.optLong("witnessMs9308", Long.MAX_VALUE) <= observed
        body.put("validManaged9308", managedValid)
        // Keep the full observation, including unknown and repeat attempts. No endpoint substitution.
        if (asset9472 != row.optString("mint")) body.put("storedMint9472", row.optString("mint"))
        SetupContext9472.from(row, asset9472, managedValid)?.let { body.put("setupContext9472", it) }
        val net = if (managedValid) exit?.optDouble("net")?.takeIf { it.isFinite() } else null
        return Event(key,at,"HORIZON",h.toString(),observed,body.toString(),net)
    }
    fun importRetained(source: File) {
        if (!source.isFile || AATEApp.appContextOrNull() == null || !importing.compareAndSet(false,true)) return
        Thread({
            try {
                val db = store.writableDatabase
                if (db.rawQuery("SELECT 1 FROM imports WHERE name='research8877'",null).use { it.moveToFirst() }) return@Thread
                val batch = ArrayList<Event>(128)
                fun flush() = synchronized(writes9817) {
                    db.beginTransaction()
                    try { batch.forEach { save(db,it) }; db.setTransactionSuccessful() } finally { db.endTransaction() }
                    batch.clear()
                }
                source.useLines { lines -> lines.forEach { line ->
                    val row = try { ResearchRow9729.of(line) } catch (_: org.json.JSONException) { null }
                    if (row != null) outcome(row,System.currentTimeMillis())?.let { e ->
                        batch.add(e)
                        row.optJSONObject("precursor9049")?.takeIf { it.optString("assetId") == e.key.mint &&
                            it.optString("lane") == e.key.lane && it.optLong("atMs") == e.at }?.let { frozen ->
                            batch.add(Event(e.key,e.at,"FROZEN_INPUTS","",e.at,frozen.toString()))
                        }
                    }
                    if (batch.size >= 128) flush()
                } }
                if (batch.isNotEmpty()) flush()
                db.execSQL("INSERT OR IGNORE INTO imports VALUES ('research8877')")
            } catch (_: Exception) { fail() } finally { importing.set(false) }
        },"coin-grade-history").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }
    // Called from the dataset writer. The insert commits before it acknowledges the decision.
    internal fun owePath(mint: String, at: Long) = changePath9318 {
        store.writableDatabase.execSQL("INSERT OR IGNORE INTO path_due(mint,at_ms) VALUES(?,?)", arrayOf(mint, at))
    }

    internal fun pendingPaths(cutoff: Long): List<Pair<String, Long>> = buildList {
        store.readableDatabase.rawQuery("SELECT mint,at_ms FROM path_due WHERE outcome IS NULL AND at_ms<=? ORDER BY at_ms LIMIT 128",
            arrayOf(cutoff.toString())).use { c -> while (c.moveToNext()) add(c.getString(0) to c.getLong(1)) }
    }

    internal const val PATH_PENDING_SAMPLE_LIMIT9318 = 20_000
    private val pathPendingRevision9318 = AtomicLong()
    private val pathWrites9318 = AtomicInteger()
    internal fun pendingPathSampleCurrent9318(revision: Long): Boolean =
        pathWrites9318.get() == 0 && revision == pathPendingRevision9318.get()
    internal data class PendingPathCount9318(val observed: Int, val exact: Boolean, val revision: Long)

    // Invalidate before SQL can commit, and again on completion. A sample overlapping either a successful,
    // failed or no-op write stays unknown until a later read; neither reports nor writers wait on a sample.
    private inline fun changePath9318(write: () -> Unit) {
        pathWrites9318.incrementAndGet()
        pathPendingRevision9318.incrementAndGet()
        try { write() } finally {
            pathPendingRevision9318.incrementAndGet()
            pathWrites9318.decrementAndGet()
        }
    }

    /**
     * IO worker only. Count the durable obligations, including those not due yet, from one SQLite snapshot.
     * The existing partial index supplies at most limit + 1 keys; no mint or outcome is deserialized. A capped
     * result is a lower bound, never an exact population or a difference between process callback counters.
     */
    internal fun pendingPathCount9318(): PendingPathCount9318 {
        val revision = pathPendingRevision9318.get()
        return store.readableDatabase.rawQuery("""SELECT COUNT(*) FROM
            (SELECT at_ms FROM path_due WHERE outcome IS NULL ORDER BY at_ms LIMIT ?)""",
            arrayOf((PATH_PENDING_SAMPLE_LIMIT9318 + 1).toString())).use { c ->
            check(c.moveToFirst()) { "Pending path count unavailable" }
            val observed = c.getInt(0)
            check(observed in 0..PATH_PENDING_SAMPLE_LIMIT9318 + 1) { "Invalid pending path count" }
            PendingPathCount9318(observed, observed <= PATH_PENDING_SAMPLE_LIMIT9318, revision)
        }
    }

    internal fun settlePath(mint: String, at: Long, line: String) = changePath9318 {
        store.writableDatabase.execSQL("UPDATE path_due SET outcome=? WHERE mint=? AND at_ms=? AND outcome IS NULL", arrayOf(line, mint, at))
    }

    internal fun exportPaths(out: java.io.BufferedWriter) {
        store.readableDatabase.rawQuery("SELECT outcome FROM path_due WHERE outcome IS NOT NULL AND outcome<>'' ORDER BY at_ms,mint", null)
            .use { c -> while (c.moveToNext()) out.appendLine(c.getString(0)) }
    }

    // Each payload was serialized to compact JSON at insertion. Copy the stored object into
    // its envelope directly so a large frozen decision never materializes a second object tree.
    internal fun writeGradeRow(out: java.io.Writer, key: Key, at: Long, kind: String, id: String,
                               observed: Long, detail: CharArray, length: Int) {
        out.write("{\"mint\":")
        out.write(JSONObject.quote(key.mint))
        out.write(",\"mode\":")
        out.write(JSONObject.quote(key.mode))
        out.write(",\"lane\":")
        out.write(JSONObject.quote(key.lane))
        out.write(",\"setup\":")
        out.write(JSONObject.quote(key.setup))
        out.write(",\"at_ms\":")
        out.write(at.toString())
        out.write(",\"kind\":")
        out.write(JSONObject.quote(kind))
        out.write(",\"event_id\":")
        out.write(JSONObject.quote(id))
        out.write(",\"observed_ms\":")
        out.write(observed.toString())
        out.write(",\"detail\":")
        out.write(detail, 0, length)
        out.write("}\n")
    }

    /** V5.0.9817 (R275): one Save's rows, numbered [fromSeq] (exclusive) to [toSeq] (inclusive) of store [store]. */
    data class Export9817(val file: File, val store: String, val fromSeq: Long, val toSeq: Long, val rows: Long)

    /** The rows written or changed since the last Save that landed, then every journal row. Call [exported9817] once the file is saved. */
    fun export(ctx: Context): Export9817 {
        start()
        val fence = java.util.concurrent.CountDownLatch(1)
        check(queue.offer(Event(Key("","","",""),0,"","",0,"",fence = fence),10,java.util.concurrent.TimeUnit.SECONDS)
            && fence.await(15,java.util.concurrent.TimeUnit.SECONDS)) { "Coin grade writer has pending records" }
        val db = store.readableDatabase
        val from = db.rawQuery("SELECT seq FROM export_mark WHERE id=1", null).use { if (it.moveToFirst()) it.getLong(0) else -1L }
        // No write holds a number below the top one uncommitted while [writes9817] is held.
        val to = synchronized(writes9817) { seq9817.get() }
        val file = File.createTempFile("coin_grades_",".jsonl",ctx.cacheDir)
        try {
            var rows = 0L
            file.bufferedWriter().use { out ->
                out.write("{\"kind\":\"EXPORT_RANGE_9817\",\"store\":")
                out.write(JSONObject.quote(storeIdentity))
                out.write(",\"afterSeq\":$from,\"throughSeq\":$to}\n")
                db.rawQuery("SELECT mint,mode,lane,setup,at_ms,kind,event_id,observed_ms,payload FROM coin_events WHERE changed_seq>? AND changed_seq<=? ORDER BY changed_seq",
                    arrayOf(from.toString(), to.toString())).use { c ->
                    val detail = CharArrayBuffer(4096)
                    while (c.moveToNext()) {
                        c.copyStringToBuffer(8, detail)
                        val key = Key(c.getString(0), c.getString(1), c.getString(2), c.getString(3))
                        writeGradeRow(out, key, c.getLong(4), c.getString(5), c.getString(6), c.getLong(7),
                            detail.data, detail.sizeCopied)
                        rows++
                    }
                }
                com.lifecyclebot.engine.TradeHistoryStore.exportCoinReceipts9286(out)
            }
            return Export9817(file, storeIdentity, from, to, rows)
        } catch (error: Exception) { file.delete(); throw error }
    }

    /** The next Save starts after [done]'s top number. A Save that did not land leaves the mark where it was. */
    fun exported9817(done: Export9817) {
        store.writableDatabase.execSQL("INSERT OR REPLACE INTO export_mark(id,seq) VALUES(1,?)", arrayOf<Any>(done.toSeq))
    }
}
