package com.lifecyclebot.engine.truth

import android.database.sqlite.SQLiteDatabase
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9958 (R618) §EVERY_COINS_TRADES_OUT_OF_THE_HEAP — owner, 31 Dec: "the fucking memory issues were worked on all night";
 * "I fucking told you to flip the processes to newer smarter faster better code type".
 *
 * 5.0.9955 on the phone: 24.9 GB made in 21 min, the collector holding threads 57 % of the time. One of the makers was the
 * Cortex (CoinCortex9926): it asked SQLite for the coin's last 6 h of trades (up to 20,000 rows, a String for every wallet, a
 * cursor window) on every read, and a young coin is read once a second. Every coin's executed trades now sit here instead, in
 * blocks the collector never walks (NativeMemory9729: Android shared memory), four longs a trade, and the Rust core reads a coin
 * straight from its block (coin_read.rs ring_read). Nothing is made per trade or per read.
 *
 * - Fed by LaunchHour8628.trade, the one call every heard, backfilled and gap-read trade already passes (same price, same
 *   48 h window), deduplicated as its table is (signature and side).
 * - A coin starts with room for 64 trades and moves up to 512, 4,096 and 16,384 as it trades. A class out of room gives the
 *   slot of its coin that traded longest ago. A coin at 16,384 keeps its newest trades, as the SQLite read kept its newest 20,000.
 * - The trades a coin had before this run of the app are read from the table once per run, the first time the coin is read
 *   (none for a coin born in this run).
 * - Bounded: 4,096 + 768 + 64 + 12 slots, 34 MB of address space, only the pages written ever become memory.
 */
object TradeRing9958 {
    internal const val STRIDE_9958 = 4                 // words a trade: coin_read.rs RING_STRIDE
    internal const val MAX_PER_COIN_9958 = 16_384      // coin_read.rs RING_MAX
    private const val VENUES_9959 = 127
    private const val KEY_MASK_9959 = 0xFEL.inv()     // the key word without its venue bits
    private val SIZES = intArrayOf(64, 512, 4_096, MAX_PER_COIN_9958)
    private val SLOTS = intArrayOf(4_096, 768, 64, 12)
    private val processStartMs = System.currentTimeMillis()

    private class Coin(val mint: String) {
        var cls = -1; var slot = -1; var count = 0; var lastAt = 0L; var seeded = false
        /** V5.0.9968 — when this run first held a trade of the coin (receipt time). */
        val firstAt = System.currentTimeMillis()
        /** V5.0.9959 — the coin's own venues (pool or curve addresses), index + 1 in the key word's bits 1..7; 0 for none. */
        var venues: Array<String?>? = null
        fun venueIndex(v: String): Long {
            if (v.isBlank()) return 0L
            val a = venues ?: arrayOfNulls<String>(VENUES_9959).also { venues = it }
            for (i in a.indices) { val x = a[i]; if (x == null) { a[i] = v; return (i + 1).toLong() }; if (x == v) return (i + 1).toLong() }
            return 0L   // a coin on more than 127 venues: the rest are read as venue-less (no bar)
        }
    }

    private class Cls(val size: Int, val slots: Int) {
        val buf: ByteBuffer by lazy { NativeMemory9729.block(size * slots * STRIDE_9958 * 8) }
        val owner = arrayOfNulls<Coin>(slots)
        val free = IntArray(slots) { slots - 1 - it }
        var freeN = slots
        fun word(slot: Int, i: Int, w: Int): Int = ((slot * size + i) * STRIDE_9958 + w) * 8
        fun base(slot: Int): Int = slot * size * STRIDE_9958
    }

    private val lock = Any()
    private val classes = Array(SIZES.size) { Cls(SIZES[it], SLOTS[it]) }
    private val coins = ConcurrentHashMap<String, Coin>()
    private val held = AtomicLong(); private val dup = AtomicLong(); private val evicted = AtomicLong()
    private val seeds = AtomicLong(); private val seededRows = AtomicLong(); private val nativeReads = AtomicLong(); private val kotlinReads = AtomicLong()

