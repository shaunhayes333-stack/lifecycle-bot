package com.lifecyclebot.engine.truth

import java.nio.ByteBuffer
import java.nio.ByteOrder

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

/**
 * V5.0.9765 §THE_HUNTER_SCORES_IN_RUST — owner, 27 Dec 2026: "the scanners hunters and runner Hunter need rebuilding. same deal move
 * them to rust or something super fast". RunnerHunter9230's bar readings and its trees, computed in native/aate_core from one
 * reused buffer. The Kotlin stays the reference: the phone runs both until [PROVE_N] answers in a row were the same to the
 * last bit, then the Rust answer is served and every [RECHECK_EVERY]th is still compared. One difference puts the Kotlin back for
 * good and is counted. No threshold, score or gate changes: the same number, computed elsewhere.
 */
internal object NativeHunter9765 {
    const val PROVE_N = 200
    private const val RECHECK_EVERY = 16
    private const val INPUTS = 45
    private const val MARKET_INPUTS = 34
    private const val BAR = 9
    private const val MAX_BARS = 400   // an hour of 10 s bars is 360

    class Read(val x: DoubleArray, val score: Double)

    private val work: ByteBuffer by lazy { ByteBuffer.allocateDirect((INPUTS + MAX_BARS * BAR) * 8).order(ByteOrder.nativeOrder()) }
    private var packedFor: RunnerHunter9230.Model9230? = null
    private var packed: ByteBuffer? = null
    private var same = 0
    private var served = 0L
    private var compared = 0L
    @Volatile private var mismatches = 0L
    private var tooLong = 0L

    /** The 45 inputs at the last bar and the model's score: Rust once proven on this phone, else the Kotlin's. */
    @Synchronized fun read(m: RunnerHunter9230.Model9230, bars: List<DoubleArray>, thrIdx: Int, fact: DoubleArray?, dev: DoubleArray?): Read {
        if (mismatches > 0L || bars.isEmpty() || !NativeCore9765.loaded()) return kotlin(m, bars, thrIdx, fact, dev)
        if (bars.size > MAX_BARS) { tooLong++; return kotlin(m, bars, thrIdx, fact, dev) }
        val n = native(m, bars, thrIdx, fact, dev) ?: return kotlin(m, bars, thrIdx, fact, dev)
        served++
        if (same >= PROVE_N && served % RECHECK_EVERY != 0L) return n
        val k = kotlin(m, bars, thrIdx, fact, dev)
        compared++
        if (identical(n, k)) same++ else { mismatches++; same = 0 }
        return k
    }

    private fun kotlin(m: RunnerHunter9230.Model9230, bars: List<DoubleArray>, thrIdx: Int, fact: DoubleArray?, dev: DoubleArray?): Read {
        val x = RunnerHunter9230.features9230(bars, bars.size - 1, thrIdx, fact, dev)
        return Read(x, m.predict(x))
    }

    internal fun native(m: RunnerHunter9230.Model9230, bars: List<DoubleArray>, thrIdx: Int, fact: DoubleArray?, dev: DoubleArray?): Read? {
        if (m.names.size != INPUTS) return null
        if (packedFor !== m) { packed = m.packed9765(); packedFor = m }
        val model = packed ?: return null
        val d = work.asDoubleBuffer()
        d.position(MARKET_INPUTS)
        for (i in 0 until 3) d.put(dev?.getOrNull(i) ?: Double.NaN)
        for (i in 0 until INPUTS - MARKET_INPUTS - 3) d.put(fact?.getOrNull(i) ?: Double.NaN)
        for (b in bars) { if (b.size != BAR) return null; d.put(b) }
        val lnCap = kotlin.math.ln(bars[bars.size - 1][4] * 1.0e9)
        val score = NativeCore9765.hunterScore(model, work, bars.size, thrIdx, lnCap)
        val x = DoubleArray(INPUTS)
        d.position(0); d.get(x)
        return Read(x, score)
    }

    internal fun identical(a: Read, b: Read): Boolean = a.x.size == b.x.size &&
        java.lang.Double.doubleToLongBits(a.score) == java.lang.Double.doubleToLongBits(b.score) &&
        a.x.indices.all { java.lang.Double.doubleToLongBits(a.x[it]) == java.lang.Double.doubleToLongBits(b.x[it]) }

    @Synchronized fun line(): String = "nativeHunter9765{${if (mismatches > 0L) "KOTLIN_AFTER_MISMATCH" else if (!NativeCore9765.loaded()) "KOTLIN_NO_LIBRARY:${NativeCore9765.why}" else if (same >= PROVE_N) "RUST" else "PROVING $same/$PROVE_N"} " +
        "computed=$served compared=$compared mismatches=$mismatches tooLong=$tooLong}"

    @Synchronized internal fun resetForTest() { packedFor = null; packed = null; same = 0; served = 0; compared = 0; mismatches = 0; tooLong = 0 }
}
