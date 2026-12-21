package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReferenceArray

/**
 * V5.0.9650 / V5.0.9660 — Android-compatible pure-Kotlin compact data structures (primitive circular
 * buffers, dynamically growing collision-safe interned integer IDs, and checked exact integer lamport
 * arithmetic).
 *
 * Delivers Rust-`Vec<f64>`-equivalent payload density (~8 bytes per double, ~8 bytes per long,
 * 0 per-tick object headers or GC pointer chasing) with zero NDK/native-crash overhead.
 *
 * V5.0.9660 regression repair (§2 Interner Exhaustion):
 * Replaces the fixed 16,384-entry array (which returned 0 when exhausted and risked cross-mint
 * collisions) with a chunked lock-free-read table growing on demand in 4,096-slot chunks up to
 * 1,048,576 unique identities. IDs are never recycled while retained. Starts at only 16 KB
 * (1 chunk) and allocates additional chunks only as unique identities actually arrive.
 */
object MintInterner9650 {
    private const val CHUNK_SHIFT = 12                     // 4,096 entries per chunk (16 KB on 64-bit compressed OOPs)
    private const val CHUNK_SIZE = 1 shl CHUNK_SHIFT
    private const val CHUNK_MASK = CHUNK_SIZE - 1
    private const val MAX_CHUNKS = 256                     // 1,048,576 unique identities before explicit overflow
    internal const val MAX_INTERNED_CAPACITY_9660 = CHUNK_SIZE * MAX_CHUNKS

    private val strToId = ConcurrentHashMap<String, Int>(1_024)
    private val chunks = AtomicReferenceArray<Array<String?>>(MAX_CHUNKS).also {
        it.set(0, arrayOfNulls(CHUNK_SIZE))
    }
    private val nextId = AtomicInteger(1) // 0 reserved strictly for blank/empty string
    private val overflowCount = AtomicInteger(0)

    /**
     * Intern [value] to a stable positive Int ID (0 ONLY for blank string, or past
     * [MAX_INTERNED_CAPACITY_9660] where callers MUST fall back to full string equality).
     */
    fun intern(value: String): Int {
        if (value.isEmpty()) return 0
        strToId[value]?.let { return it }
        synchronized(this) {
            strToId[value]?.let { return it }
            val id = nextId.get()
            if (id >= MAX_INTERNED_CAPACITY_9660) {
                overflowCount.incrementAndGet()
                return 0
            }
            val chunkIdx = id ushr CHUNK_SHIFT
            var chunk = chunks.get(chunkIdx)
            if (chunk == null) {
                chunk = arrayOfNulls(CHUNK_SIZE)
                chunks.set(chunkIdx, chunk)
            }
            chunk[id and CHUNK_MASK] = value
            strToId[value] = id
            nextId.set(id + 1)
            return id
        }
    }

    /** Resolve a previously interned [id], or "" when unknown. Lock-free O(1) array read. */
    fun resolve(id: Int): String {
        if (id <= 0 || id >= MAX_INTERNED_CAPACITY_9660) return ""
        val chunk = chunks.get(id ushr CHUNK_SHIFT) ?: return ""
        return chunk[id and CHUNK_MASK] ?: ""
    }

    fun size(): Int = nextId.get() - 1
    fun overflowCount9660(): Int = overflowCount.get()
    fun chunksAllocated9660(): Int {
        var c = 0
        for (i in 0 until MAX_CHUNKS) if (chunks.get(i) != null) c++
        return c
    }

    /** Exact checked addition for lamports / raw integer token quantities (never silently wraps). */
    fun checkedAddExact(a: Long, b: Long): Long = Math.addExact(a, b)

    /** Exact checked subtraction for lamports / raw integer token quantities (never silently wraps). */
    fun checkedSubExact(a: Long, b: Long): Long = Math.subtractExact(a, b)
}

/**
 * Fixed-capacity primitive circular buffer for executed market ticks (no boxed Double/Long,
 * no per-tick Kotlin object allocation, no repeated full mint/source/pool Strings).
 *
 * Byte footprint per slot (excluding array headers):
 *   timestampMs (8B) + priceSol (8B) + sol (8B) + tokenQty (8B) + sourceId (4B) + poolId (4B) + flags (1B) = 41 bytes
 *   vs ~96-128+ bytes for a boxed Trade object + deque slot + String refs.
 */
class CompactTapeBuffer9650(val capacity: Int) {
    init { require(capacity > 0) { "capacity must be positive: $capacity" } }

