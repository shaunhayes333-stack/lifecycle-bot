package com.lifecyclebot.engine.truth

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9729 §OUT_OF_THE_COLLECTORS_REACH — owner, 25 Dec: move the memory-heavy work to something that uses minimal memory.
 *
 * The garbage collector is part of Android and cannot be replaced by an app; what it walks can be. 5.0.9728 on the phone:
 * 427 MB of a 512 MB heap never freed, so a collection ran 28 times a minute, each walking every held object (threads were
 * blocked 3,569 s of 5,125 s). A block handed out here is plain memory the collector neither walks nor counts against the
 * app's heap limit: Android shared memory (API 27+), a deleted scratch file mapped in (older phones and the test JVM), and
 * only if both fail an ordinary heap buffer, which is counted in the report as such.
 *
 * ByteBuffer.allocateDirect is not used: Android backs it with an array inside the same heap.
 * A block is never unmapped by hand. Its owner drops it and the platform frees it when the last reader is gone, so a late
 * reader can never touch memory that was given back.
 */
internal object NativeMemory9729 {
    private val shared = AtomicLong(); private val mapped = AtomicLong(); private val heap = AtomicLong()
    private val given = AtomicLong()
    private val holders = java.util.concurrent.ConcurrentHashMap<String, () -> Long>()
    @Volatile internal var onlyHeapForTest9729 = false

    /** A zero-filled block of at least [bytes], in native byte order. */
    fun block(bytes: Int): ByteBuffer {
        require(bytes > 0)
        val size = ((bytes.toLong() + 4095L) / 4096L * 4096L).coerceAtMost(Int.MAX_VALUE.toLong() / 4096L * 4096L).toInt()
        given.addAndGet(size.toLong())
        if (!onlyHeapForTest9729) {
            fromSharedMemory(size)?.let { shared.incrementAndGet(); return it.order(ByteOrder.nativeOrder()) }
            fromScratchFile(size)?.let { mapped.incrementAndGet(); return it.order(ByteOrder.nativeOrder()) }
        }
        heap.incrementAndGet()
        return ByteBuffer.allocate(size).order(ByteOrder.nativeOrder())
    }

    private fun fromSharedMemory(size: Int): ByteBuffer? {
        if (android.os.Build.VERSION.SDK_INT < 27) return null
        return try {
            val m = android.os.SharedMemory.create("aate9729", size)
            try { m.mapReadWrite() } finally { m.close() }   // the mapping outlives the descriptor
        } catch (_: Throwable) { null }
    }

    private fun fromScratchFile(size: Int): ByteBuffer? = try {
        val f = java.io.File.createTempFile("aate9729", ".mem")
        try {
            java.io.RandomAccessFile(f, "rw").use { r ->
                r.setLength(size.toLong())
                r.channel.map(java.nio.channels.FileChannel.MapMode.READ_WRITE, 0L, size.toLong())
            }
        } finally { f.delete() }
    } catch (_: Throwable) { null }

    /** [name]'s owner reports the bytes it holds here. */
    fun holder(name: String, bytes: () -> Long) { holders[name] = bytes }

    /** One line for the memory report: what is held outside the heap, by whom, and which kind of block was given. */
    fun line(): String {
        val rows = holders.entries.map { it.key to (try { it.value() } catch (_: Throwable) { 0L }) }.sortedByDescending { it.second }
        return "nativeMemory9729[heldKB=${rows.sumOf { it.second } / 1024} givenMB=${given.get() / 1_048_576} " +
            "blocks{shared=${shared.get()} mapped=${mapped.get()} heapFallback=${heap.get()}} " +
            rows.joinToString(" ") { "${it.first}=${it.second / 1024}KB" } + "]"
    }
}

/** A growing run of longs outside the heap. Not synchronized: its owner holds the lock. */
internal class NativeLongs9729(initial: Int) {
    var size = initial.coerceAtLeast(512); private set
    private var buf = NativeMemory9729.block(size * 8)
    operator fun get(i: Int): Long = buf.getLong(i * 8)
    operator fun set(i: Int, v: Long) { buf.putLong(i * 8, v) }
    /** At least [n] longs, the held ones kept. */
    fun ensure(n: Int) {
        if (n <= size) return
        val next = maxOf(n.toLong(), size.toLong() * 2L).coerceAtMost(Int.MAX_VALUE / 8L - 512L).toInt()
        require(next >= n) { "native run of $n longs" }
        val b = NativeMemory9729.block(next * 8)
        val from = buf.duplicate(); from.clear(); from.limit(size * 8)
        b.duplicate().put(from)
        buf = b; size = next
    }
    fun bytes(): Long = size * 8L
}

