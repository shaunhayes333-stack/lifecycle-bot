package com.lifecyclebot.perps

import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.perps.PerpsAdvancedAI.MacdSignal
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The JNI buffers contain only prices or snapshotted sort keys. Position and route decisions stay in Kotlin. */
internal object NativeCrypto9774 {
    const val PROVE_N = 200
    private const val MAX_PRICES = 100
    private const val MAX_ROWS = 2048

    /** One check and one reusable direct buffer per calculation. Never retry a broken JNI method in this process. */
    internal class Check(bytes: Int) {
        private val work by lazy { ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()) }
        private var calls = 0L
        private var comparisons = 0L
        private var disabled: String? = null

        @Synchronized fun <T : Any> run(reference: () -> T, native: (ByteBuffer) -> T?): T {
            if (disabled != null || !NativeCore9765.loaded()) return reference()
            val answer = try { native(work) } catch (_: LinkageError) { null }
                catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
            if (answer == null) {
                disabled = "JNI_FAILED"
                return reference()
            }
            calls++
            if (comparisons >= PROVE_N && calls % 16L != 0L) return answer
            val expected = reference()
            comparisons++
            // Boxed Double equality is bit-exact. Ranked rows use identity to distinguish equal-valued signals.
            if (answer != expected) disabled = "MISMATCH"
            return expected
        }

        @Synchronized fun line(): String {
            val mode = disabled ?: when {
                !NativeCore9765.loaded() -> "NO_LIBRARY"
                comparisons < PROVE_N -> "PROVING"
                else -> "RUST"
            }
            return "$mode($calls/$comparisons)"
        }

        @Synchronized fun resetForTest() { calls = 0; comparisons = 0; disabled = null }
    }

    private val rank = Check(MAX_ROWS * 16)
    private val rsi = Check(MAX_PRICES * 8)
    private val macd = Check(MAX_PRICES * 8)

    fun <T> order(rows: List<CryptoSignalPriority8961.Ranked<T>>,
                  reference: () -> List<CryptoSignalPriority8961.Ranked<T>>): List<CryptoSignalPriority8961.Ranked<T>> {
        val n = rows.size
        if (n !in 2..MAX_ROWS) return reference()
        return rank.run(reference) { w ->
            var at = 0
            for (row in rows) {
                w.putInt(at, row.record)
                w.putInt(at + 4, row.score)
                w.putInt(at + 8, row.confidence)
                at += 12
            }
            if (NativeCore9765.cryptoRank9774(w, n) != n) return@run null
            val sorted = ArrayList<CryptoSignalPriority8961.Ranked<T>>(n)
            var previous = -1
            repeat(n) {
                val index = w.getInt(at + 4 * it)
                val row = rows.getOrNull(index) ?: return@run null
                // Strict order (including original index) proves a full permutation even between reference checks.
                if (previous >= 0) {
                    val cmp = CryptoSignalPriority8961.compare(rows[previous], row)
                    if (cmp > 0 || (cmp == 0 && previous >= index)) return@run null
                }
                sorted.add(row)
                previous = index
            }
            sorted
        }
    }

    private fun putPrices(w: ByteBuffer, prices: List<Double>) {
        for (i in prices.indices) w.putDouble(i * 8, prices[i])
    }

    fun rsi(prices: List<Double>, period: Int, reference: () -> Double): Double {
        if (prices.size > MAX_PRICES || period !in 1..(prices.size / 2)) return reference()
        return rsi.run(reference) { w ->
            putPrices(w, prices)
            NativeCore9765.cryptoRsi9774(w, prices.size, period).takeIf { it in 5.0..95.0 }
        }
    }

    fun macd(prices: List<Double>, reference: () -> MacdSignal): MacdSignal {
        if (prices.size !in 26..MAX_PRICES) return reference()
        return macd.run(reference) { w ->
            putPrices(w, prices)
            when (NativeCore9765.cryptoMacd9774(w, prices.size)) {
                0 -> MacdSignal.NEUTRAL
                1 -> MacdSignal.BULLISH_CROSS
                2 -> MacdSignal.BEARISH_CROSS
                3 -> MacdSignal.BULLISH
                4 -> MacdSignal.BEARISH
                else -> null
            }
        }
    }

    fun line(): String = "nativeCrypto9774{rank=${rank.line()} rsi=${rsi.line()} macd=${macd.line()}}"
    internal fun resetForTest() { rank.resetForTest(); rsi.resetForTest(); macd.resetForTest() }
}
