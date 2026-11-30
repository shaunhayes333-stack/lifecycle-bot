package com.lifecyclebot.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9111 — a RugCheck report endpoint failing on the server is backed off after a run of failures instead of being asked
 * ~170 times a minute, and its summary endpoint (the same score and findings) is asked meanwhile under its own count.
 */
class Aate9111RugcheckDownTest {
    private val r = RugcheckScore8399
    private val now = 1_800_000_000_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Before fun fresh() { r.resetForTest9074() }
    @After fun back() { r.resetForTest9074() }

    @Test fun aRunOfServerFailuresBacksTheReportOff() {
        assertTrue(r.serverFailure9111(503) && r.serverFailure9111(-1) && !r.serverFailure9111(429) && !r.serverFailure9111(404))
        assertEquals(0L, r.serverBackoffMs9111(9))
        assertEquals(30_000L, r.serverBackoffMs9111(10))
        assertEquals(60_000L, r.serverBackoffMs9111(11))
        assertEquals("capped", RugcheckScore8399.SERVER_BACKOFF_MAX_MS_9111, r.serverBackoffMs9111(40))
        // nine failures are retried as before
        repeat(9) { assertFalse(r.noteCall9074(503, false, now + it)) }
        assertFalse(r.reportDown9111(now + 10))
        // the tenth stands the report down for 30 s and is not retried
        assertTrue(r.noteCall9074(502, false, now + 10))
        assertTrue(r.reportDown9111(now + 20_000L))
        assertFalse(r.reportDown9111(now + 40_011L))
        // the next failure after it doubles; a good answer clears the run
        assertTrue(r.noteCall9074(-1, false, now + 41_000L))
        assertTrue(r.reportDown9111(now + 41_000L + 59_000L))
        assertFalse(r.noteCall9074(200, true, now + 200_000L))
        assertFalse(r.noteCall9074(503, false, now + 200_001L))
        assertFalse(r.reportDown9111(now + 200_002L))
        // a 429 still has its own back-off, unchanged
        assertTrue(r.noteCall9074(429, false, now + 300_000L))
        assertTrue(r.backingOff9074(now + 330_000L))
    }

    @Test fun theSummaryHasItsOwnCountAndBackOff() {
        r.noteSummary9111(200, true, now)
        repeat(9) { r.noteSummary9111(503, false, now + 1 + it) }
        assertFalse(r.summaryDown9111(now + 20))
        r.noteSummary9111(503, false, now + 20)
        assertTrue(r.summaryDown9111(now + 1_000L))
        val line = r.callsLine9074(now + 1_000L)
        assertTrue(line, line.contains("summary9111{5XX=10,OK=1 backoffS=29}"))
        r.noteSummary9111(429, false, now + 100_000L)
        assertTrue("a rate limit backs the summary off a minute", r.summaryDown9111(now + 150_000L))
    }

    @Test fun wired() {
        val t = src("engine/TokenSafetyChecker.kt")
        assertTrue(t.contains("if (RugcheckScore8399.reportDown9111(startedAt7819)) return fetchRugcheckSummary9111(mint)"))
        assertTrue(t.contains("\"https://api.rugcheck.xyz/v1/tokens/\$mint/report/summary\""))
        assertTrue(t.contains("RugcheckScore8399.noteSummary9111(code, parsed, System.currentTimeMillis())"))
        assertTrue(t.indexOf("if (RugcheckScore8399.backingOff9074(startedAt7819)) return null") < t.indexOf("if (RugcheckScore8399.reportDown9111(startedAt7819))"))
    }
}