/**
 * Bytes appended one after another into 256 KB blocks outside the heap, and read back as a stream or by position.
 * One writer; readers start after it has finished.
 */
internal class NativeBytes9729 {
    private val blocks = ArrayList<ByteBuffer>()
    var length = 0L; private set

    fun append(from: ByteArray, at: Int, n: Int) {
        var done = 0
        while (done < n) {
            val inBlock = (length % BLOCK).toInt()
            if (inBlock == 0 && length / BLOCK == blocks.size.toLong()) blocks.add(NativeMemory9729.block(BLOCK))
            val take = minOf(n - done, BLOCK - inBlock)
            val b = blocks[(length / BLOCK).toInt()].duplicate(); b.position(inBlock); b.put(from, at + done, take)
            done += take; length += take
        }
    }

    fun copy(at: Long, into: ByteArray, to: Int, n: Int) {
        require(at >= 0 && at + n <= length)
        var done = 0
        while (done < n) {
            val p = at + done; val inBlock = (p % BLOCK).toInt()
            val take = minOf(n - done, BLOCK - inBlock)
            val b = blocks[(p / BLOCK).toInt()].duplicate(); b.position(inBlock); b.get(into, to + done, take)
            done += take
        }
    }

    fun byteAt(at: Long): Byte = blocks[(at / BLOCK).toInt()].get((at % BLOCK).toInt())

    fun output(): java.io.OutputStream = object : java.io.OutputStream() {
        private val one = ByteArray(1)
        override fun write(b: Int) { one[0] = b.toByte(); append(one, 0, 1) }
        override fun write(b: ByteArray, off: Int, len: Int) { append(b, off, len) }
    }

    fun input(from: Long = 0L, until: Long = length): java.io.InputStream = object : java.io.InputStream() {
        private var at = from
        override fun read(): Int = if (at >= until) -1 else byteAt(at++).toInt() and 0xff
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (at >= until) return -1
            val n = minOf(len.toLong(), until - at).toInt()
            copy(at, b, off, n); at += n
            return n
        }
        override fun available(): Int = (until - at).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun bytes(): Long = blocks.size.toLong() * BLOCK

    companion object { const val BLOCK = 256 * 1024 }
}

/**
 * A long text written piece by piece and held as UTF-8 outside the heap. The Cortex state is about 10 million characters and
 * was one growing buffer, then a second copy as a String, then the pieces handed to the store.
 */
internal class NativeText9729 : CharSequence {
    private val held = NativeBytes9729()
    private val sb = StringBuilder(FLUSH + 4096)
    private val out = ByteArray((FLUSH + 4096) * 3)
    private var chars = 0
    private var closed = false

    /** The buffer to append to; call [drain] between members so it stays small. */
    fun buffer(): StringBuilder { check(!closed); return sb }

    /** Moves the buffer's text out of the heap once it is over [FLUSH] characters. */
    fun drain() { if (sb.length >= FLUSH) flush() }

    fun write(text: CharSequence): NativeText9729 {
        check(!closed)
        if (text is NativeText9729) {
            check(text.closed); flush()
            val b = ByteArray(16 * 1024); var at = 0L
            while (at < text.held.length) { val n = minOf(b.size.toLong(), text.held.length - at).toInt(); text.held.copy(at, b, 0, n); held.append(b, 0, n); at += n }
            chars += text.chars
            return this
        }
        var i = 0
        while (i < text.length) { val end = minOf(text.length, i + FLUSH); sb.append(text, i, end); i = end; drain() }
        return this
    }

    fun close(): NativeText9729 { if (!closed) { flush(last = true); closed = true; sb.setLength(0); sb.trimToSize() }; return this }

    private fun flush(last: Boolean = false) {
        var i = 0; var n = 0
        // a pair cut in two by the caller waits for its other half
        val end = if (!last && sb.isNotEmpty() && Character.isHighSurrogate(sb[sb.length - 1])) sb.length - 1 else sb.length
        while (i < end) {
            if (n > out.size - 4) { held.append(out, 0, n); n = 0 }
            val c = sb[i].code
            when {
                c < 0x80 -> out[n++] = c.toByte()
                c < 0x800 -> { out[n++] = (0xC0 or (c shr 6)).toByte(); out[n++] = (0x80 or (c and 0x3F)).toByte() }
                Character.isHighSurrogate(sb[i]) && i + 1 < end && Character.isLowSurrogate(sb[i + 1]) -> {
                    val p = Character.toCodePoint(sb[i], sb[i + 1]); i++
                    out[n++] = (0xF0 or (p shr 18)).toByte(); out[n++] = (0x80 or ((p shr 12) and 0x3F)).toByte()
                    out[n++] = (0x80 or ((p shr 6) and 0x3F)).toByte(); out[n++] = (0x80 or (p and 0x3F)).toByte()
                }
                Character.isSurrogate(sb[i]) -> out[n++] = '?'.code.toByte()   // as String.toByteArray writes a lone half
                else -> { out[n++] = (0xE0 or (c shr 12)).toByte(); out[n++] = (0x80 or ((c shr 6) and 0x3F)).toByte(); out[n++] = (0x80 or (c and 0x3F)).toByte() }
            }
            i++
        }
        if (n > 0) held.append(out, 0, n)
        chars += end
        sb.delete(0, end)
    }

