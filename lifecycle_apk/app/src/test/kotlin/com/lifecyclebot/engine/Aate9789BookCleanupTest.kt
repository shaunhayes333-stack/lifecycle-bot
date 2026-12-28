package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731 as L
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9789 (R253) — a terminal the newest saved book leaves out is cleaned without reading or writing that book. */
class Aate9789BookCleanupTest {
    private val now = 10_000_000L

    @Test fun aFreshBookCoversWhatWasQueuedBeforeItsRowsWereChosen() {
        val covered = setOf("t|a", "t|b")
        assertEquals(listOf("t|a"), L.coveredByBookOf9789(listOf("t|a", "t|c"), covered, now - 60_000L, now))
        assertEquals(emptyList<String>(), L.coveredByBookOf9789(listOf("t|c"), covered, now - 60_000L, now))
    }

    @Test fun anOldOrMissingBookFallsBackToTheRewrite() {
        assertNull("no book since start", L.coveredByBookOf9789(listOf("t|a"), setOf("t|a"), 0L, now))
        assertNull("saves held back", L.coveredByBookOf9789(listOf("t|a"), setOf("t|a"), now - L.BOOK_STALE_MS_9789, now))
        assertNull("a clock that went back", L.coveredByBookOf9789(listOf("t|a"), setOf("t|a"), now + 5L, now))
        assertEquals(2 * L.SAVE_GAP_MS_9407, L.BOOK_STALE_MS_9789)
    }

    @Test fun wired() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        val save = s.indexOf("val covered9789 = terminalOutbox8395.keys.toHashSet()")
        assertTrue(save > 0 && save < s.indexOf("val selected = selectedPending8401(now)", save))
        assertTrue(s.contains("coveredByBook9789 = covered9789"))
        val clean = s.indexOf("private fun cleanupTerminals8401()")
        val fast = s.indexOf("coveredByBookOf9789(acknowledged, coveredByBook9789, if (p === coveredPrefs9789) bookCommittedAtMs9789 else 0L", clean)
        assertTrue(fast > clean && fast < s.indexOf("filterPendingRows9313(old", clean))
    }
}