    init { NativeMemory9729.holder("tradeRing9958") { usedBytes() } }

    /** Pure: the wallet's id in the ring (31 bits, 0 for none): FNV-1a over its characters. */
    internal fun walletId9958(w: String?): Int {
        if (w.isNullOrBlank()) return 0
        var h = 0x811C9DC5.toInt()
        for (c in w) { h = (h xor c.code) * 0x01000193 }
        return (h and 0x7FFF_FFFF).let { if (it == 0) 1 else it }
    }

    /** Pure: the trade's own key, its signature and side, as the table's primary key has them (bits 1..7 left for the venue). */
    internal fun key9958(sig: String, buy: Boolean): Long = (sigHash9959(sig) and 0xFFL.inv()) or (if (buy) 1L else 0L)

    /** Pure: FNV-1a over a signature's characters. */
    internal fun sigHash9959(sig: String): Long {
        var h = -0x340D631B7BDDDCDBL
        for (c in sig) { h = (h xor c.code.toLong()) * 0x100000001B3L }
        return h
    }

    /** LaunchHour8628.trade: one executed trade of [mint] at chain [at] at price [px] (SOL per token). */
    fun add9958(mint: String, at: Long, px: Double, sol: Double, buy: Boolean, wallet: String, sig: String, venue: String = "") {
        if (mint.isBlank() || at <= 0L || !(px > 0.0) || !px.isFinite()) return
        CoinCorpus9968.start9968()   // V5.0.9968 (R627): the corpus writer, started once
        val key = key9958(sig, buy); val wid = walletId9958(wallet)
        synchronized(lock) {
            val c = coins[mint] ?: Coin(mint).also { coins[mint] = it; if (bornThisRun(mint, at)) it.seeded = true }
            put(c, at, px, sol, buy, wid, key or (c.venueIndex(venue.trim()) shl 1))
        }
    }

    private fun bornThisRun(mint: String, at: Long): Boolean {
        val born = try { CanonicalTokenBirthTime7440.peekBirthMs8418(mint, at) } catch (_: Throwable) { null } ?: return false
        return born >= processStartMs
    }

    /** Caller holds [lock]. */
    private fun put(c: Coin, at: Long, px: Double, sol: Double, buy: Boolean, wid: Int, key: Long) {
        if (c.cls >= 0) {
            val k = classes[c.cls]
            for (i in 0 until c.count) if (k.buf.getLong(k.word(c.slot, i, 0)) == at &&
                (k.buf.getLong(k.word(c.slot, i, 3)) and KEY_MASK_9959) == (key and KEY_MASK_9959)) { dup.incrementAndGet(); return }
        }
        if (c.cls < 0 || c.count >= classes[c.cls].size) if (!grow(c)) {
            // the largest run is full: the oldest trade gives its place, unless this one is older still
            val k = classes[c.cls]
            var oldest = -1; var oldAt = Long.MAX_VALUE
            for (i in 0 until c.count) { val t = k.buf.getLong(k.word(c.slot, i, 0)); if (t < oldAt) { oldAt = t; oldest = i } }
            if (oldest < 0 || at <= oldAt) return
            write(k, c.slot, oldest, at, px, sol, buy, wid, key); c.lastAt = System.currentTimeMillis(); return
        }
        val k = classes[c.cls]
        write(k, c.slot, c.count, at, px, sol, buy, wid, key)
        c.count++; held.incrementAndGet(); c.lastAt = System.currentTimeMillis()
    }

    private fun write(k: Cls, slot: Int, i: Int, at: Long, px: Double, sol: Double, buy: Boolean, wid: Int, key: Long) {
        val solBits = (if (sol.isFinite()) sol.toFloat() else Float.NaN).toRawBits().toLong() and 0xFFFF_FFFFL
        k.buf.putLong(k.word(slot, i, 0), at)
        k.buf.putLong(k.word(slot, i, 1), px.toRawBits())
        k.buf.putLong(k.word(slot, i, 2), solBits or ((wid.toLong() and 0x7FFF_FFFFL) shl 32) or (if (buy) Long.MIN_VALUE else 0L))
        k.buf.putLong(k.word(slot, i, 3), key)
    }

