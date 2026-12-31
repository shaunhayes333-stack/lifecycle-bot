package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NativeKeySet9961
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9961 (R621) — a key set outside the heap answers "nothing stored" before a SQLite read is made for it. */
class Aate9961KeySetTest {
    @Test fun everyKeyAddedIsHeldAndOthersAreNot() {
        val s = NativeKeySet9961("test9961", 64)
        val held = (0 until 20_000).map { "FRL8527|key$it" }
        held.forEach(s::add)
        held.forEach(s::add)   // adding twice keeps one
        assertEquals(20_000, s.size)
        assertTrue(held.all(s::mayHold))
        val absent = (0 until 20_000).count { s.mayHold("FRL8527|other$it") }
        assertEquals("a key never added reads absent", 0, absent)
        s.clear()
        assertFalse(s.mayHold("FRL8527|key1"))
    }

    @Test fun theHiveAndTheGradesAskTheSetFirst() {
        val hive = File("src/main/kotlin/com/lifecyclebot/engine/truth/HiveBook8681.kt").readText()
        assertTrue(hive.contains("if (keysReady() && !keys9961.mayHold(key)) { skipped9961.incrementAndGet(); return null }"))
        val edge = File("src/main/kotlin/com/lifecyclebot/engine/truth/HiveEdge8000.kt").readText()
        assertTrue(edge.contains("invalidateNet9961(batch)"))
        val grades = File("src/main/kotlin/com/lifecyclebot/engine/truth/CoinGrades9286.kt").readText()
        assertTrue(grades.contains("if (!maySettled9961(db, mint)) return"))
        assertTrue(grades.contains("if (!maySettled9961(db, k.mint)) return"))
    }
}