    private val timestamps = LongArray(capacity)
    private val pricesSol = DoubleArray(capacity)
    private val sols = DoubleArray(capacity)
    private val tokenQtys = DoubleArray(capacity)
    private val sourceIds = IntArray(capacity)
    private val poolIds = IntArray(capacity)
    private val flags = ByteArray(capacity) // bit 0=isBuy, bit 1=priceOnly, bit 2=inferred, bit 3=sourceTimeKnown

    private var head = 0 // index of oldest retained entry
    private var count = 0

    val size: Int get() = count
    val isEmpty: Boolean get() = count == 0
    val estimatedDataBytes: Long get() = capacity.toLong() * 41L

    fun append(
        atMs: Long,
        priceSol: Double,
        sol: Double,
        tokenQty: Double,
        isBuy: Boolean,
        priceOnly: Boolean = false,
        inferred: Boolean = false,
        sourceTimeKnown: Boolean = false,
        sourceId: Int = 0,
        poolId: Int = 0,
    ) {
        val writeIdx = if (count < capacity) {
            (head + count).let { if (it >= capacity) it - capacity else it }
        } else {
            head.also { head = if (head + 1 >= capacity) 0 else head + 1 }
        }
        timestamps[writeIdx] = atMs
        pricesSol[writeIdx] = priceSol
        sols[writeIdx] = sol
        tokenQtys[writeIdx] = tokenQty
        sourceIds[writeIdx] = sourceId
        poolIds[writeIdx] = poolId
        var f = 0
        if (isBuy) f = f or FLAG_BUY
        if (priceOnly) f = f or FLAG_PRICE_ONLY
        if (inferred) f = f or FLAG_INFERRED
        if (sourceTimeKnown) f = f or FLAG_SOURCE_TIME_KNOWN
        flags[writeIdx] = f.toByte()
        if (count < capacity) count++
    }

    private fun slotAt(logicalIndex: Int): Int {
        require(logicalIndex in 0 until count) { "index $logicalIndex out of bounds for size $count" }
        val idx = head + logicalIndex
        return if (idx >= capacity) idx - capacity else idx
    }

    fun timestampAt(logicalIndex: Int): Long = timestamps[slotAt(logicalIndex)]
    fun priceSolAt(logicalIndex: Int): Double = pricesSol[slotAt(logicalIndex)]
    fun solAt(logicalIndex: Int): Double = sols[slotAt(logicalIndex)]
    fun tokenQtyAt(logicalIndex: Int): Double = tokenQtys[slotAt(logicalIndex)]
    fun sourceIdAt(logicalIndex: Int): Int = sourceIds[slotAt(logicalIndex)]
    fun poolIdAt(logicalIndex: Int): Int = poolIds[slotAt(logicalIndex)]
    fun isBuyAt(logicalIndex: Int): Boolean = (flags[slotAt(logicalIndex)].toInt() and FLAG_BUY) != 0
    fun isPriceOnlyAt(logicalIndex: Int): Boolean = (flags[slotAt(logicalIndex)].toInt() and FLAG_PRICE_ONLY) != 0
    fun isInferredAt(logicalIndex: Int): Boolean = (flags[slotAt(logicalIndex)].toInt() and FLAG_INFERRED) != 0
    fun isSourceTimeKnownAt(logicalIndex: Int): Boolean = (flags[slotAt(logicalIndex)].toInt() and FLAG_SOURCE_TIME_KNOWN) != 0

    fun newestTimestampMs(): Long = if (count == 0) 0L else timestampAt(count - 1)
    fun newestPriceSol(): Double = if (count == 0) Double.NaN else priceSolAt(count - 1)

    /** Zero-allocation buy-pressure ratio (0..100%) over executed trades with atMs >= [sinceMs], or NaN if fewer than [minTrades]. */
    fun buySharePctSince(sinceMs: Long, minTrades: Int): Double {
        var buySol = 0.0
        var totalSol = 0.0
        var n = 0
        for (i in count - 1 downTo 0) {
            val s = slotAt(i)
            val t = timestamps[s]
            if (t < sinceMs) break
            val f = flags[s].toInt()
            if ((f and FLAG_PRICE_ONLY) != 0 || (f and FLAG_INFERRED) != 0) continue
            val v = sols[s]
            if (!v.isFinite() || v <= 0.0) continue
            totalSol += v
            if ((f and FLAG_BUY) != 0) buySol += v
            n++
        }
        return if (n < minTrades || totalSol <= 0.0) Double.NaN else (buySol / totalSol) * 100.0
    }

    /** Zero-allocation clear (retains backing primitive arrays). */
    fun clear() {
        head = 0
        count = 0
    }

    companion object {
        private const val FLAG_BUY = 1
        private const val FLAG_PRICE_ONLY = 2
        private const val FLAG_INFERRED = 4
        private const val FLAG_SOURCE_TIME_KNOWN = 8
    }
}