    /** The UTF-8 text in pieces of at most [max] bytes, never cutting a character; returns how many. [use] must not keep the array. */
    fun pieces(max: Int, use: (Int, ByteArray) -> Unit): Int {
        check(closed)
        var at = 0L; var i = 0; var whole: ByteArray? = null
        while (at < held.length) {
            var end = minOf(held.length, at + max)
            while (end < held.length && (held.byteAt(end).toInt() and 0xC0) == 0x80) end--
            val n = (end - at).toInt()
            val b = if (n == max) whole ?: ByteArray(max).also { whole = it } else ByteArray(n)
            held.copy(at, b, 0, n)
            use(i++, b)
            at = end
        }
        return i
    }

    fun utf8Length(): Long = held.length
    override val length: Int get() = chars + if (closed) 0 else sb.length
    override fun get(index: Int): Char { check(closed); return if (held.length == chars.toLong()) (held.byteAt(index.toLong()).toInt() and 0x7f).toChar() else toString()[index] }
    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = toString().substring(startIndex, endIndex)
    override fun toString(): String {
        check(closed)
        val b = ByteArray(held.length.toInt()); held.copy(0L, b, 0, b.size)
        return String(b, Charsets.UTF_8)
    }

    companion object { private const val FLUSH = 32 * 1024 }
}

/**
 * Text -> Long outside the heap: 24 bytes a slot and the key's own characters, no node, no String, no boxed number.
 * Keys are compared in full. One monitor.
 */
internal class NativeTable9729 {
    private var slots = NativeLongs9729(3 * START)   // key hash (never 0), key position, value
    private var cap = START
    private var count = 0
    private var arena = NativeMemory9729.block(START * 64)
    private var used = 0
    private var dead = 0

    @Synchronized fun size(): Int = count
    @Synchronized fun bytes(): Long = slots.bytes() + arena.capacity()

    @Synchronized fun get(key: String): Long { val i = find(key, hash(key)); return if (slots[3 * i] == 0L) ABSENT else slots[3 * i + 2] }
    fun contains(key: String): Boolean = get(key) != ABSENT

    /** Holds [value]; returns the value held before, or [ABSENT]. */
    @Synchronized fun put(key: String, value: Long): Long = store(key, value, true)
    /** Holds [value] only when nothing is held; returns the value held before, or [ABSENT]. */
    @Synchronized fun putIfAbsent(key: String, value: Long): Long = store(key, value, false)
    /** Replaces [expected] with [value]; false when something else (or nothing) is held. */
    @Synchronized fun replace(key: String, expected: Long, value: Long): Boolean {
        val i = find(key, hash(key))
        if (slots[3 * i] == 0L || slots[3 * i + 2] != expected) return false
        slots[3 * i + 2] = value
        return true
    }

    private fun store(key: String, value: Long, over: Boolean): Long {
        require(value != ABSENT)
        val h = hash(key)
        var i = find(key, h)
        if (slots[3 * i] != 0L) { val had = slots[3 * i + 2]; if (over) slots[3 * i + 2] = value; return had }
        val need = 4 + bytesOf(key)
        if ((count + 1) * 3 > cap * 2 || used + need > arena.capacity()) { rebuild(if ((count + 1) * 3 > cap * 2) cap * 2 else cap, need) { true }; i = find(key, h) }
        slots[3 * i] = h; slots[3 * i + 1] = used.toLong(); slots[3 * i + 2] = value
        writeKey(key); count++
        return ABSENT
    }