    /** Caller holds [lock]. The coin into the next class up (copied, its old slot freed); false when it is in the largest. */
    private fun grow(c: Coin): Boolean {
        val next = c.cls + 1
        if (next >= classes.size) return false
        val k = classes[next]
        val slot = take(k, c) ?: return false
        if (c.cls >= 0) {
            val old = classes[c.cls]
            for (i in 0 until c.count) for (w in 0 until STRIDE_9958) k.buf.putLong(k.word(slot, i, w), old.buf.getLong(old.word(c.slot, i, w)))
            old.owner[c.slot] = null; old.free[old.freeN++] = c.slot
        }
        c.cls = next; c.slot = slot
        return true
    }

    /** Caller holds [lock]. A free slot of [k], or the slot of its coin that traded longest ago. */
    private fun take(k: Cls, forCoin: Coin): Int? {
        val slot = if (k.freeN > 0) k.free[--k.freeN] else {
            var lru = -1; var lruAt = Long.MAX_VALUE
            for (s in 0 until k.slots) { val o = k.owner[s] ?: continue; if (o.lastAt < lruAt) { lruAt = o.lastAt; lru = s } }
            if (lru < 0) return null
            val gone = k.owner[lru]!!
            coins.remove(gone.mint, gone); held.addAndGet(-gone.count.toLong()); evicted.incrementAndGet()
            gone.cls = -1; gone.slot = -1; gone.count = 0
            lru
        }
        k.owner[slot] = forCoin
        return slot
    }

