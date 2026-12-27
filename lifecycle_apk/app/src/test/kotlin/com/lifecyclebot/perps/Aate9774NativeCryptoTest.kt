package com.lifecyclebot.perps

import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.perps.PerpsAdvancedAI.MacdSignal
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random

/** Exercise the exact x86_64 shared object bundled in the APK. A silent reference-only run cannot pass. */
class Aate9774NativeCryptoTest {
    @Before fun load() {
        assertTrue(NativeCore9765.loadFileForTest(File("src/main/jniLibs/x86_64/libaate_core.so").absolutePath))
        NativeCrypto9774.resetForTest()
    }
    @After fun reset() = NativeCrypto9774.resetForTest()

    @Test fun observedWindowsAndEveryCrossMatchKotlinThroughNativeHandover() {
        val r = Random(9774)
        val seen = mutableSetOf<MacdSignal>()
        fun check(prices: List<Double>, period: Int = 14) {
            val expectedRsi = PerpsAdvancedAI.referenceRsi9774(prices, period)
            val expectedMacd = PerpsAdvancedAI.macdSignal8926(prices)
            val rsi = NativeCrypto9774.rsi(prices, period) { expectedRsi }
            val macd = NativeCrypto9774.macd(prices) { expectedMacd }
            assertEquals("RSI period=$period size=${prices.size}", expectedRsi.toBits(), rsi.toBits())
            assertEquals("MACD size=${prices.size}", expectedMacd, macd)
            seen.add(macd)
        }
        for (n in listOf(0, 1, 25, 26, 27, 28, 33, 34, 35, 41, 42, 50, 100, 101)) {
            check(List(n) { 100.0 })
            check(List(n) { 101.0 - it })
            check(List(n) { 1.0 + it })
        }
        check(List(35) { 100.0 } + List(14) { 99.0 - it } + 130.0)
        check(List(35) { 100.0 } + List(14) { 101.0 + it } + 70.0)
        repeat(4000) { round ->
            val n = if (round % 2 == 0) 50 else 28 + r.nextInt(73)
            val scale = Math.pow(10.0, (r.nextInt(23) - 12).toDouble())
            check(List(n) { scale * (1.0 + r.nextDouble()) }, if (round % 3 == 0) 1 + r.nextInt(n / 2) else 14)
        }
        assertEquals(MacdSignal.values().toSet(), seen)
        val line = NativeCrypto9774.line()
        assertTrue(line, line.contains("rsi=RUST(") && line.contains("macd=RUST("))
    }

    private data class Row(val index: Int, val rank: Int, val score: Int, val confidence: Int, val route: Boolean)

    @Test fun staticAndDynamicKeepEveryTieAndReadEveryAuthorityOnceInOrder() {
        val r = Random(8961)
        val edge = intArrayOf(Int.MIN_VALUE, -1, 0, 0, 1, 99, Int.MAX_VALUE)
        fun key() = edge[r.nextInt(edge.size)]
        repeat(512) { round ->
            val n = listOf(0, 1, 2, 24, 25, 26, 49, 50, 51, 2048, 2049).getOrNull(round) ?: 2 + r.nextInt(200)
            val rows = List(n) { Row(it, key(), key(), key(), r.nextBoolean()) }
            val limit = when (round % 5) { 0 -> -1; 1 -> 0; 2 -> 25; 3 -> 50; else -> Int.MAX_VALUE }
            val sorted = rows.sortedWith(compareByDescending<Row> { it.rank }
                .thenByDescending { it.score }.thenByDescending { it.confidence })
            val (canRoute, study) = sorted.partition { it.route }
            val reads = IntArray(n)
            val routed = ArrayList<Int>()
            val selected = CryptoSignalPriority8961.order(rows, limit, { reads[it.index]++; it.rank },
                { it.score }, { it.confidence }, { routed.add(it.index); it.route })
            assertEquals("batch=$round", (canRoute + study).take(limit.coerceAtLeast(0)), selected)
            assertEquals(sorted.map { it.index }, routed)
            assertTrue(reads.all { it == 1 })
        }
        val line = NativeCrypto9774.line()
        assertTrue(line, line.contains("rank=RUST("))
    }

    @Test fun mismatchMissingSymbolAndFailedRecheckEachReturnTheKotlinValuePermanently() {
        fun verify(check: NativeCrypto9774.Check, native: (ByteBuffer) -> Double?) {
            assertEquals(2.0, check.run({ 2.0 }, native), 0.0)
            assertEquals(3.0, check.run({ 3.0 }) { fail("JNI retried after failure"); null }, 0.0)
        }
        verify(NativeCrypto9774.Check(8)) { Math.nextUp(2.0) }
        verify(NativeCrypto9774.Check(8)) { throw UnsatisfiedLinkError("missing export") }
        verify(NativeCrypto9774.Check(8)) { null }
        val check = NativeCrypto9774.Check(8)
        repeat(200) { assertEquals(1.0, check.run({ 1.0 }) { 1.0 }, 0.0) }
        repeat(7) { assertEquals(1.0, check.run({ fail("proven interval"); 1.0 }) { 1.0 }, 0.0) }
        verify(check) { 2.1 } // call 208 is a periodic reference check
    }

    @Test fun badDirectBuffersAndCountsAreRejectedBeforeArithmeticOrPointerUse() {
        val short = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder())
        for (w in listOf(short, ByteBuffer.allocate(4096))) {
            assertEquals(-1, NativeCore9765.cryptoRank9774(w, 2))
            assertEquals(-1, NativeCore9765.cryptoMacd9774(w, 26))
            assertTrue(NativeCore9765.cryptoRsi9774(w, 28, 14).isNaN())
        }
        for (n in listOf(Int.MIN_VALUE, -1, 0, Int.MAX_VALUE)) {
            assertEquals(-1, NativeCore9765.cryptoRank9774(short, n))
            assertEquals(-1, NativeCore9765.cryptoMacd9774(short, n))
            assertTrue(NativeCore9765.cryptoRsi9774(short, n, 14).isNaN())
        }
    }
}
