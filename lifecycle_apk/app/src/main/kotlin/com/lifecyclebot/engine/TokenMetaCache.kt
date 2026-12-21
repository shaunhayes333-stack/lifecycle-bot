package com.lifecyclebot.engine

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.9.948 — TokenMetaCache.
 *
 * Persistent disk-backed metadata cache for tokens the bot has seen
 * before. Survives APK restarts so the bot doesn't re-pay (CU + latency)
 * to rediscover pool addresses, symbols, logo URLs, creation timestamps,
 * and slow-moving snapshots like liquidity / mcap on warm boot.
 *
 * Hot read path goes through an in-memory ConcurrentHashMap. Writes are
 * batched into SQLite by a background flush every 60s + on shutdown.
 * Best-effort: a miss/failure NEVER blocks the hot scanner loop.
 *
 * Doctrine: #20 (architectural contract — never gate execution),
 * #87.13 (bot staying alive). No paid endpoint is ever called from here.
 */
class TokenMetaCache private constructor(ctx: Context) :
    SQLiteOpenHelper(ctx.applicationContext, DB_NAME, null, DB_VERSION) {

    data class Entry(
        val mint: String,
        var symbol: String = "",
        var name: String = "",
        var pairAddress: String = "",
        var pairUrl: String = "",
        var logoUrl: String = "",
        var lastPriceSource: String = "",
        var lastPricePoolAddr: String = "",
        var lastPriceDex: String = "",
        var lastPrice: Double = 0.0,
        var lastMcap: Double = 0.0,
        var lastLiquidityUsd: Double = 0.0,
        var lastFdv: Double = 0.0,
        var creationTimeMs: Long = 0L,
        var firstSeenMs: Long = 0L,
        var lastSeenMs: Long = 0L,
        var hitCount: Long = 0L,
        // V5.0.6908 §EVERYTHING_NEEDED_FOR_PROPER_PRICE_TRACKING.
        // Token decimals are not cosmetic metadata — they are the unit in
        // which every price is denominated. OpenPnlSanity's §6701
        // decimal-scale discontinuity guard (the authority that catches a
        // raw-vs-UI token pricing mismatch, i.e. a mark that jumped by
        // 10^decimals) takes tokenDecimals as input, and when it is absent
        // it degrades to GUESSING 6 or 9 and only for sub-micro entries.
        // A token restored from archive with no decimals therefore arrives
        // with the unit guard weakened. Archive it like the mint address:
        // once known, never re-fetched, and shared across the hive.
        var decimals: Int = -1,
        // V5.0.7069 §SUPPLY_IS_THE_LINK_BETWEEN_PRICE_AND_MARKET_CAP.
        //
        // Without this field price and market cap are two unrelated numbers
        // and neither can check the other, which is how a 2.47x price move
        // against a DEAD FLAT market cap was even representable. Supply is
        // what ties them: mcap = price x supply, always, by definition.
        //
        // Captured once from the first observation that carries both, and
        // treated as immutable afterwards exactly like `decimals` — an SPL
        // mint's supply does not drift, so a later disagreement is a DATA
        // FAULT to surface rather than a new value to accept.
        var supplyTokens: Double = 0.0,
        var supplyCapturedAtMs: Long = 0L,
        // V5.0.6908 §ARCHIVED_UNTIL_INTERACTED_WITH_AGAIN.
        // Wallclock of the last time AATE actually executed against this
        // mint (buy/sell/partial), as opposed to merely observing it in a
        // scan. Retention is keyed on interaction, not on scan recency:
        // pruneStale and evictColdSoft both filter purely on lastSeenMs and
        // hitCount, so a token the bot traded and then stopped scanning was
        // eligible for deletion in 7 days — taking its pool address, dex,
        // decimals and creation time with it, and forcing a full rebuild
        // (and a fresh provider spend) if the bot ever touched it again.
        var lastInteractedMs: Long = 0L,
        // V5.0.8418 §A_STORED_BIRTH_CARRIES_ITS_PROOF. 1 = creationTimeMs is the block time of the transaction that ran
        // InitializeMint / InitializeMint2 on this mint (TokenBirthHydrator7441). 0 = anything else — a row written under
        // the old rule (oldest signature the node kept), a pump.fun created_timestamp, a create frame, a hive import. An
        // unproven stored birth is read back as a lower bound only (StoredBirth8418) and its proof is re-verified.
        var birthProof8418: Int = 0,
    )

    private val live = ConcurrentHashMap<String, Entry>(8192)
    private val dirty = ConcurrentHashMap.newKeySet<String>()
    private val flushing7863 = ConcurrentHashMap.newKeySet<String>()
    private val writeLock = Any()
    private val loaded = AtomicBoolean(false)
    private val totalReadHits = AtomicLong(0L)
    private val totalReadMisses = AtomicLong(0L)
    private val totalWrites = AtomicLong(0L)

    // V5.0.7483 — completeness counts are expensive O(liveRows) report data.
    // Cache them by metadata revision; hot counters remain live.
    private val metaCompletenessRevision7483 = AtomicLong(0L)
    private data class Completeness7483(
        val revision: Long,
        val liveRows: Int,
        val decimalsKnown: Int,
        val interactedRows: Int,
        val pairAddressKnown: Int,
    )
    private val completenessCache7483 = java.util.concurrent.atomic.AtomicReference<Completeness7483?>(null)

    private fun bumpCompletenessRevision7483() {
        metaCompletenessRevision7483.incrementAndGet()
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        try { db.enableWriteAheadLogging() } catch (_: Throwable) {}
        try { db.execSQL("PRAGMA busy_timeout = 3000;") } catch (_: Throwable) {}
        try { db.execSQL("PRAGMA synchronous = NORMAL;") } catch (_: Throwable) {}
        try { db.execSQL("PRAGMA temp_store = MEMORY;") } catch (_: Throwable) {}
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS token_meta (" +
                "mint TEXT PRIMARY KEY," +
                "symbol TEXT NOT NULL DEFAULT ''," +
                "name TEXT NOT NULL DEFAULT ''," +
                "pair_address TEXT NOT NULL DEFAULT ''," +
                "pair_url TEXT NOT NULL DEFAULT ''," +
                "logo_url TEXT NOT NULL DEFAULT ''," +
                "last_price_source TEXT NOT NULL DEFAULT ''," +
                "last_price_pool_addr TEXT NOT NULL DEFAULT ''," +
                "last_price_dex TEXT NOT NULL DEFAULT ''," +
                "last_price REAL NOT NULL DEFAULT 0," +
                "last_mcap REAL NOT NULL DEFAULT 0," +
                "last_liquidity_usd REAL NOT NULL DEFAULT 0," +
                "last_fdv REAL NOT NULL DEFAULT 0," +
                "creation_time_ms INTEGER NOT NULL DEFAULT 0," +
                "first_seen_ms INTEGER NOT NULL DEFAULT 0," +
                "last_seen_ms INTEGER NOT NULL DEFAULT 0," +
                "hit_count INTEGER NOT NULL DEFAULT 0," +
                "decimals INTEGER NOT NULL DEFAULT -1," +
                "last_interacted_ms INTEGER NOT NULL DEFAULT 0," +
                // V5.0.7217 §THE_COLUMNS_EXISTED_IN_THE_MIGRATION_AND_NOWHERE_ELSE.
                //
                // V5.0.7069 added supply_tokens / supply_captured_ms to the
                // ALTER list in onUpgrade, to the flush INSERT and to the
                // warmStart SELECT — but NOT here, and it did not bump
                // DB_VERSION. So any device whose database was created fresh
                // while DB_VERSION was already 3 ran onCreate, got a table
                // without these two columns, and can never run onUpgrade
                // (3 -> 3 is not an upgrade). The columns are then permanently
                // absent and EVERY flush throws.
                //
                // That is not hypothetical. The counter 7215 added found it on
                // the first live run, which is the entire reason that counter
                // exists:
                //
                //   TOKEN_META_FLUSH_FAILED_7215  rows=2507 dirtyAfterRequeue=2507
                //     err=table token_meta has no column named supply_tokens
                //         (code 1 SQLITE_ERROR[1]) ... while compiling:
                //         INSERT OR REPLACE INTO token_meta(...)
                //
                // Every consequence in the same snapshot follows from it:
                // dirty rows 2501 of 2501, total writes 39, decimals known
                // 5.6%, pair addr known 1.6%, read hits 10 against 183 misses.
                // The archive has never once survived a restart on this
                // device, so the app has been re-earning every pool address
                // and every decimals value from providers, every session,
                // since 7069 shipped.
                //
                // onCreate now declares them, and DB_VERSION goes to 4 so the
                // databases already stuck at 3 get the ALTERs. Both halves are
                // needed: the schema for new installs, the version bump for
                // the broken ones.
                "supply_tokens REAL NOT NULL DEFAULT 0," +
                "supply_captured_ms INTEGER NOT NULL DEFAULT 0," +
                // V5.0.8418 — additive: an existing row reads 0 (unproven), never a fabricated proof.
                "birth_proof_8418 INTEGER NOT NULL DEFAULT 0" +
                ");"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_meta_last_seen ON token_meta(last_seen_ms DESC);")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_meta_hit_count ON token_meta(hit_count DESC);")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_meta_interacted ON token_meta(last_interacted_ms DESC);")
        // Match the existing warm-start priority exactly. An index on interacted alone
        // cannot serve the leading expression and forced a full archive scan/sort.
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_meta_warm_start_9325 ON token_meta(" +
            "(last_interacted_ms > 0) DESC,last_interacted_ms DESC,last_seen_ms DESC);")
    }

    /**
     * V5.0.6908 §THE_ARCHIVE_MUST_SURVIVE_ITS_OWN_SCHEMA_CHANGES.
     *
     * This used to be `DROP TABLE token_meta; onCreate(db)` — every single
     * DB_VERSION bump silently destroyed the entire accumulated token
     * archive. That is the exact opposite of a durable store that "saves
     * data rebuilding across the hive": the first schema change threw away
     * every pool address, dex, creation time and pair URL the fleet had ever
     * paid a provider call to learn, and the bot then re-earned all of it
     * from scratch at full CU + latency cost.
     *
     * Additive-only migration, the same pattern CollectiveSchema already
     * uses for the hive-side table. Each statement is idempotent and each is
     * tried independently, so a column that already exists (or a partially
     * applied prior upgrade) cannot abort the rest of the migration and
     * cannot cost us the table.
     */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        val additive = listOf(
            "ALTER TABLE token_meta ADD COLUMN decimals INTEGER NOT NULL DEFAULT -1",
            "ALTER TABLE token_meta ADD COLUMN last_interacted_ms INTEGER NOT NULL DEFAULT 0",
            // V5.0.7069 — supply, so price and market cap can verify each other.
            "ALTER TABLE token_meta ADD COLUMN supply_tokens REAL NOT NULL DEFAULT 0",
            "ALTER TABLE token_meta ADD COLUMN supply_captured_ms INTEGER NOT NULL DEFAULT 0",
            // V5.0.8418 — the stored birth's proof; existing rows default to 0 = unproven (re-verified, never deleted).
            "ALTER TABLE token_meta ADD COLUMN birth_proof_8418 INTEGER NOT NULL DEFAULT 0",
        )
        var applied = 0
        for (stmt in additive) {
            try { db.execSQL(stmt); applied++ } catch (_: Throwable) { /* already present */ }
        }
        // Index creation must follow additive columns: old archives did not yet have
        // last_interacted_ms, so running onCreate first aborted those upgrades.
        onCreate(db) // CREATE TABLE IF NOT EXISTS; never removes an archived row
        ErrorLogger.info(
            TAG,
            "onUpgrade $oldVersion->$newVersion applied=$applied/${additive.size} additive columns; archive preserved",
        )
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // A downgrade must not destroy the archive either. Newer columns are
        // simply unread by older code; SQLiteOpenHelper's default behaviour
        // here is to throw, which would make the store unopenable.
        ErrorLogger.warn(TAG, "onDowngrade $oldVersion->$newVersion ignored; archive preserved")
    }

    /**
     * Bulk-load the persistent table into memory. Idempotent — only the
     * first call does work. Returns number of rows hydrated.
     */
    // V5.0.7979 — the archive lives on the device; memory holds only the working set.
    // 5.0.7976 kept every row resident (27,651 rows, warmStart up to 50,000, eviction only of
    // rows hit < 3 times) and the process died of OutOfMemoryError after ~3 h. Boot now loads the
    // MEMORY_ROWS_7979 most relevant rows; a miss reads the row back from SQLite off the hot path.
    fun warmStart(maxRows: Int = MEMORY_ROWS_7979): Int {
        if (!loaded.compareAndSet(false, true)) return live.size
        var hydrated = 0
        try {
            val db = readableDatabase
            db.rawQuery(
                "SELECT mint, symbol, name, pair_address, pair_url, logo_url, " +
                    "last_price_source, last_price_pool_addr, last_price_dex, " +
                    "last_price, last_mcap, last_liquidity_usd, last_fdv, " +
                    "creation_time_ms, first_seen_ms, last_seen_ms, hit_count, " +
                    "decimals, last_interacted_ms, supply_tokens, supply_captured_ms, birth_proof_8418 " +
                    // V5.0.6908 — interacted rows load first and are never
                    // truncated by the row cap: a token the bot actually traded
                    // is the one whose archived pool/dex/decimals we most need
                    // back, and it is exactly the row that stops being scanned
                    // and so sorts last under lastSeenMs alone.
                    "FROM token_meta ORDER BY (last_interacted_ms > 0) DESC, " +
                    "last_interacted_ms DESC, last_seen_ms DESC LIMIT ?",
                arrayOf(maxRows.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val mint = com.lifecyclebot.data.CanonicalMint.normalize(c.getString(0) ?: continue)
                    if (mint.isEmpty()) continue
                    // V5.0.7215 §WRITE_THEN_SAME_MINT_READ_MUST_HIT.
                    //
                    // Operator directive #6 names this invariant, and the
                    // 5.0.7212 snapshot fails it outright: 4818 live rows, 0
                    // read hits, 175 read misses. `register` and `lookup` both
                    // key on CanonicalMint.normalize(mint); this hydration path
                    // did NOT — it keyed `live` on the raw DB string. Rows
                    // written before the normalizer existed (the table survives
                    // DB_VERSION 1 -> 3 because onUpgrade migrates additively
                    // rather than dropping) therefore come back under a key no
                    // normalized lookup can ever reach. The row is present, in
                    // memory, holding the decimals and pair address the app is
                    // re-earning from providers every cycle, and unreachable.
                    //
                    // Normalize on the way in so all three paths agree, and
                    // count the disagreement rather than silently repairing it:
                    // a non-trivial count means the archive on this device was
                    // partly unreadable until now.
                    val keyMint7215 = com.lifecyclebot.data.CanonicalMint.normalize(mint)
                    if (keyMint7215.isEmpty()) continue
                    if (keyMint7215 != mint) {
                        try { PipelineHealthCollector.labelInc("TOKEN_META_KEY_RENORMALIZED_ON_WARMSTART_7215") } catch (_: Throwable) {}
                    }
                    val e = Entry(
                        mint = keyMint7215,
                        symbol = c.getString(1) ?: "",
                        name = c.getString(2) ?: "",
                        pairAddress = c.getString(3) ?: "",
                        pairUrl = c.getString(4) ?: "",
                        logoUrl = c.getString(5) ?: "",
                        lastPriceSource = c.getString(6) ?: "",
                        lastPricePoolAddr = c.getString(7) ?: "",
                        lastPriceDex = c.getString(8) ?: "",
                        lastPrice = c.getDouble(9),
                        lastMcap = c.getDouble(10),
                        lastLiquidityUsd = c.getDouble(11),
                        lastFdv = c.getDouble(12),
                        creationTimeMs = c.getLong(13),
                        firstSeenMs = c.getLong(14),
                        lastSeenMs = c.getLong(15),
                        hitCount = c.getLong(16),
                        decimals = c.getInt(17),
                        lastInteractedMs = c.getLong(18),
                        supplyTokens = c.getDouble(19),
                        supplyCapturedAtMs = c.getLong(20),
                        birthProof8418 = c.getInt(21),
                    )
                    live.putIfAbsent(keyMint7215, e)
                    com.lifecyclebot.engine.truth.StoredBirth8418.onLoaded8418(keyMint7215, e.creationTimeMs, e.birthProof8418)   // V5.0.8418
                    hydrated++
                }
            }
            if (hydrated > 0) bumpCompletenessRevision7483()
            ErrorLogger.info(TAG, "warmStart hydrated $hydrated rows from disk")
        } catch (t: Throwable) {
            ErrorLogger.warn(TAG, "warmStart failed: ${t.message}")
        }
        return hydrated
    }

    /** Hot path read. Returns null on miss. Never touches disk (a miss queues a background disk read). */
    fun lookup(mint: String): Entry? {
        val key = com.lifecyclebot.data.CanonicalMint.normalize(mint)
        if (key.isEmpty()) return null
        val hit = live[key]
        if (hit != null) { totalReadHits.incrementAndGet(); return hit }
        totalReadMisses.incrementAndGet()
        requestDiskLoad7979(key)
        return null
    }

    /** V5.0.8559 — is the mint's row in memory now (never a disk read, never a new row)? The store's archive refresh only
     *  updates resident rows: creating one per fact-written mint grew the working set to 20k rows and the process died. */
    fun resident8559(mint: String): Boolean = live.containsKey(com.lifecyclebot.data.CanonicalMint.normalize(mint))

    private val diskLoadsInFlight7979 = ConcurrentHashMap.newKeySet<String>()
    private val diskLoads7979 = AtomicLong(0L)
    private val diskLoader7979 = java.util.concurrent.ThreadPoolExecutor(
        1, 1, 30L, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue<Runnable>(256),
        java.util.concurrent.ThreadFactory { r -> Thread(r, "TokenMetaCache-disk-7979").apply { isDaemon = true } },
        // Superseded by V5.0.9311: a silently discarded load kept its mint in flight forever.
        // The existing rejection catch releases the claim so the next lookup can retry.
        java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    private fun requestDiskLoad7979(key: String) {
        if (!diskLoadsInFlight7979.add(key)) return
        // The worker or failed submission owns cleanup, never both. A cancelled task already
        // dequeued by another worker must not read or release a later request's mint claim.
        val pending9311 = AtomicBoolean(true)
        val loadTask9311 = Runnable {
                if (!pending9311.compareAndSet(true, false)) return@Runnable
                try {
                    readableDatabase.rawQuery(
                        "SELECT mint, symbol, name, pair_address, pair_url, logo_url, " +
                            "last_price_source, last_price_pool_addr, last_price_dex, " +
                            "last_price, last_mcap, last_liquidity_usd, last_fdv, " +
                            "creation_time_ms, first_seen_ms, last_seen_ms, hit_count, " +
                            "decimals, last_interacted_ms, supply_tokens, supply_captured_ms, birth_proof_8418 " +
                            "FROM token_meta WHERE mint = ? LIMIT 1",
                        arrayOf(key),
                    ).use { c ->
                        if (c.moveToNext()) {
                            live.putIfAbsent(key, Entry(
                                mint = key,
                                symbol = c.getString(1) ?: "", name = c.getString(2) ?: "",
                                pairAddress = c.getString(3) ?: "", pairUrl = c.getString(4) ?: "", logoUrl = c.getString(5) ?: "",
                                lastPriceSource = c.getString(6) ?: "", lastPricePoolAddr = c.getString(7) ?: "", lastPriceDex = c.getString(8) ?: "",
                                lastPrice = c.getDouble(9), lastMcap = c.getDouble(10), lastLiquidityUsd = c.getDouble(11), lastFdv = c.getDouble(12),
                                creationTimeMs = c.getLong(13), firstSeenMs = c.getLong(14), lastSeenMs = c.getLong(15), hitCount = c.getLong(16),
                                decimals = c.getInt(17), lastInteractedMs = c.getLong(18), supplyTokens = c.getDouble(19), supplyCapturedAtMs = c.getLong(20),
                                birthProof8418 = c.getInt(21),
                            ))
                            com.lifecyclebot.engine.truth.StoredBirth8418.onLoaded8418(key, c.getLong(13), c.getInt(21))   // V5.0.8418
                            diskLoads7979.incrementAndGet()
                        }
                    }
                } catch (_: Throwable) {
                } finally { diskLoadsInFlight7979.remove(key) }
        }
        try { diskLoader7979.execute(loadTask9311) } catch (_: Throwable) {
            if (pending9311.compareAndSet(true, false)) {
                diskLoader7979.remove(loadTask9311)
                diskLoadsInFlight7979.remove(key)
            }
        }
    }

    /**
     * V5.0.7979 — bound the memory working set: persisted, unmodified rows beyond [cap] leave
     * memory least-recently-seen first (they stay on disk and reload on the next lookup).
     * Rows the bot traded in the last 24 h stay resident.
     */
    @Synchronized
    fun evictToMemoryCap7979(cap: Int = MEMORY_ROWS_7979): Int {
        val excess = (live.size - cap).coerceAtLeast(0)
        if (excess == 0) return 0
        val keepTradedAfter = System.currentTimeMillis() - 24L * 3_600_000L
        val victims = live.values.asSequence().filter {
            it.mint !in dirty && it.mint !in flushing7863 && it.lastInteractedMs < keepTradedAfter
        }.sortedBy { maxOf(it.lastSeenMs, it.lastInteractedMs) }.take(excess).map { it.mint }.toList()
        victims.forEach { live.remove(it) }
        if (victims.isNotEmpty()) bumpCompletenessRevision7483()
        return victims.size
    }

    fun diskLoads7979(): Long = diskLoads7979.get()

    /**
     * Register a snapshot. Cheap — writes only to memory + marks dirty.
     * Null/blank fields are IGNORED so partial updates don't stomp richer
     * data from prior sources.
     */
    @Synchronized
    fun register(
        mint: String,
        symbol: String? = null,
        name: String? = null,
        pairAddress: String? = null,
        pairUrl: String? = null,
        logoUrl: String? = null,
        lastPriceSource: String? = null,
        lastPricePoolAddr: String? = null,
        lastPriceDex: String? = null,
        lastPrice: Double? = null,
        lastMcap: Double? = null,
        lastLiquidityUsd: Double? = null,
        lastFdv: Double? = null,
        creationTimeMs: Long? = null,
        // V5.0.6908 — token decimals. Archived once, never re-fetched.
        decimals: Int? = null,
        // V5.0.6908 — true only when AATE EXECUTED against this mint
        // (buy/sell/partial), not when it merely observed it. Stamps the
        // retention exemption; observation alone must not, or every scanned
        // mint would become permanently unprunable.
        interacted: Boolean = false,
        // V5.0.8418 — true only from TokenBirthHydrator7441 after InitializeMint proof: the chain proof is the birth.
        birthProven8418: Boolean = false,
    ) {
        val key = com.lifecyclebot.data.CanonicalMint.normalize(mint)
        if (key.isEmpty()) return
        val now = System.currentTimeMillis()
        var created7483 = false
        val e = live.computeIfAbsent(key) {
            created7483 = true
            Entry(mint = key, firstSeenMs = now)
        }
        var changed = false
        var completenessChanged7483 = created7483
        if (symbol != null && symbol.isNotBlank() && symbol != e.symbol) { e.symbol = symbol; changed = true }
        if (name != null && name.isNotBlank() && name != e.name) { e.name = name; changed = true }
        if (pairAddress != null && pairAddress.isNotBlank() && pairAddress != e.pairAddress) {
            if (e.pairAddress.isBlank()) completenessChanged7483 = true
            e.pairAddress = pairAddress; changed = true
        }
        if (pairUrl != null && pairUrl.isNotBlank() && pairUrl != e.pairUrl) { e.pairUrl = pairUrl; changed = true }
        if (logoUrl != null && logoUrl.isNotBlank() && logoUrl != e.logoUrl) { e.logoUrl = logoUrl; changed = true }
        if (lastPriceSource != null && lastPriceSource.isNotBlank() && lastPriceSource != e.lastPriceSource) { e.lastPriceSource = lastPriceSource; changed = true }
        if (lastPricePoolAddr != null && lastPricePoolAddr.isNotBlank() && lastPricePoolAddr != e.lastPricePoolAddr) { e.lastPricePoolAddr = lastPricePoolAddr; changed = true }
        if (lastPriceDex != null && lastPriceDex.isNotBlank() && lastPriceDex != e.lastPriceDex) { e.lastPriceDex = lastPriceDex; changed = true }
        if (lastPrice != null && lastPrice > 0.0 && lastPrice != e.lastPrice) { e.lastPrice = lastPrice; changed = true }
        if (lastMcap != null && lastMcap > 0.0 && lastMcap != e.lastMcap) { e.lastMcap = lastMcap; changed = true }
        if (lastLiquidityUsd != null && lastLiquidityUsd > 0.0 && lastLiquidityUsd != e.lastLiquidityUsd) { e.lastLiquidityUsd = lastLiquidityUsd; changed = true }
        if (lastFdv != null && lastFdv > 0.0 && lastFdv != e.lastFdv) { e.lastFdv = lastFdv; changed = true }
        // V5.0.7770 — a token is born once: the earliest plausible time wins. Any
        // different value used to overwrite it, so a later sighting could replace a
        // chain-proven birth and make an old token read as a fresh launch.
        // V5.0.8418 — the chain proof wins when present: a proven birth replaces an unproven (observed) one either way,
        // and an observation never replaces a proven birth.
        val nextBirth8418 = com.lifecyclebot.engine.truth.StoredBirth8418.merge8418(e.creationTimeMs, e.birthProof8418, creationTimeMs, birthProven8418)
        if (nextBirth8418 != null) { e.creationTimeMs = nextBirth8418.first; e.birthProof8418 = nextBirth8418.second; changed = true }
        else if (creationTimeMs != null && e.birthProof8418 == 0 && creationTimeMs >= MIN_BIRTH_MS_7770 && (e.creationTimeMs < MIN_BIRTH_MS_7770 || creationTimeMs < e.creationTimeMs)) { e.creationTimeMs = creationTimeMs; changed = true }
        // Decimals are immutable for an SPL mint, so a known value is never
        // overwritten by a later unknown one — and a CHANGE is a genuine
        // integrity event worth surfacing rather than silently accepting,
        // because a decimals flip is precisely what §6701 reads as a unit
        // discontinuity in the price feed.
        if (decimals != null && decimals >= 0 && decimals != e.decimals) {
            if (e.decimals >= 0) {
                try {
                    PipelineHealthCollector.labelInc("TOKEN_META_DECIMALS_CONFLICT_6908")
                    ErrorLogger.warn(TAG, "decimals conflict mint=${key.take(10)} archived=${e.decimals} offered=$decimals (keeping archived)")
                } catch (_: Throwable) {}
            } else {
                e.decimals = decimals; changed = true; completenessChanged7483 = true
            }
        }
        if (interacted) {
            if (e.lastInteractedMs <= 0L) completenessChanged7483 = true
            e.lastInteractedMs = now; changed = true
        }
        e.lastSeenMs = now
        e.hitCount += 1L
        if (created7483 || changed || (e.hitCount % FLUSH_EVERY_N_HITS == 0L)) dirty.add(key)
        if (completenessChanged7483) bumpCompletenessRevision7483()
    }

    /**
     * V5.0.7069 — record a mint's token supply, once.
     *
     * Immutable by the same reasoning as `decimals`: an SPL mint's supply does
     * not drift, so a later disagreement is a data fault to surface rather than
     * a new value to accept. Silently overwriting would destroy the one stored
     * quantity that lets price and market cap verify each other, which is the
     * whole point of storing it.
     */
    @Synchronized
    fun upsertSupply7069(mint: String, supplyTokens: Double) {
        val key = com.lifecyclebot.data.CanonicalMint.normalize(mint)
        if (key.isEmpty()) return
        if (!supplyTokens.isFinite() || supplyTokens < 1.0) return
        val now = System.currentTimeMillis()
        var createdSupplyRow7483 = false
        val e = live.computeIfAbsent(key) {
            createdSupplyRow7483 = true
            Entry(mint = key, firstSeenMs = now)
        }
        if (createdSupplyRow7483) bumpCompletenessRevision7483()
        val archived = e.supplyTokens
        if (archived.isFinite() && archived >= 1.0) {
            // Same-supply re-observation is the normal case and is silent.
            val ratio = supplyTokens / archived
            if (ratio < 0.995 || ratio > 1.005) {
                try {
                    com.lifecyclebot.engine.truth.TokenMetricsAuthority7069
                        .noteSupplyConflict7069(key, archived, supplyTokens)
                } catch (_: Throwable) {}
            }
            return
        }
        e.supplyTokens = supplyTokens
        e.supplyCapturedAtMs = now
        e.lastSeenMs = now
        dirty.add(key)
        totalWrites.incrementAndGet()
    }

    /** V5.0.7069 — stored supply, or 0.0 when never captured. */
    fun supplyOf7069(mint: String): Double {
        val key = com.lifecyclebot.data.CanonicalMint.normalize(mint)
        if (key.isEmpty()) return 0.0
        val s = live[key]?.supplyTokens ?: 0.0
        return if (s.isFinite() && s >= 1.0) s else 0.0
    }

    /** Persist all dirty rows. Safe from any thread. Returns rows flushed. */
    fun flushNow(): Int {
        if (dirty.isEmpty()) return 0
        var written = 0
        synchronized(writeLock) {
            // Claim immutable row copies while writers are excluded. A later
            // mutation marks the mint dirty again and survives this commit.
            val (snapshot, mints) = synchronized(this) {
                val rows = ArrayList<Entry>(dirty.size)
                val claimed = HashSet<String>(dirty.size)
                for (m in dirty) {
                    val copy = live[m]?.copy() ?: continue
                    rows.add(copy)
                    claimed.add(copy.mint)
                }
                dirty.removeAll(claimed)
                flushing7863.addAll(claimed)
                rows to claimed
            }
            if (snapshot.isEmpty()) return 0
            try {
                val db = writableDatabase
                db.beginTransaction()
                var stmt: android.database.sqlite.SQLiteStatement? = null
                try {
                    // V5.0.9650 — reuse one compiled statement instead of allocating ContentValues per row.
                    stmt = db.compileStatement(
                        "INSERT OR REPLACE INTO token_meta (" +
                            "mint, symbol, name, pair_address, pair_url, logo_url, " +
                            "last_price_source, last_price_pool_addr, last_price_dex, " +
                            "last_price, last_mcap, last_liquidity_usd, last_fdv, " +
                            "creation_time_ms, first_seen_ms, last_seen_ms, hit_count, " +
                            "decimals, last_interacted_ms, supply_tokens, supply_captured_ms, birth_proof_8418" +
                            ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"
                    )
                    for (e in snapshot) {
                        stmt.clearBindings()
                        stmt.bindString(1, e.mint)
                        stmt.bindString(2, e.symbol)
                        stmt.bindString(3, e.name)
                        stmt.bindString(4, e.pairAddress)
                        stmt.bindString(5, e.pairUrl)
                        stmt.bindString(6, e.logoUrl)
                        stmt.bindString(7, e.lastPriceSource)
                        stmt.bindString(8, e.lastPricePoolAddr)
                        stmt.bindString(9, e.lastPriceDex)
                        stmt.bindDouble(10, e.lastPrice)
                        stmt.bindDouble(11, e.lastMcap)
                        stmt.bindDouble(12, e.lastLiquidityUsd)
                        stmt.bindDouble(13, e.lastFdv)
                        stmt.bindLong(14, e.creationTimeMs)
                        stmt.bindLong(15, e.firstSeenMs)
                        stmt.bindLong(16, e.lastSeenMs)
                        stmt.bindLong(17, e.hitCount)
                        stmt.bindLong(18, e.decimals.toLong())
                        stmt.bindLong(19, e.lastInteractedMs)
                        stmt.bindDouble(20, e.supplyTokens)
                        stmt.bindLong(21, e.supplyCapturedAtMs)
                        stmt.bindLong(22, e.birthProof8418.toLong())
                        check(stmt.executeInsert() != -1L) { "token_meta insert failed" }
                        written++
                    }
                    db.setTransactionSuccessful()
                } finally {
                    try { stmt?.close() } catch (_: Throwable) {}
                    db.endTransaction()
                }
            } catch (t: Throwable) {
                // V5.0.7215 §A_CACHE_THAT_CANNOT_PERSIST_LOOKED_LIKE_ONE_WITH_
                // NOTHING_TO_WRITE.
                //
                // The 5.0.7212 snapshot reads "dirty rows: 4818" against
                // "total writes: 32" with the 60s flush thread running for 727
                // cycles. Either nothing was ever written, or this path fired
                // repeatedly — and the only evidence it leaves is an
                // ErrorLogger.warn, which does not reach the pipeline dump. So
                // a cache whose every flush is failing and a cache with a clean
                // backlog print the same two numbers.
                //
                // Count it. Dirty rows are correctly returned to the set on
                // failure, so nothing is lost here — but a permanent failure
                // means the archive never survives a restart, which is exactly
                // why "decimals known" has sat at 5.6% and the app re-earns
                // identity from providers every session.
                try {
                    PipelineHealthCollector.labelInc("TOKEN_META_FLUSH_FAILED_7215")
                    ForensicLogger.lifecycle(
                        "TOKEN_META_FLUSH_FAILED_7215",
                        "rows=${snapshot.size} dirtyAfterRequeue=${dirty.size + snapshot.size} " +
                            "err=${t.message?.take(140)} " +
                            "note=archive_will_not_survive_restart_while_this_persists",
                    )
                } catch (_: Throwable) {}
                ErrorLogger.warn(TAG, "flushNow failed (${snapshot.size} rows): ${t.message}")
                synchronized(this) { dirty.addAll(mints) }
                return 0
            } finally {
                flushing7863.removeAll(mints)
            }
        }
        if (written > 0) totalWrites.addAndGet(written.toLong())
        return written
    }

    /**
     * Reap rows older than ageMs that were seen fewer than minHitsToKeep times.
     *
     * V5.0.6908 §ARCHIVED_UNTIL_INTERACTED_WITH_AGAIN — a mint AATE has
     * actually executed against is exempt, in memory and in SQL. Retention
     * was keyed purely on scan recency, which inverted the priority: a token
     * the bot bought, closed and stopped scanning went cold immediately and
     * was deleted in 7 days, while thousands of never-traded scanner rows
     * that happened to keep reappearing were kept. The traded row is the one
     * whose pool/dex/decimals/creation time we most want on the next
     * encounter, and the one whose loss costs a full provider rebuild.
     */
    @Synchronized
    fun pruneStale(ageMs: Long = 7L * 24L * 3600_000L, minHitsToKeep: Long = 5L): Int {
        val cutoff = System.currentTimeMillis() - ageMs
        val victims = live.values.filter {
            it.lastInteractedMs <= 0L && it.lastSeenMs < cutoff && it.hitCount < minHitsToKeep &&
                it.mint !in dirty && it.mint !in flushing7863
        }.map { it.mint }
        victims.forEach { live.remove(it) }
        if (victims.isNotEmpty()) bumpCompletenessRevision7483()
        return victims.size + evictColdSoft(MAX_LIVE_ROWS, Long.MAX_VALUE)
    }

    /** Evict only persisted, unmodified memory rows; retain the durable archive. */
    @Synchronized
    fun evictColdSoft(softMax: Int = 2500, minHitsToKeep: Long = 3L): Int {
        val excess = (live.size - softMax).coerceAtLeast(0)
        if (excess == 0) return 0
        val victims = live.values.asSequence().filter {
            it.lastInteractedMs <= 0L && it.hitCount < minHitsToKeep &&
                it.mint !in dirty && it.mint !in flushing7863
        }.sortedBy { it.lastSeenMs }.take(excess).map { it.mint }.toList()
        victims.forEach { live.remove(it) }
        if (victims.isNotEmpty()) bumpCompletenessRevision7483()
        return victims.size
    }

    data class Snapshot(
        val liveRows: Int,
        val dirtyRows: Int,
        val totalReadHits: Long,
        val totalReadMisses: Long,
        val totalWrites: Long,
        val hitRatePct: Double,
        // V5.0.6908 — archive completeness. decimalsKnown answers "is the
        // unit guard actually armed for the rows we hold?"; interactedRows
        // answers "how much of the archive is protected from eviction?".
        val decimalsKnown: Int = 0,
        val interactedRows: Int = 0,
        val pairAddressKnown: Int = 0,
    )

    fun snapshot(): Snapshot {
        val hits = totalReadHits.get()
        val misses = totalReadMisses.get()
        val denom = (hits + misses).coerceAtLeast(1L)
        val revision7483 = metaCompletenessRevision7483.get()
        var c7483 = completenessCache7483.get()
        if (c7483 == null || c7483.revision != revision7483) {
            var decimalsKnown7483 = 0
            var interactedRows7483 = 0
            var pairKnown7483 = 0
            for (e in live.values) {
                if (e.decimals >= 0) decimalsKnown7483++
                if (e.lastInteractedMs > 0L) interactedRows7483++
                if (e.pairAddress.isNotBlank()) pairKnown7483++
            }
            c7483 = Completeness7483(
                revision = revision7483,
                liveRows = live.size,
                decimalsKnown = decimalsKnown7483,
                interactedRows = interactedRows7483,
                pairAddressKnown = pairKnown7483,
            )
            completenessCache7483.set(c7483)
        } else {
            try { PipelineHealthCollector.labelInc("TOKEN_META_COMPLETENESS_SNAPSHOT_REUSED_7483") } catch (_: Throwable) {}
        }
        return Snapshot(
            liveRows = c7483.liveRows,
            dirtyRows = dirty.size,
            totalReadHits = hits,
            totalReadMisses = misses,
            totalWrites = totalWrites.get(),
            hitRatePct = hits * 100.0 / denom,
            decimalsKnown = c7483.decimalsKnown,
            interactedRows = c7483.interactedRows,
            pairAddressKnown = c7483.pairAddressKnown,
        )
    }

    companion object {
        private const val TAG = "TokenMetaCache"
        /** V5.0.7770 — 2020-01-01; anything earlier is a unit error, never a birth. */
        private const val MIN_BIRTH_MS_7770 = 1_577_836_800_000L
        private const val DB_NAME = "lifecycle_token_meta.db"
        // V5.0.6908 — 1 -> 2 adds decimals + last_interacted_ms. Safe to bump
        // now that onUpgrade migrates additively instead of dropping the table.
        // V5.0.7217 — 3 -> 4. NOT a schema change for its own sake: the two
        // 7069 columns were added to onUpgrade's ALTER list without a version
        // bump, so onUpgrade never ran and databases created fresh at 3 have
        // been failing every flush since. The bump is what delivers the ALTERs
        // to those databases. onUpgrade is additive and idempotent (6908), so
        // an archive that already has the columns is untouched and nothing is
        // dropped.
        // V5.0.8418 — 4 -> 5 delivers the additive birth_proof_8418 column (default 0 = unproven); nothing is dropped.
        // V5.0.9325 — 5 -> 6 adds only the exact warm-start ordering index; archive bytes remain owned by existing rows.
        private const val DB_VERSION = 6
        private const val MAX_LIVE_ROWS = 50_000
        /** V5.0.7979 — memory working set; the rest of the archive stays on the device. */
        private const val MEMORY_ROWS_7979 = 4_000
        private const val FLUSH_EVERY_N_HITS = 32L

        @Volatile private var INSTANCE: TokenMetaCache? = null

        /** Non-throwing snapshot for telemetry. Returns null if cache not yet initialized. */
        fun snapshotIfPresent(): Snapshot? = INSTANCE?.snapshot()
        /** V5.0.7979 — MemoryGuard7977 trims the resident rows. */
        fun instanceOrNull7979(): TokenMetaCache? = INSTANCE

        fun get(ctx: Context): TokenMetaCache {
            val existing = INSTANCE
            if (existing != null) return existing
            return synchronized(this) {
                val again = INSTANCE
                if (again != null) {
                    again
                } else {
                    val fresh = TokenMetaCache(ctx)
                    INSTANCE = fresh
                    // V5.9.953 — eager warmStart on first get(). Pre-V5.9.953 the
                    // BotService kicked warmStart on an async Thread, but by the
                    // time the thread won the SQLite read race, ~1600 scanner-side
                    // lookups had already missed and re-paid CU+latency on data
                    // we already had on disk. The pipeline-health dump showed
                    // 0% hit rate / 1607 misses / 3390 writes — pure churn.
                    // Eager warm: idempotent (loaded.compareAndSet), 50-200ms cold
                    // SQLite open, runs ONCE on first get() call (which is off
                    // the main thread because it's invoked from the BotService
                    // coroutine context). Acceptable trade for permanent persistence.
                    try { fresh.warmStart() } catch (_: Throwable) { /* fail-open */ }
                    fresh
                }
            }
        }
    }
}