    /** The trades [mint] had before this run, read from LaunchHour8628's table once per run. Off the trading thread. */
    private fun seedIfNeeded(mint: String) {
        val c = coins[mint]
        if (c != null && c.seeded) return
        synchronized(lock) { (coins[mint] ?: Coin(mint).also { coins[mint] = it }).seeded = true }
        seeds.incrementAndGet()
        try {
            val path = LaunchHour8628.dbFile9521() ?: return
            if (!path.exists()) return
            SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery(SEED_SQL_9958, arrayOf(mint, (System.currentTimeMillis() - RETENTION_MS_9958).toString(), MAX_PER_COIN_9958.toString())).use { q ->
                    while (q.moveToNext()) {
                        val at = q.getLong(0); val px = q.getDouble(1)
                        val sol = if (q.isNull(2)) Double.NaN else q.getDouble(2)
                        val buy = q.getInt(3) == 1
                        val wid = walletId9958(if (q.isNull(4)) null else q.getString(4))
                        val key = key9958(q.getString(5).orEmpty(), buy)
                        val venue = if (q.isNull(6)) "" else q.getString(6).orEmpty().trim()
                        synchronized(lock) { coins[mint]?.let { put(it, at, px, sol, buy, wid, key or (it.venueIndex(venue) shl 1)) } }
                        seededRows.incrementAndGet()
                    }
                }
            }
        } catch (_: Throwable) {}
    }

    private const val RETENTION_MS_9958 = 48 * 3_600_000L   // LaunchHour8628's window
    internal const val SEED_SQL_9958 = "SELECT t,p,v,side,w,s,venue FROM trade WHERE m=? AND t>=? AND p>0 AND t>0 ORDER BY t DESC LIMIT ?"

    /** Scratch of one reader thread: reuse it, never share it between threads. */
    class Scratch9958 {
        val keys = LongArray(MAX_PER_COIN_9958)
        val t = LongArray(MAX_PER_COIN_9958); val p = DoubleArray(MAX_PER_COIN_9958); val sol = DoubleArray(MAX_PER_COIN_9958)
        val buy = ByteArray(MAX_PER_COIN_9958); val wid = IntArray(MAX_PER_COIN_9958)
        val ven = ByteArray(MAX_PER_COIN_9958)   // V5.0.9960: the coin's venue index of each row (0 none)
    }

    /**
     * The Cortex's read of [mint] at [now] over its trades at or after [fromMs] (coin_read.rs), into [out]: the verdict, or a
     * negative code. Rust reads the block itself where it can; otherwise the rows go through [s] to [kotlin].
     */
    fun coinRead9958(mint: String, fromMs: Long, now: Long, s: Scratch9958, table: IntArray, firstBuy: ByteArray, out: DoubleArray,
                     kotlin: (LongArray, DoubleArray, DoubleArray, ByteArray, IntArray, Int) -> Int): Int {
        seedIfNeeded(mint)
        java.util.Arrays.fill(table, Int.MIN_VALUE)
        synchronized(lock) {
            val c = coins[mint]
            if (c == null || c.cls < 0 || c.count == 0) return kotlin(s.t, s.p, s.sol, s.buy, s.wid, 0)
            val k = classes[c.cls]
            if (k.buf.isDirect && NativeCore9765.loaded()) {
                val v = NativeCore9765.ringRead(k.buf, k.base(c.slot), c.count, fromMs, now, s.keys, table, firstBuy, out)
                if (v != -2) { nativeReads.incrementAndGet(); return v }
            }
        }
        val n = rows9958(mint, fromMs, s)
        kotlinReads.incrementAndGet()
        return if (n < 0) n else kotlin(s.t, s.p, s.sol, s.buy, s.wid, n)
    }

    /** [mint]'s trades at or after [fromMs] into [s], oldest first: the count (0 for none). */
    fun rows9958(mint: String, fromMs: Long, s: Scratch9958): Int {
        seedIfNeeded(mint)
        return rowsHeld(mint, fromMs, s)
    }

    /**
     * V5.0.9960 (R620) — [mint]'s trades this run holds at or after [fromMs] into [s] (oldest first, each trade's venue index in
     * [Scratch9958.ven]), never reading the table: safe on a deciding thread. The count (0 for none).
     */
    fun held9960(mint: String, fromMs: Long, s: Scratch9958): Int = rowsHeld(mint, fromMs, s)

    /**
     * V5.0.9968 (R627) — coins whose last trade reached this run more than [idleMs] before [nowMs], with when this run first held
     * a trade of each, at most [max]: the corpus writer's candidates (CoinCorpus9968).
     */
    fun idle9968(nowMs: Long, idleMs: Long, max: Int): List<Pair<String, Long>> {
        val out = ArrayList<Pair<String, Long>>()
        for (c in coins.values) {
            if (out.size >= max) break
            if (c.count > 0 && c.lastAt > 0L && nowMs - c.lastAt >= idleMs) out.add(c.mint to c.firstAt)
        }
        return out
    }

    /** V5.0.9966 (R625) — the chain time of [mint]'s oldest trade this run holds (never reading the table), 0 for none. */
    fun oldestHeld9966(mint: String): Long = synchronized(lock) {
        val c = coins[mint] ?: return 0L
        if (c.cls < 0 || c.count == 0) return 0L
        val k = classes[c.cls]
        var oldest = Long.MAX_VALUE
        for (i in 0 until c.count) { val t = k.buf.getLong(k.word(c.slot, i, 0)); if (t in 1 until oldest) oldest = t }
        if (oldest == Long.MAX_VALUE) 0L else oldest
    }

    /** The name of venue [index] (from [Scratch9958.ven]) of [mint], "" for none. */
    fun venueName9960(mint: String, index: Int): String =
        if (index <= 0) "" else synchronized(lock) { coins[mint]?.venues?.getOrNull(index - 1).orEmpty() }

    private fun rowsHeld(mint: String, fromMs: Long, s: Scratch9958): Int {
        synchronized(lock) {
            val c = coins[mint] ?: return 0
            if (c.cls < 0) return 0
            val k = classes[c.cls]
            var m = 0
            for (i in 0 until c.count) {
                val t = k.buf.getLong(k.word(c.slot, i, 0))
                if (t <= 0L || t < fromMs || t >= (1L shl 49)) continue
                s.keys[m++] = (t shl 14) or i.toLong()
            }
            java.util.Arrays.sort(s.keys, 0, m)
            for (j in 0 until m) {
                val i = (s.keys[j] and 16_383L).toInt()
                val x = k.buf.getLong(k.word(c.slot, i, 2))
                s.t[j] = k.buf.getLong(k.word(c.slot, i, 0))
                s.p[j] = Double.fromBits(k.buf.getLong(k.word(c.slot, i, 1)))
                s.sol[j] = Float.fromBits((x and 0xFFFF_FFFFL).toInt()).toDouble()
                s.buy[j] = if (x < 0L) 1 else 0
                s.wid[j] = ((x ushr 32) and 0x7FFF_FFFFL).toInt()
                s.ven[j] = ((k.buf.getLong(k.word(c.slot, i, 3)) ushr 1) and 0x7FL).toByte()
            }
            return m
        }
    }

    /** One closed minute bar of a coin, in SOL per token, from [bars9959]. */
    class Bar9959(val at: Long, val venue: String, val open: Double, val high: Double, val low: Double, val close: Double,
                  val volumeSol: Double, val lastKey: Long)

    /**
     * V5.0.9959 (R619) — [mint]'s closed one-minute bars in [[start], [end]) from its run here, built in Rust (coin_read.rs
     * ring_bars) as TapeCandles9291's SQL built them (venue "" for a minute that traded on two venues); null when the ring cannot answer (no Rust, a heap block, or no such coin
     * this run), so the caller reads the table. [out] holds 8 longs a bar.
     */
    fun bars9959(mint: String, start: Long, end: Long, s: Scratch9958, out: LongArray): List<Bar9959>? {
        seedIfNeeded(mint)
        if (!NativeCore9765.loaded()) return null
        synchronized(lock) {
            val c = coins[mint] ?: return null
            if (c.cls < 0) return null
            val k = classes[c.cls]
            if (!k.buf.isDirect) return null
            if (c.count >= MAX_PER_COIN_9958) {   // a coin that has dropped trades answers only for minutes it still holds whole
                var oldest = Long.MAX_VALUE
                for (i in 0 until c.count) oldest = minOf(oldest, k.buf.getLong(k.word(c.slot, i, 0)))
                if (oldest > start) return null
            }
            val n = NativeCore9765.ringBars(k.buf, k.base(c.slot), c.count, start, end, s.keys, out)
            if (n < 0) return null
            val names = c.venues
            return List(n) { i ->
                val b = i * 8
                Bar9959(out[b], if (out[b + 1] == 0L) "" else names?.getOrNull(out[b + 1].toInt() - 1).orEmpty(), Double.fromBits(out[b + 2]), Double.fromBits(out[b + 3]),
                    Double.fromBits(out[b + 4]), Double.fromBits(out[b + 5]), Double.fromBits(out[b + 6]), out[b + 7])
            }
        }
    }

    /** Pure: does [lastKey] (a bar's last trade) belong to the transaction [sig]? */
    internal fun sameTx9959(lastKey: Long, sig: String): Boolean = (lastKey and 0xFFL.inv()) == (sigHash9959(sig) and 0xFFL.inv())

    private fun usedBytes(): Long = synchronized(lock) { classes.sumOf { k -> (k.slots - k.freeN).toLong() * k.size * STRIDE_9958 * 8 } }

    internal fun clearForTest9958() = synchronized(lock) {
        coins.clear(); held.set(0)
        for (k in classes) { java.util.Arrays.fill(k.owner, null); for (i in 0 until k.slots) k.free[i] = k.slots - 1 - i; k.freeN = k.slots }
    }

    fun statusLine9958(): String = "tradeRing9958{coins=${coins.size} trades=${held.get()} dup=${dup.get()} evicted=${evicted.get()} " +
        "seeds=${seeds.get()}/${seededRows.get()} reads{rust=${nativeReads.get()} kotlin=${kotlinReads.get()}} KB=${usedBytes() / 1024}} " +
        TapeCandles9291.statusLine9959() + " " + CoinCorpus9968.statusLine9968()
}
