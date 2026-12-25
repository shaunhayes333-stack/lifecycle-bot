package com.lifecyclebot.engine.truth

/**
 * V5.0.9729 — address -> Long, the address held as its 32 bytes, 40 bytes a slot outside the heap ([NativeMemory9729]).
 *
 * 5.0.9728 phone, 25 Dec: 51,703 pump.fun mints and 23,332 quote pairs were held as String -> boxed value map nodes, about
 * 230 bytes each, in a heap whose lowest point was 427 of 512 MB. The exact address is kept (base58 decodes and encodes back
 * to the same text), so two addresses never share a row. Text that is not the base58 form of 32 bytes is held as text.
 */
internal class AddressMap9729 {
    private var keys = NativeLongs9729(4 * START)
    private var vals = absent(START)
    private var cap = START
    private var count = 0
    private val other = HashMap<String, Long>()

    @Synchronized fun size(): Int = count + other.size
    @Synchronized fun bytes(): Long = keys.bytes() + vals.bytes()
    private fun absent(n: Int) = NativeLongs9729(n).also { for (i in 0 until n) it[i] = ABSENT }

    /** The value held for [address], or [ABSENT]. */
    fun get(address: String): Long {
        val k = SCRATCH.get()!!
        if (!decode(address, k)) return synchronized(this) { other[address] ?: ABSENT }
        return synchronized(this) { vals[slot(k)] }
    }

    fun contains(address: String): Boolean = get(address) != ABSENT

    /** Holds [value] for [address]; returns the value held before, or [ABSENT]. */
    fun put(address: String, value: Long): Long = store(address, value, replace = true)

    /** Holds [value] only when nothing is held; returns the value held before, or [ABSENT]. */
    fun putIfAbsent(address: String, value: Long): Long = store(address, value, replace = false)

    private fun store(address: String, value: Long, replace: Boolean): Long {
        require(value != ABSENT)
        val k = SCRATCH.get()!!
        if (!decode(address, k)) return synchronized(this) {
            val prior = other[address] ?: ABSENT
            if (prior == ABSENT || replace) other[address] = value
            prior
        }
        return synchronized(this) {
            var i = slot(k)
            val prior = vals[i]
            if (prior == ABSENT) {
                if ((count + 1) * 3 > cap * 2) { resize(cap * 2) { true }; i = slot(k) }
                for (w in 0 until 4) keys[i * 4 + w] = k[w]
                vals[i] = value; count++
            } else if (replace) vals[i] = value
            prior
        }
    }

    /** Keeps the rows whose value satisfies [keep]. */
    @Synchronized fun retain(keep: (Long) -> Boolean) {
        other.values.removeAll { !keep(it) }
        var left = 0
        for (i in 0 until cap) if (vals[i] != ABSENT && keep(vals[i])) left++
        var c = START
        while (left * 3 > c * 2) c *= 2
        resize(c, keep)
    }

    /** Every held value (unordered copy). */
    @Synchronized fun values(): LongArray {
        val out = LongArray(size()); var n = 0
        for (i in 0 until cap) if (vals[i] != ABSENT) out[n++] = vals[i]
        for (v in other.values) out[n++] = v
        return out
    }

    /** Every held (address, value), from a copy taken under the lock. */
    fun forEach(each: (String, Long) -> Unit) {
        val k: LongArray; val v: LongArray; val o: Map<String, Long>
        synchronized(this) {
            k = LongArray(4 * count); v = LongArray(count); o = HashMap(other)
            var n = 0
            for (i in 0 until cap) if (vals[i] != ABSENT) { for (w in 0 until 4) k[4 * n + w] = keys[4 * i + w]; v[n++] = vals[i] }
        }
        for (i in v.indices) each(encode(k, i * 4), v[i])
        for ((a, x) in o) each(a, x)
    }

    @Synchronized fun clear() { keys = NativeLongs9729(4 * START); vals = absent(START); cap = START; count = 0; other.clear() }

    private fun slot(k: LongArray): Int {
        val mask = cap - 1
        var h = (k[0] xor (k[1] * 31) xor (k[2] * 961) xor (k[3] * 29_791)) * -0x61c8864680b583ebL
        h = h xor (h ushr 32)
        var i = h.toInt() and mask
        while (vals[i] != ABSENT) {
            val b = i * 4
            if (keys[b] == k[0] && keys[b + 1] == k[1] && keys[b + 2] == k[2] && keys[b + 3] == k[3]) return i
            i = (i + 1) and mask
        }
        return i
    }

    private fun resize(to: Int, keep: (Long) -> Boolean) {
        val ok = keys; val ov = vals; val oc = cap; val k = LongArray(4)
        keys = NativeLongs9729(4 * to); vals = absent(to); cap = to; count = 0
        for (i in 0 until oc) if (ov[i] != ABSENT && keep(ov[i])) {
            for (w in 0 until 4) k[w] = ok[i * 4 + w]
            val s = slot(k)
            for (w in 0 until 4) keys[s * 4 + w] = k[w]
            vals[s] = ov[i]; count++
        }
    }

    companion object {
        const val ABSENT = Long.MIN_VALUE
        private const val START = 512
        private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        private val DIGIT = IntArray(128) { ALPHABET.indexOf(it.toChar()) }
        private val SCRATCH = object : ThreadLocal<LongArray>() { override fun initialValue() = LongArray(12) }

        /** Pure: [address]'s 32 bytes into k[0..3] (k[4..11] is working room); false when it is not the base58 text of 32 bytes. */
        fun decode(address: String, k: LongArray): Boolean {
            val n = address.length
            if (n !in 32..44) return false
            java.util.Arrays.fill(k, 0L)
            var ones = 0
            for (at in 0 until n) {
                val c = address[at].code
                val d = if (c < 128) DIGIT[c] else -1
                if (d < 0) return false
                if (d == 0 && ones == at) ones++
                var carry = d.toLong()
                for (w in 11 downTo 4) { val x = k[w] * 58L + carry; k[w] = x and 0xffffffffL; carry = x ushr 32 }
                if (carry != 0L) return false
            }
            for (w in 0 until 4) k[w] = (k[4 + 2 * w] shl 32) or k[5 + 2 * w]
            return ones == leadingZeroBytes(k, 0)
        }

        private fun leadingZeroBytes(k: LongArray, at: Int): Int {
            var z = 0
            for (w in 0 until 4) { val b = java.lang.Long.numberOfLeadingZeros(k[at + w]) / 8; z += b; if (b < 8) break }
            return z
        }

        /** Pure: the base58 text of the 32 bytes at k[at..at+3]. */
        fun encode(k: LongArray, at: Int): String {
            val w = LongArray(8) { if (it % 2 == 0) k[at + it / 2] ushr 32 else k[at + it / 2] and 0xffffffffL }
            val out = CharArray(44 + 1); var p = out.size
            while (w.any { it != 0L }) {
                var rem = 0L
                for (i in 0 until 8) { val x = (rem shl 32) or w[i]; w[i] = x / 58L; rem = x % 58L }
                out[--p] = ALPHABET[rem.toInt()]
            }
            repeat(leadingZeroBytes(k, at)) { out[--p] = '1' }
            return String(out, p, out.size - p)
        }
    }
}
