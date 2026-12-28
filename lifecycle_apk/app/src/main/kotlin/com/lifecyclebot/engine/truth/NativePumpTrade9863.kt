package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/** Lossless Rust reader of raw fields. Existing Kotlin result remains the reference
 * and fallback; no changes to quote mint, fee, source timestamp or venue proof. */
object NativePumpTrade9863 {
    private val disc = byteArrayOf(189.toByte(), 219.toByte(), 127, 211.toByte(), 78, 230.toByte(), 97, 238.toByte())
    private val fields = ThreadLocal.withInitial { LongArray(8) }
    private val reference = ThreadLocal.withInitial { LongArray(8) }
    private val calls = AtomicLong()
    @Volatile private var usable = true

    internal fun kotlinFields(b: ByteArray, out: LongArray): Int {
        if (out.size < 8) return -1
        if (b.size < 113) return 0
        for (i in 0 until 8) if (b[i] != disc[i]) return 0
        fun word(off: Int): Long {
            var v = 0L
            for (k in 7 downTo 0) v = (v shl 8) or (b[off + k].toLong() and 0xffL)
            return v
        }
        out[0] = word(40); out[1] = word(48); out[2] = word(89)
        out[3] = word(97); out[4] = word(105)
        val real = b.size >= 129
        out[5] = if (real) word(113) else 0L
        out[6] = if (real) word(121) else 0L
        out[7] = if (b[56].toInt() == 1) 1L else 0L
        return if (real) 2 else 1
    }

    /** Output is thread-local, valid only until the next read on this thread. */
    fun read(b: ByteArray): LongArray? {
        val out = fields.get()!!
        if (usable && NativeCore9765.loaded()) {
            val rc = try { NativeCore9765.pumpTradeFields(b, out) } catch (_: Throwable) { -1 }
            if (rc in 0..2) {
                val n = calls.incrementAndGet()
                if (n <= 64 || n % 4096L == 0L) {
                    val ref = reference.get()!!
                    val expected = kotlinFields(b, ref)
                    if (rc != expected || (rc != 0 && !out.contentEquals(ref))) {
                        usable = false
                        return if (expected > 0) ref else null
                    }
                }
                return if (rc > 0) out else null
            }
            usable = false
        }
        return if (kotlinFields(b, out) > 0) out else null
    }

    fun unsigned(v: Long): Double =
        if (v < 0) v.toDouble() + 18446744073709551616.0 else v.toDouble()
}
