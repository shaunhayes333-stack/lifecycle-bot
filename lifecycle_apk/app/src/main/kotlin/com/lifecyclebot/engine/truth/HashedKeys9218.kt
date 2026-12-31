package com.lifecyclebot.engine.truth

/**
 * V5.0.9218 §A_SEEN_KEY_IS_EIGHT_BYTES — a "have I counted this already" set that only ever answers add / size / clear
 * held every key as its own String: FilterLedger9078.seen held 5.3 MB at 10 minutes up and 5.7 MB at 1 h 54 min in the
 * owner's heap maps (3 Dec 04:51 and 2 Dec 12:27), each key a `mint|lane|rule` text of ~100 bytes behind a map node,
 * with a ceiling of 400,000 keys (about 44 MB), and every call built the key's text before asking (DATA_MAP §324).
 * The same set is kept here as 64-bit hashes of the same parts in one primitive array: 8 bytes a key, nothing built to
 * ask. Two different keys share a hash about once in 2^64 / n pairs (400,000 keys: under 1 in 100 million that any two
 * collide); a collision would make one row read as already counted.
 */
class HashedKeys9218(initialSlots: Int = 1 shl 12) {
    private var table = LongArray(slotsFor(initialSlots))
    private var count = 0

    /** True when [hash] was not in the set (it is now). */
    @Synchronized fun add(hash: Long): Boolean {
        val h = if (hash == 0L) 1L else hash   // 0 marks an empty slot
        if ((count + 1) * 10L > table.size * 7L) grow()
        if (!place(table, h)) return false
        count++
        return true
    }

    @get:Synchronized val size: Int get() = count

    /** V5.0.9957 — every hash held, for FilterLedger9078's file. */
    @Synchronized fun toArray9957(): LongArray { val out = LongArray(count); var j = 0; for (v in table) if (v != 0L) out[j++] = v; return out }

    @Synchronized fun clear() { java.util.Arrays.fill(table, 0L); count = 0 }

    private fun grow() {
        val next = LongArray(table.size shl 1)
        for (v in table) if (v != 0L) place(next, v)
        table = next
    }

    companion object {
        private const val OFFSET = -0x340d631b7bdddcdbL   // FNV-1a 64 offset basis
        private const val PRIME = 0x100000001b3L

        private fun slotsFor(n: Int): Int { var s = 16; while (s < n) s = s shl 1; return s }

        private fun place(t: LongArray, h: Long): Boolean {
            val mask = t.size - 1
            var i = (h xor (h ushr 29)).toInt() and mask
            while (true) {
                val v = t[i]
                if (v == 0L) { t[i] = h; return true }
                if (v == h) return false
                i = (i + 1) and mask
            }
        }

        /** Pure: [h] carried over [s] and a part separator (so "ab","c" and "a","bc" differ). */
        fun mix9218(h: Long, s: String): Long {
            var x = h
            for (i in 0 until s.length) x = (x xor s[i].code.toLong()) * PRIME
            return (x xor 0x1fL) * PRIME
        }

        /** Pure: the hash of the three parts in order — what `"$a|$b|$c"` identified, without building it. */
        fun hash9218(a: String, b: String, c: String): Long = mix9218(mix9218(mix9218(OFFSET, a), b), c)
    }
}