    /** Removes [key]; returns the value it held, or [ABSENT]. */
    @Synchronized fun remove(key: String): Long {
        var hole = find(key, hash(key))
        if (slots[3 * hole] == 0L) return ABSENT
        val had = slots[3 * hole + 2]
        dead += 4 + bytesOf(key); count--
        slots[3 * hole] = 0L
        var i = (hole + 1) and (cap - 1)
        while (slots[3 * i] != 0L) {
            val home = home(slots[3 * i])
            if (((i - home) and (cap - 1)) >= ((i - hole) and (cap - 1))) {
                for (w in 0..2) slots[3 * hole + w] = slots[3 * i + w]
                slots[3 * i] = 0L; hole = i
            }
            i = (i + 1) and (cap - 1)
        }
        return had
    }

    /** Drops every row whose value satisfies [drop]. */
    @Synchronized fun removeIf(drop: (Long) -> Boolean) {
        var left = 0
        for (i in 0 until cap) if (slots[3 * i] != 0L && !drop(slots[3 * i + 2])) left++
        if (left == count) return
        var c = START
        while (left * 3 > c * 2) c *= 2
        rebuild(c, 0) { !drop(it) }
    }

    /** Keeps the [keep] rows with the largest values. */
    @Synchronized fun keepLargest(keep: Int) {
        if (count <= keep) return
        if (keep <= 0) { clear(); return }
        val v = LongArray(count); var n = 0
        for (i in 0 until cap) if (slots[3 * i] != 0L) v[n++] = slots[3 * i + 2]
        v.sort()
        val floor = v[count - keep]
        var ties = keep - v.count { it > floor }   // rows at the floor value that stay
        removeIfKept { value -> if (value > floor) true else if (value == floor && ties > 0) { ties--; true } else false }
    }

    private fun removeIfKept(keep: (Long) -> Boolean) {
        val stay = BooleanArray(cap); var left = 0
        for (i in 0 until cap) if (slots[3 * i] != 0L && keep(slots[3 * i + 2])) { stay[i] = true; left++ }
        var c = START
        while (left * 3 > c * 2) c *= 2
        rebuildAt(c, 0) { stay[it] }
    }

    /** Every (key, value), unordered; [each] runs under the lock. */
    @Synchronized fun forEach(each: (String, Long) -> Unit) { for (i in 0 until cap) if (slots[3 * i] != 0L) each(keyAt(slots[3 * i + 1].toInt()), slots[3 * i + 2]) }

    @Synchronized fun clear() { slots = NativeLongs9729(3 * START); cap = START; count = 0; arena = NativeMemory9729.block(START * 64); used = 0; dead = 0 }

    private fun rebuild(newCap: Int, need: Int, keep: (Long) -> Boolean) = rebuildAt(newCap, need) { keep(slots[3 * it + 2]) }

    private inline fun rebuildAt(newCap: Int, need: Int, keep: (Int) -> Boolean) {
        val os = slots; val oa = arena; val oc = cap
        val marks = BooleanArray(oc); var live = 0L
        for (i in 0 until oc) if (os[3 * i] != 0L && keep(i)) { marks[i] = true; live += keyLength(oa, os[3 * i + 1].toInt()) }
        val room = (live + need).let { it + it / 2 }.coerceAtLeast(START * 64L)
        require(live + need <= Int.MAX_VALUE - 8192L) { "native text table is full" }
        val na = NativeMemory9729.block(room.coerceAtMost(Int.MAX_VALUE - 8192L).toInt())
        val ns = NativeLongs9729(3 * newCap)
        slots = ns; cap = newCap; count = 0
        var at = 0
        val to = na.duplicate()
        for (i in 0 until oc) if (marks[i]) {
            val from = os[3 * i + 1].toInt(); val n = keyLength(oa, from)
            val src = oa.duplicate(); src.limit(from + n); src.position(from)
            to.position(at); to.put(src)
            var s = home(os[3 * i])
            while (ns[3 * s] != 0L) s = (s + 1) and (newCap - 1)
            ns[3 * s] = os[3 * i]; ns[3 * s + 1] = at.toLong(); ns[3 * s + 2] = os[3 * i + 2]
            at += n; count++
        }
        arena = na; used = at; dead = 0
    }

    private fun home(h: Long): Int = (h xor (h ushr 32)).toInt() and (cap - 1)

    private fun find(key: String, h: Long): Int {
        var i = home(h)
        while (true) {
            val at = slots[3 * i]
            if (at == 0L || (at == h && sameKey(slots[3 * i + 1].toInt(), key))) return i
            i = (i + 1) and (cap - 1)
        }
    }

