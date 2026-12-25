package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9729 §ONE_STRING_PER_ADDRESS. Every trade, vault and pool message names the same few thousand coins, pools and
 * traders, and each message copied the 32 bytes out, encoded them through a big-integer division and kept its own String of
 * the same address (2.1 million Strings in the phone's heap map). An address already seen is now answered with the String
 * made the first time, without allocating; a new one is encoded in place.
 *
 * Direct-mapped: an address owns one slot by its bytes, a newcomer takes the slot over. Only public addresses read from
 * chain data come here, never a key or a signature.
 */
object AddressText9729 {
    private const val SLOTS = 8_192
    private const val LIMB = 656_356_768L   // 58^5
    private val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz".toCharArray()

    private class Held(val a: Long, val b: Long, val c: Long, val d: Long, val text: String)
    // An entry's fields are final, so a reader sees a whole entry or none.
    private val slots = arrayOfNulls<Held>(SLOTS)
    private val served = AtomicLong()
    private val encoded = AtomicLong()

    private class Work { val limbs = LongArray(9); val out = CharArray(80) }
    private val work = ThreadLocal.withInitial { Work() }

    private fun long(b: ByteArray, at: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[at + i].toLong() and 0xFF)
        return v
    }

    /** The address in the 32 bytes of [data] from [off]; throws when they are not all there. */
    fun at(data: ByteArray, off: Int): String {
        if (off < 0 || off + 32 > data.size) throw IndexOutOfBoundsException("address at $off of ${data.size}")
        val a = long(data, off); val b = long(data, off + 8); val c = long(data, off + 16); val d = long(data, off + 24)
        var h = (a xor (b * -0x61c8864680b583ebL)) + (c xor (d * -0x3d4d51c2d82b14b1L))
        h = h xor (h ushr 32); h = h xor (h ushr 15)
        val slot = (h and (SLOTS - 1).toLong()).toInt()
        slots[slot]?.let { if (it.a == a && it.b == b && it.c == c && it.d == d) { served.incrementAndGet(); return it.text } }
        val text = encode(a, b, c, d)
        encoded.incrementAndGet()
        slots[slot] = Held(a, b, c, d, text)
        return text
    }

    private fun encode(a: Long, b: Long, c: Long, d: Long): String {
        val w = work.get()!!
        val limbs = w.limbs
        limbs.fill(0L)
        for (word in 0 until 8) {
            val whole = when (word shr 1) { 0 -> a; 1 -> b; 2 -> c; else -> d }
            var carry = if (word and 1 == 0) whole ushr 32 else whole and 0xFFFF_FFFFL
            for (j in 8 downTo 0) {
                carry += limbs[j] shl 32
                limbs[j] = carry % LIMB
                carry /= LIMB
            }
        }
        var zeros = 0
        while (zeros < 32) {
            val whole = when (zeros shr 3) { 0 -> a; 1 -> b; 2 -> c; else -> d }
            if ((whole ushr (56 - 8 * (zeros and 7))) and 0xFFL != 0L) break
            zeros++
        }
        val out = w.out
        // the digits stand at 32..76, room before them for the leading ones
        for (j in 0 until 9) {
            var v = limbs[j]
            for (k in 4 downTo 0) { out[32 + j * 5 + k] = ALPHABET[(v % 58).toInt()]; v /= 58 }
        }
        var from = 32
        while (from < 77 && out[from] == '1') from++
        repeat(zeros) { out[--from] = '1' }
        return String(out, from, 77 - from)
    }

    fun line(): String = "addressText9729{served=${served.get()} encoded=${encoded.get()}}"
}
