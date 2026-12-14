package com.lifecyclebot.engine

import com.lifecyclebot.v3.scoring.ApprovalPatternMatch9507
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random

/** Compare the actual selector with the unchanged selection expression; never cache its learned answer. */
class Aate9507ApprovalPatternAllocationTest {
    private data class Record(var count: Int, var expectancy: Double)
    @Volatile private var sink: Any? = null

    /** Frozen pre-9507 selection, including literal split and first-encounter ties. */
    private fun legacy(signature: String, patterns: Map<String, Record>): Pair<Record, String>? {
        val exact = patterns[signature]?.takeIf { it.count >= 5 }
        if (exact != null) return exact to signature
        val bullishSet = signature.split("+").toSet()
        var best: Record? = null
        var bestSig = ""
        patterns.forEach { (sig, r) ->
            if (r.count < 5) return@forEach
            val parts = sig.split("+")
            if (parts.size > bullishSet.size) return@forEach
            if (!parts.all { it in bullishSet }) return@forEach
            val better = best == null || parts.size > bestSig.split("+").size ||
                (parts.size == bestSig.split("+").size && r.expectancy > (best?.expectancy ?: -1e9))
            if (better) { best = r; bestSig = sig }
        }
        return best?.let { it to bestSig }
    }

    private fun actual(signature: String, patterns: Map<String, Record>) =
        ApprovalPatternMatch9507.select9507(signature, patterns, { it.count }, { it.expectancy })

    private fun same(signature: String, patterns: Map<String, Record>) {
        val expected = legacy(signature, patterns)
        val result = actual(signature, patterns)
        assertEquals("signature=$signature", expected?.second, result?.second)
        assertSame(expected?.first, result?.first)
    }

    @Test fun literalPartsRetainEmptyRepeatedTrailingAndUnicodeSegments() {
        val signatures = listOf("", "+", "++", "A", "A+", "+A", "A++B", "A+A", "A+B+",
            "A++A+B", "a+A", "α+😀+Z", " α +A", "A.B+A_B", "A[0]+B")
        for (candidate in signatures) {
            val bullish = candidate.split("+").toSet()
            for (pattern in signatures) {
                val parts = pattern.split("+")
                val expected = if (parts.size <= bullish.size && parts.all { it in bullish }) parts.size else 0
                assertEquals("candidate=$candidate pattern=$pattern", expected,
                    ApprovalPatternMatch9507.subsetParts9507(pattern, bullish.toList()))
            }
        }
    }

    @Test fun exactPrecedenceThresholdLongestSubsetAndFirstTieRemainUnchanged() {
        val exact = Record(5, -100.0)
        val first = Record(5, 10.0)
        val second = Record(100, 10.0)
        val short = Record(100, 1_000.0)
        val patterns = linkedMapOf("A+B" to first, "B+C" to second, "A" to short, "A+B+C" to exact)
        assertSame(exact, actual("A+B+C", patterns)!!.first)
        exact.count = 4
        assertSame(first, actual("A+B+C", patterns)!!.first)
        first.count = 4
        assertSame(second, actual("A+B+C", patterns)!!.first)
        second.count = 4
        assertSame(short, actual("A+B+C", patterns)!!.first)
        short.count = 4
        assertNull(actual("A+B+C", patterns))
        same("A+B+C", patterns)
    }

    @Test fun everyReadUsesCurrentCountsExpectanciesAndMapMembership() {
        val a = Record(5, 2.0)
        val b = Record(5, 1.0)
        val patterns = linkedMapOf("A+B" to a, "A+C" to b)
        assertSame(a, actual("A+B+C", patterns)!!.first)
        b.expectancy = 3.0
        assertSame(b, actual("A+B+C", patterns)!!.first)
        b.count = 4
        assertSame(a, actual("A+B+C", patterns)!!.first)
        val exact = Record(5, -50.0)
        patterns["A+B+C"] = exact
        assertSame(exact, actual("A+B+C", patterns)!!.first)
        patterns.remove("A+B+C")
        patterns.remove("A+B")
        assertNull(actual("A+B+C", patterns))
        b.count = 5
        assertSame(b, actual("A+B+C", patterns)!!.first)
        b.expectancy = Double.NaN
        same("A+B+C", patterns)
    }