    // a key: its length in characters, negative when any is over 0xFF (then two bytes each), and the characters
    private fun wide(key: String): Boolean { for (c in key) if (c.code > 0xFF) return true; return false }
    private fun bytesOf(key: String): Int = if (wide(key)) 2 * key.length else key.length
    private fun keyLength(a: ByteBuffer, at: Int): Int { val n = a.getInt(at); return 4 + if (n < 0) -2 * n else n }
    private fun writeKey(key: String) {
        val w = wide(key)
        arena.putInt(used, if (w) -key.length else key.length)
        var p = used + 4
        for (c in key) if (w) { arena.putChar(p, c); p += 2 } else { arena.put(p, c.code.toByte()); p++ }
        used = p
    }
    private fun sameKey(at: Int, key: String): Boolean {
        val n = arena.getInt(at)
        if ((if (n < 0) -n else n) != key.length) return false
        if (n < 0) { for (i in key.indices) if (arena.getChar(at + 4 + 2 * i) != key[i]) return false }
        else for (i in key.indices) if ((arena.get(at + 4 + i).toInt() and 0xFF) != key[i].code) return false
        return true
    }
    private fun keyAt(at: Int): String {
        val n = arena.getInt(at)
        val out = CharArray(if (n < 0) -n else n)
        for (i in out.indices) out[i] = if (n < 0) arena.getChar(at + 4 + 2 * i) else (arena.get(at + 4 + i).toInt() and 0xFF).toChar()
        return String(out)
    }

    companion object {
        const val ABSENT = Long.MIN_VALUE
        private const val START = 1024
        internal fun hash(key: String): Long {
            var h = -0x340d631b7bdddcdbL
            for (c in key) h = (h xor c.code.toLong()) * 0x100000001b3L
            h = h xor (h ushr 29); h *= -0x4b47d0c5a1b2c3adL; h = h xor (h ushr 32)
            return if (h == 0L) 1L else h
        }
    }
}

/** Equal-length number rows outside the heap, each in a numbered place that is reused once given back. One monitor. */
internal class NativeRows9729(val width: Int) {
    init { require(width > 0) }
    private var data = NativeLongs9729(width * 64)
    private var places = 0
    private val free = ArrayDeque<Int>()

    @Synchronized fun add(row: DoubleArray): Int {
        require(row.size == width)
        val at = free.removeLastOrNull() ?: places++.also { data.ensure(places * width) }
        for (i in 0 until width) data[at * width + i] = row[i].toRawBits()
        return at
    }
    @Synchronized fun get(at: Int): DoubleArray { require(at in 0 until places); return DoubleArray(width) { Double.fromBits(data[at * width + it]) } }
    @Synchronized fun release(at: Int) { require(at in 0 until places); free.addLast(at) }
    @Synchronized fun bytes(): Long = data.bytes()
}

/**
 * A list of rows whose number vector is held outside the heap and put back when the row is read. [strip] is the row without its
 * numbers, [fill] the same row with them. A row whose vector has another width than the first one is kept whole.
 * The owner holds the lock, as it did for the plain list this replaces.
 */
internal class NativeRowList9729<T : Any>(
    private val numbers: (T) -> DoubleArray?, private val strip: (T) -> T, private val fill: (T, DoubleArray) -> T,
) : AbstractMutableList<T>() {
    private class Held<T>(val row: T, val at: Int)
    private val held = ArrayList<Held<T>>()
    private var store: NativeRows9729? = null
    override val size: Int get() = held.size
    fun bytes(): Long = store?.bytes() ?: 0L

    private fun pack(row: T): Held<T> {
        val x = numbers(row)
        if (x == null || x.isEmpty()) return Held(row, -1)
        val s = store ?: NativeRows9729(x.size).also { store = it }
        return if (s.width != x.size) Held(row, -1) else Held(strip(row), s.add(x))
    }
    private fun whole(h: Held<T>): T = if (h.at < 0) h.row else fill(h.row, store!!.get(h.at))
    private fun release(h: Held<T>) { if (h.at >= 0) store!!.release(h.at) }

    override fun get(index: Int): T = whole(held[index])
    /** The row without its numbers, for a reader that does not need them. */
    fun light(index: Int): T = held[index].row
    override fun add(index: Int, element: T) { held.add(index, pack(element)); modCount++ }
    override fun set(index: Int, element: T): T { val old = held[index]; val was = whole(old); val next = pack(element); held[index] = next; release(old); return was }
    override fun removeAt(index: Int): T { val old = held.removeAt(index); val was = whole(old); release(old); modCount++; return was }
    override fun removeRange(fromIndex: Int, toIndex: Int) {
        val part = held.subList(fromIndex, toIndex)
        for (h in part) release(h)
        part.clear(); modCount++
    }
    override fun clear() { held.clear(); store = null; modCount++ }
}
