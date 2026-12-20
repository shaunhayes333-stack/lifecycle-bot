package com.lifecyclebot.engine

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class Aate9644PressureTest {
    @Test fun ordinaryAndErrorWritersShareACeilingAndCanRefill() {
        val pending = AtomicInteger()
        fun offer(limit: Int, expected: Int) {
            val ready = CountDownLatch(1)
            val admitted = AtomicInteger()
            val workers = List(8) {
                Thread {
                    ready.await()
                    repeat(600) { if (Diagnostics9644.reserve(pending, limit) > 0) admitted.incrementAndGet() }
                }.apply { start() }
            }
            ready.countDown()
            workers.forEach { it.join() }
            assertEquals(expected, admitted.get())
        }
        offer(300, 300)
        offer(2000, 1700)
        offer(300, 0)
        assertEquals(2000, pending.get())
        pending.decrementAndGet()
        assertEquals(0, Diagnostics9644.reserve(pending, 300))
        assertEquals(2000, Diagnostics9644.reserve(pending, 2000))
    }

    @Test fun preservesDiagnosticKeysIncludingExpansionBeforeTruncation() {
        fun old(s: String) = s.substringBefore(':').trim().uppercase().replace(Regex("[^A-Z0-9_]"), "_").take(64)
        val random = Random(9644)
        val alphabet = "NATIVE_01zßΣñタ.:/ ß😃\n"
        val short = "NATIVE_TOO_OLD"
        assertSame(short, Diagnostics9644.refusalKey(short))
        for (s in listOf("", ":", "  blocked reason : details ", "é".repeat(70), "x".repeat(63) + "ß")) {
            assertEquals(old(s), Diagnostics9644.refusalKey(s))
        }
        repeat(2000) {
            val s = buildString { repeat(random.nextInt(120)) { append(alphabet.random(random)) } }
            assertEquals(old(s), Diagnostics9644.refusalKey(s))
        }
    }

    @Test fun sqlitePrefixKeepsTheOldBytesForCausesAndLongTraces() {
        val error = Exception("outer", IllegalStateException("cause")).apply {
            addSuppressed(Exception("suppressed"))
        }
        val short = Throwable("test").apply { stackTrace = emptyArray() }
        val long = Throwable("a".repeat(2048)).apply {
            stackTrace = Array(1000) { StackTraceElement("Method", "sample", "Test.kt", it) }
        }
        for (t in listOf(short, error, long)) {
            assertEquals(t.stackTraceToString().take(2000), Diagnostics9644.stackPrefix(t))
        }
    }
}
