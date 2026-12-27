package com.lifecyclebot.engine.truth

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * V5.0.9765 §THE_TREES_GROW_IN_RUST — TreeRanker8737's fit (every ranker the phone trains on its own coins) spends its time adding
 * histograms. native/aate_core grows the tree from one copy of the bins, a byte each instead of four. The sums are taken
 * in the same order, so it is the same tree to the last bit: the first [PROVE_TREES] of a process and every [RECHECK_EVERY]th
 * after are grown by the Kotlin too and compared; one difference puts the Kotlin back for good and is counted.
 */
internal object NativeTrees9765 {
    private const val PROVE_TREES = 10L
    private const val RECHECK_EVERY = 50L
    private const val HEAD = 9
    private const val NODE = 6
    private val grown = java.util.concurrent.atomic.AtomicLong()
    private val same = java.util.concurrent.atomic.AtomicLong()
    @Volatile private var mismatches = 0L

    class Fit internal constructor(private val n: Int, private val nf: Int, private val bins: ByteBuffer, private val d: ByteBuffer, private val ix: ByteBuffer) {
        /** The tree, or null when the caller must grow it itself. [kotlin] is asked only for a comparison. */
        fun grow(g: DoubleArray, rows: IntArray, feats: IntArray, kotlin: () -> TreeRanker8737.Tree): TreeRanker8737.Tree? {
            if (mismatches > 0L) return null
            val t = tree(g, rows, feats) ?: return null
            val k = grown.incrementAndGet()
            if (k > PROVE_TREES && k % RECHECK_EVERY != 0L) return t
            val ref = kotlin()
            if (identical(t, ref)) same.incrementAndGet() else synchronized(NativeTrees9765) { mismatches++ }
            return ref
        }

        internal fun tree(g: DoubleArray, rows: IntArray, feats: IntArray): TreeRanker8737.Tree? {
            val w = d.asDoubleBuffer()
            w.put(2, rows.size.toDouble()); w.put(3, feats.size.toDouble())
            w.position(HEAD); w.put(g, 0, n)
            ix.asIntBuffer().apply { put(rows); position(2 * rows.size); put(feats) }
            val nodes = NativeCore9765.growTree(d, ix, bins)
            if (nodes < 1) return null
            val at = HEAD + 2 * n
            fun ints(j: Int) = IntArray(nodes) { w.get(at + it * NODE + j).toInt() }
            return TreeRanker8737.Tree(ints(0), ints(1), BooleanArray(nodes) { w.get(at + it * NODE + 2) != 0.0 }, ints(3), ints(4), DoubleArray(nodes) { w.get(at + it * NODE + 5) })
        }
    }

    /** The bins and weights of one fit, as the Rust reads them; null when the library or the memory is not there. */
    fun open(bins: Array<IntArray>, w: DoubleArray, binCount: Int, depth: Int, minLeaf: Double, l2: Double, lr: Double): Fit? {
        val n = bins.size; val nf = bins.firstOrNull()?.size ?: 0
        if (mismatches > 0L || n == 0 || nf == 0 || w.size != n || n.toLong() * nf > MAX_BYTES || !NativeCore9765.loaded()) return null
        return try {
            val b = ByteBuffer.allocateDirect(n * nf)
            for (i in 0 until n) { val r = bins[i]; for (f in 0 until nf) b.put(f * n + i, r[f].toByte()) }
            val d = ByteBuffer.allocateDirect((HEAD + 2 * n + (1 shl (depth + 1)) * NODE) * 8).order(ByteOrder.nativeOrder())
            d.asDoubleBuffer().apply {
                put(doubleArrayOf(n.toDouble(), nf.toDouble(), 0.0, 0.0, binCount.toDouble(), depth.toDouble(), minLeaf, l2, lr))
                position(HEAD + n); put(w)
            }
            Fit(n, nf, b, d, ByteBuffer.allocateDirect((2 * n + nf) * 4).order(ByteOrder.nativeOrder()))
        } catch (_: OutOfMemoryError) { null }
    }
    private const val MAX_BYTES = 16_000_000L

    internal fun identical(a: TreeRanker8737.Tree, b: TreeRanker8737.Tree): Boolean = a.feat.contentEquals(b.feat) && a.split.contentEquals(b.split) &&
        a.nanLeft.contentEquals(b.nanLeft) && a.left.contentEquals(b.left) && a.right.contentEquals(b.right) && a.value.size == b.value.size &&
        a.value.indices.all { java.lang.Double.doubleToLongBits(a.value[it]) == java.lang.Double.doubleToLongBits(b.value[it]) }

    fun line(): String = "nativeTrees9765{grown=${grown.get()} compared=${same.get()} mismatches=$mismatches}"

    internal fun resetForTest() { grown.set(0); same.set(0); mismatches = 0 }
}