    @Test fun randomizedPatternBooksMatchTheLegacySelector() {
        val random = Random(9507L)
        val names = arrayOf("A", "B", "C", "D", "E", "", "a", "α", "😀", "A_B")
        fun signature(): String = List(random.nextInt(9)) { names[random.nextInt(names.size)] }.joinToString("+")
        repeat(5_000) {
            val candidate = signature()
            val patterns = linkedMapOf<String, Record>()
            repeat(random.nextInt(35)) {
                val value = when (random.nextInt(20)) {
                    0 -> Double.NaN
                    1 -> Double.POSITIVE_INFINITY
                    2 -> Double.NEGATIVE_INFINITY
                    else -> (random.nextInt(21) - 10).toDouble()
                }
                patterns[signature()] = Record(random.nextInt(12) - 1, value)
            }
            if (random.nextBoolean()) patterns[candidate] = Record(random.nextInt(7), -20.0)
            same(candidate, patterns)
        }
    }

    @Test fun fallbackAllocationDoesNotGrowByParsingEveryLearnedSignature() {
        // Reflection keeps the host-only counter out of the Android compile API.
        val meter = runCatching { Class.forName("java.lang.management.ManagementFactory")
            .getMethod("getThreadMXBean").invoke(null) }.getOrNull()
        val meterType = runCatching { Class.forName("com.sun.management.ThreadMXBean") }.getOrNull()
        val supported = meter != null && meterType?.isInstance(meter) == true &&
            meterType.getMethod("isThreadAllocatedMemorySupported").invoke(meter) == true
        assumeTrue("JVM thread allocation counters available", supported)
        val counterType = meterType!!
        if (counterType.getMethod("isThreadAllocatedMemoryEnabled").invoke(meter) != true)
            counterType.getMethod("setThreadAllocatedMemoryEnabled", Boolean::class.javaPrimitiveType).invoke(meter, true)
        val allocated = counterType.getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
        val patterns = linkedMapOf<String, Record>()
        repeat(512) { i -> patterns["MCAP+PATTERN_$i+VOLUME+LIQUIDITY+NARRATIVE+V3"] = Record(20, (i % 9).toDouble()) }
        patterns["LIQUIDITY+MCAP+VOLUME"] = Record(30, 4.0)
        val candidate = "LIQUIDITY+MCAP+MOONSHOT+NARRATIVE+V3+VOLUME"
        same(candidate, patterns)
        repeat(150) { sink = legacy(candidate, patterns); sink = actual(candidate, patterns) }
        val thread = Thread.currentThread().id
        fun bytes(block: () -> Unit): Long {
            val before = allocated.invoke(meter, thread) as Long
            repeat(100) { block() }
            return (allocated.invoke(meter, thread) as Long) - before
        }
        val oldBytes = bytes { sink = legacy(candidate, patterns) }
        val newBytes = bytes { sink = actual(candidate, patterns) }
        assertTrue("old=$oldBytes new=$newBytes", oldBytes > 0L && newBytes < oldBytes / 4L)
        println("approvalPattern9507 patterns=${patterns.size} reads=100 oldBytes=$oldBytes newBytes=$newBytes")
    }

    @Test fun nativeApprovalScorerUsesTheTestedSelectorWithoutChangingTheNudge() {
        val source = File("src/main/kotlin/com/lifecyclebot/v3/scoring/EducationSubLayerAI.kt").readText()
        val body = source.substringAfter("fun approvalBoostFor(").substringBefore("/** Rich approval pattern leaderboard")
        assertTrue(body.contains("ApprovalPatternMatch9507.select9507(signature, approvalPatterns,"))
        assertTrue(body.contains("{ it.count }, { it.expectancyPct }) ?: return 0 to \"NO_MATCH\""))
        assertTrue(body.contains("val exp = rec.expectancyPct"))
        assertTrue(body.contains("getBootstrapRelaxation()"))
        assertFalse(body.contains("sig.split"))
    }
}
