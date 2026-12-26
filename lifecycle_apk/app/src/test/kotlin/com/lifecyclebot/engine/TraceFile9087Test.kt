package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TraceFile9087
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class TraceFile9087Test {
    private fun trace(test: (File) -> Unit) {
        val f = File.createTempFile("leg", ".jsonl")
        try { test(f) } finally { f.delete() }
    }

    @Test fun tornTailCannotEatNextConfirmation() = trace { f ->
        f.writeText("first\npartial")
        TraceFile9087.append(f, "next", 1500)
        assertEquals(listOf("first", "partial", "next"), f.readLines())
    }

    @Test fun rotatePreservesCompleteTailWithOrWithoutNewline() = trace { f ->
        val rows = List(1600) { it.toString() + "🐈".repeat(350) }
        for (suffix in listOf("", "\n")) {
            f.writeText(rows.joinToString("\n", postfix = suffix))
            assertTrue(f.length() > 2_000_000L)
            TraceFile9087.append(f, "next", 1500)
            assertEquals(rows.takeLast(1500) + "next", f.readLines())
        }
    }

    @Test fun longLinesAndEmbeddedEscapesAreBytePreserved() = trace { f ->
        val line = "\\n" + "a".repeat(2_000_001)
        f.writeText("first\n" + line + "\n")
        TraceFile9087.append(f, "next", 1)
        assertEquals(listOf(line, "next"), f.readLines())
    }

    @Test fun oversizeWithoutOverflowKeepsAllRows() = trace { f ->
        val line = "z".repeat(2_000_001)
        f.writeText(line + "\n")
        TraceFile9087.append(f, "next", 1500)
        assertEquals(listOf(line, "next"), f.readLines())
    }

    @Test fun onlyAboveThresholdRotates() = trace { f ->
        val line = "x".repeat(1_999_997)
        f.writeText(line + "\nb\n")
        assertEquals(2_000_000L, f.length())
        TraceFile9087.append(f, "c", 1)
        assertEquals(listOf(line, "b", "c"), f.readLines())
        TraceFile9087.append(f, "d", 1)
        assertEquals(listOf("c", "d"), f.readLines())
    }

    @Test fun concurrentAppendsDuringRotationSurviveOnce() = trace { f ->
        f.bufferedWriter().use { w ->
            val long = "x".repeat(1600)
            repeat(1800) { w.write(long + "\n") }
        }
        val pool = Executors.newFixedThreadPool(4)
        try {
            val calls = (1..12).map { i -> pool.submit { TraceFile9087.append(f, "id-" + i, 1500) } }
            calls.forEach { it.get(30, TimeUnit.SECONDS) }
            val lines = f.readLines()
            assertEquals(1501, lines.size)
            assertEquals((1..12).map { "id-" + it }.sorted(), lines.takeLast(12).sorted())
        } finally { pool.shutdownNow() }
    }
}
