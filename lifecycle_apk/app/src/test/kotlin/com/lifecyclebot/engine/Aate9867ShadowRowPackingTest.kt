package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ShadowPersist8355
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale
import java.util.Random

/** Exact preserved book bytes, including all exceptional values and half ticks. */
class Aate9867ShadowRowPackingTest {
    companion object {
        internal fun old(a: DoubleArray): String = a.joinToString(",") { v ->
            when {
                !v.isFinite() -> v.toString()
                v == Math.rint(v) && kotlin.math.abs(v) < 1e15 -> v.toLong().toString()
                else -> String.format(Locale.ROOT, "%.4f", v).trimEnd('0').trimEnd('.')
            }
        }
    }
    @Test fun ordinaryAndBoundaryBookRowsAreIdentical() {
        val rng = Random(9867)
        repeat(10_000) {
            val v = (rng.nextInt(2_000_000) - 1_000_000 + 0.5) / 10_000.0
            val a = doubleArrayOf(1.8e12 + it, v, Math.nextAfter(v, Double.NEGATIVE_INFINITY),
                Math.nextAfter(v, Double.POSITIVE_INFINITY), rng.nextDouble() * 100_000 - 50_000)
            assertEquals(old(a), ShadowPersist8355.compactRow8396(a))
        }
    }
    @Test fun malformedExtremeAndSignedZeroKeepHistoricRepresentation() {
        val a = doubleArrayOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
            -0.0, 0.0, -0.00001, 0.00001, -0.00005, 0.00005, Double.MIN_VALUE,
            -Double.MIN_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, 1e15, 1e8, 1e8 + 0.01)
        assertEquals(old(a), ShadowPersist8355.compactRow8396(a))
        assertEquals("", ShadowPersist8355.compactRow8396(doubleArrayOf()))
        val rng = Random(9854)
        repeat(5_000) {
            val a = DoubleArray(4) { Double.fromBits(rng.nextLong()) }
            assertEquals(old(a), ShadowPersist8355.compactRow8396(a))
        }
    }
}
