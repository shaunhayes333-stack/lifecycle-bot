package com.lifecyclebot.engine.truth

/** A compute-only port of the R600 wallet churn rule. Prove against the original Kotlin first,
 * continue sampling, and permanently fall back on any disagreement. Nothing here arms a wallet. */
internal object NativeWalletGrade9863 {
    internal const val PROVE_N = 64L
    private const val SAMPLE_EVERY = 64L
    private const val MAX_ROWS = 16_384
    private class Scratch(var cap: Int = 0) {
        var keys = IntArray(0); var counts = IntArray(0); var totals = DoubleArray(0); var out = IntArray(0)
        fun ensure(n: Int) {
            if (cap >= n * 2) return
            var size = 2
            while (size < n * 2) size *= 2
            keys = IntArray(size); counts = IntArray(size); totals = DoubleArray(size * 2); out = IntArray(size / 2)
            cap = size
        }
    }
    private val scratch = ThreadLocal.withInitial { Scratch() }
    private var checked = 0L
    private var attempts = 0L
    private var nativeUsed = 0L
    private var fallback = 0L
    private var mismatch = false

    internal fun native(wallet: IntArray, sol: DoubleArray, buy: BooleanArray, n: Int): Set<Int>? {
        if (n < 0 || n > MAX_ROWS || wallet.size < n || sol.size < n || buy.size < n || !NativeCore9765.loaded()) return null
        if (n == 0) return emptySet()
        return try {
            val s = scratch.get(); s.ensure(n)
            val count = NativeCore9765.walletBumps(wallet, sol, buy, n, s.keys, s.counts, s.totals, s.out)
            if (count !in 0..n) null else if (count == 0) emptySet() else HashSet<Int>(count * 2).also { out ->
                for (i in 0 until count) out.add(s.out[i])
            }
        } catch (_: Throwable) { null }
    }

    @Synchronized
    fun read(wallet: IntArray, sol: DoubleArray, buy: BooleanArray, n: Int, reference: () -> Set<Int>): Set<Int> {
        if (mismatch) { fallback++; return reference() }
        val r = native(wallet, sol, buy, n) ?: run { fallback++; return reference() }
        attempts++
        if (checked < PROVE_N || attempts % SAMPLE_EVERY == 0L) {
            val k = reference()
            if (r != k) { mismatch = true; fallback++ } else checked++
            return k
        }
        nativeUsed++
        return r
    }

    @Synchronized fun line(): String = "nativeWalletGrade9863{${if (mismatch) "KOTLIN_AFTER_MISMATCH" else if (checked < PROVE_N) "PROVING" else "RUST"} checked=$checked native=$nativeUsed fallback=$fallback mismatch=$mismatch}"
    @Synchronized internal fun resetForTest() { checked = 0; attempts = 0; nativeUsed = 0; fallback = 0; mismatch = false }
}
