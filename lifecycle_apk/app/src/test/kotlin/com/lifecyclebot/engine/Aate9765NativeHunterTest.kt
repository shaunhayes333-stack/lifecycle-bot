package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.engine.truth.NativeHunter9765
import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Random

/** V5.0.9765 — owner, 27 Dec 2026: "the scanners hunters and runner Hunter need rebuilding. same deal move them to rust or something super fast". */
class Aate9765NativeHunterTest {
    private val model = RunnerHunter9230.parseModel9230(File("src/main/assets/" + RunnerHunter9230.ASSET_9230).readText())

    @Before fun load() {
        NativeHunter9765.resetForTest()
        // the x86_64 library the APK ships needs no libc, so this machine runs the shipped file itself
        assertTrue("library: ${NativeCore9765.why}", NativeCore9765.loadFileForTest(File("src/main/jniLibs/x86_64/libaate_core.so").absolutePath))
    }
    @After fun reset() = NativeHunter9765.resetForTest()

    /** A launch's bars with gaps, one-sided bars, silences, falls to nearly nothing and tenfold runs. */
    private fun launch(r: Random): List<DoubleArray> {
        var sec = r.nextInt(4) * 10.0; var px = 2.8e-8 * (1 + r.nextDouble())
        return List(1 + r.nextInt(if (r.nextInt(5) == 0) 360 else 40)) {
            val o = px; val c = o * Math.exp(r.nextGaussian() * 0.25)
            val b = doubleArrayOf(sec, o, maxOf(o, c) * (1 + r.nextDouble() * 0.1), minOf(o, c) * (1 - r.nextDouble() * 0.1), c,
                r.nextInt(12).toDouble(), r.nextInt(9).toDouble(), if (r.nextInt(6) == 0) 0.0 else r.nextDouble() * 9, if (r.nextInt(6) == 0) 0.0 else r.nextDouble() * 7)
            sec += 10.0 * (1 + if (r.nextInt(4) == 0) r.nextInt(30) else 0); px = c; b
        }
    }

    @Test fun rustAndKotlinGiveTheSameReadingsAndScoreToTheLastBit() {
        val r = Random(9765)
        repeat(20_000) { n ->
            val bars = launch(r); val thr = r.nextInt(11)
            val fact = if (r.nextInt(3) == 0) null else DoubleArray(8) { if (r.nextInt(6) == 0) Double.NaN else r.nextInt(1000) / 10.0 }
            val dev = if (r.nextInt(3) == 0) null else DoubleArray(3) { r.nextInt(40).toDouble() }
            val x = RunnerHunter9230.features9230(bars, bars.size - 1, thr, fact, dev)
            val rust = requireNotNull(NativeHunter9765.native(model, bars, thr, fact, dev))
            for (i in x.indices) assertEquals("launch $n input ${model.names[i]}", java.lang.Double.doubleToLongBits(x[i]), java.lang.Double.doubleToLongBits(rust.x[i]))
            assertEquals("launch $n score", java.lang.Double.doubleToLongBits(model.predict(x)), java.lang.Double.doubleToLongBits(rust.score))
        }
    }

    @Test fun theKotlinAnswersUntilTheRustIsProvenOnThisPhone() {
        val r = Random(1)
        repeat(NativeHunter9765.PROVE_N - 1) { NativeHunter9765.read(model, launch(r), 1, null, null) }
        assertTrue(NativeHunter9765.line(), NativeHunter9765.line().contains("PROVING 199/200"))
        NativeHunter9765.read(model, launch(r), 1, null, null)
        assertTrue(NativeHunter9765.line().startsWith("nativeHunter9765{RUST "))
        assertTrue(NativeHunter9765.line().contains("mismatches=0"))
        val long = List(500) { doubleArrayOf(it * 10.0, 1e-8, 1e-8, 1e-8, 1e-8, 1.0, 0.0, 1.0, 0.0) }
        assertEquals("a tape past the buffer is scored by the Kotlin", 45, NativeHunter9765.read(model, long, 1, null, null).x.size)
    }

    @Test fun oneDifferentBitIsAMismatch() {
        val a = NativeHunter9765.Read(doubleArrayOf(1.0, Double.NaN), 2.0)
        assertTrue(NativeHunter9765.identical(a, NativeHunter9765.Read(doubleArrayOf(1.0, Double.NaN), 2.0)))
        assertFalse(NativeHunter9765.identical(a, NativeHunter9765.Read(doubleArrayOf(1.0, Double.NaN), Math.nextUp(2.0))))
        assertFalse(NativeHunter9765.identical(a, NativeHunter9765.Read(doubleArrayOf(1.0, 0.0), 2.0)))
    }

    @Test fun badSizesReturnNothingInsteadOfReadingPastTheBuffer() {
        val b = { n: Int -> java.nio.ByteBuffer.allocateDirect(n).order(java.nio.ByteOrder.nativeOrder()) }
        val packed = requireNotNull(model.packed9765())
        assertTrue(NativeCore9765.hunterScore(packed, b(45 * 8), 1, 0, 0.0).isNaN())
        assertTrue(NativeCore9765.hunterScore(packed, b(60 * 8), -3, 0, 0.0).isNaN())
        assertTrue(NativeCore9765.hunterScore(packed, b(16), 1, 0, 0.0).isNaN())
        val broken = b(5 * 8); broken.asDoubleBuffer().put(doubleArrayOf(1.0, 0.0, 9999.0, 0.0, 0.0))
        assertTrue("a root outside the model", NativeCore9765.hunterScore(broken, b(60 * 8), 1, 0, 0.0).isNaN())
    }

    @Test fun theShippedLibrariesAreTheOnesTheSourceBuilt() {
        val sums = File("../native/SHA256SUMS").readLines().filter { it.isNotBlank() }
        assertEquals(3, sums.size)
        for (l in sums) {
            val (want, path) = l.trim().split(Regex("\\s+"), 2)
            val f = File("src/main/jniLibs/$path")
            val got = java.security.MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
            assertEquals(path, want, got)
        }
    }

    @Test fun everyLoopSharesOneClock() {
        val src = File("src/main/kotlin/com/lifecyclebot/ui/AateLoopAnim7027.kt").readText()
        assertFalse(src.substringAfter("class AateLoopAnim7027(").contains("ValueAnimator.ofFloat"))
        assertEquals(0L to 0.5f, com.lifecyclebot.ui.AateLoopAnim7027.position9765(500, 1_000, false))
        assertEquals(1L to 0.75f, com.lifecyclebot.ui.AateLoopAnim7027.position9765(1_250, 1_000, true))
        assertEquals(2L to 0.25f, com.lifecyclebot.ui.AateLoopAnim7027.position9765(2_250, 1_000, true))
    }
}
