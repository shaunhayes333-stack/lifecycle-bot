package com.lifecyclebot.engine.truth

import java.nio.ByteBuffer

/** V5.0.9765 — native/aate_core (Rust, about 6 KB, no libc): the entry points. It makes no Java object: every buffer is the caller's and is reused where it can be. */
object NativeCore9765 {
    const val ABI = 9814   // V5.0.9814: buyerFlow added (9811: caseNearest; 9792: slimRows; was 9765)
    external fun abi(): Int
    external fun hunterScore(model: ByteBuffer, work: ByteBuffer, n: Int, thrIdx: Int, lnCap: Double): Double
    /** The key as four little-endian longs: 1 on the ed25519 curve, 0 off it. */
    external fun onCurve(a: Long, b: Long, c: Long, d: Long): Int
    /** [json] (a shared-database answer) as rows; the words written into [out], or a negative code. */
    external fun readRows(json: ByteArray, out: LongArray): Int
    /** V5.0.9792 — the whole lines of [input] up to [len] as slim research rows (HoursSlim9597) into [out]: read << 32 | written, or negative. */
    external fun slimRows(input: ByteArray, len: Int, out: ByteArray): Long
    /** V5.0.9811 (R272) — the case book's [k] nearest packed rows to [q] closed by [now] (CaseBook9794): the count in [out], or negative. */
    external fun caseNearest(q: DoubleArray, rows: DoubleArray, n: Int, now: Double, k: Int, out: IntArray): Int
    /** V5.0.9814 — BuyerFlow8666's last-minute view over packed rows: 1 with [out] filled, 0 for no fresh view, negative on bad input. */
    external fun buyerFlow(at: LongArray, sol: DoubleArray, widx: IntArray, flags: ByteArray, n: Int, identified: ByteArray, k: Int,
                           scratch: DoubleArray, now: Long, minAge: Long, out: DoubleArray): Int
    /** One tree of TreeRanker8737, grown in the caller's buffers; the node count, or -1. */
    external fun growTree(d: ByteBuffer, ix: ByteBuffer, bins: ByteBuffer): Int

    @Volatile private var state = 0   // 0 not tried, 1 loaded, 2 absent
    @Volatile internal var why = "-"

    fun loaded(): Boolean {
        if (state == 0) synchronized(this) { if (state == 0) load { System.loadLibrary("aate_core") } }
        return state == 1
    }

    internal fun loadFileForTest(path: String): Boolean = synchronized(this) { load { System.load(path) }; state == 1 }

    private fun load(open: () -> Unit) {
        state = try { open(); if (abi() == ABI) 1 else { why = "ABI"; 2 } } catch (t: Throwable) { why = t.javaClass.simpleName; 2 }
    }
}
