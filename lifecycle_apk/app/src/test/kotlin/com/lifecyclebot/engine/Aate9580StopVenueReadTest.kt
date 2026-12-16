package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9580 (R163) — a live price stop's venue check, coin by coin from the 14-15 Dec live reports.
 * CHROME (EoyU9N): a venue read 2.7 s older than the breach "refuted" a -16 % stop. 6Hwpem: its own pool's mark stayed
 * past the line for 3.5 s and the stop waited 10.9 s, filling at -17.2 %. BEAT (3yEaii): marks from no named pool were
 * refuted by the venue read and still wait. Unread waits were logged as refutations.
 */
class Aate9580StopVenueReadTest {
    private val src = File("src/main/kotlin/com/lifecyclebot/engine/StopMarkConfirm8418.kt").readText()

    @Test fun aReadFromBeforeTheBreachCannotAnswerIt() {
        val breach = 1_000_000L
        assertFalse("CHROME: read 2.7 s before the ask", StopMarkConfirm8418.readAnswersBreach9580(breach - 2_700L, breach))
        assertTrue(StopMarkConfirm8418.readAnswersBreach9580(breach, breach))
        assertTrue(StopMarkConfirm8418.readAnswersBreach9580(breach + 400L, breach))
        assertTrue("no breach on record keeps the age rule alone", StopMarkConfirm8418.readAnswersBreach9580(5L, 0L))
        assertTrue(src.contains("!readAnswersBreach9580(est.observedAtMs, notBeforeMs)"))
        assertTrue(src.contains("venuePnlPct8489(ts, nowMs, notBeforeMs = since)"))
        assertTrue(src.contains("venuePnlPct8489(ts, nowMs, notBeforeMs = since9580)"))
    }

    @Test fun aSecondOwnPoolMarkPastTheLineSells() {
        val t0 = 1_000_000L
        assertTrue("6Hwpem: second own-pool mark at 3.5 s",
            StopMarkConfirm8418.unreadStopFires8706(t0, t0 + 3_466L, -11.0, markOnVenue = true, onVenueMarks = 2))
        assertFalse("one own-pool print is still a possible wick",
            StopMarkConfirm8418.unreadStopFires8706(t0, t0 + 3_466L, -11.0, markOnVenue = true, onVenueMarks = 1))
        assertFalse("BEAT: marks off its own pool keep waiting",
            StopMarkConfirm8418.unreadStopFires8706(t0, t0 + 3_466L, -13.0, markOnVenue = false, onVenueMarks = 2))
        assertTrue("the 30 s bound is unchanged",
            StopMarkConfirm8418.unreadStopFires8706(t0, t0 + StopMarkConfirm8418.MAX_UNREAD_HOLD_MS_8759, -13.0, markOnVenue = false))
    }

    @Test fun aRecoveredMarkEndsTheBreachAndItsMarks() {
        val note = src.substringAfter("fun noteMark8759(").substringBefore("\n    }\n")
        assertTrue(note.contains("breachSince9580.remove(key); lastBreachAsk9580.remove(key); onVenueMarks9580.remove(key)"))
    }

    @Test fun aHeldStopIsLoggedAsWhatItWas() {
        assertEquals("STOP_REFUTED_BY_VENUE_8489", StopMarkConfirm8418.HOLD_REFUTED_9580)
        assertEquals("STOP_HELD_AWAITING_VENUE_READ_8631", StopMarkConfirm8418.HOLD_AWAITING_9580)
        assertEquals("STOP_HELD_OFF_VENUE_MARK_UNREAD_8706", StopMarkConfirm8418.HOLD_OFF_VENUE_9580)
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("DecisionReasons8031.hold8031(ts, venueHold9580, reason)"))
        assertFalse(ex.contains("DecisionReasons8031.hold8031(ts, \"STOP_REFUTED_BY_VENUE_8489\", reason)"))
        val hold = src.substringAfter("fun stopVenueHold9580(").substringBefore("\n    }\n")
        assertTrue(hold.contains("return HOLD_REFUTED_9580"))
        assertFalse(hold.contains("return true"))
    }

    @Test fun paperIsNeverHeld() {
        val hold = src.substringAfter("fun stopVenueHold9580(").substringBefore("\n")
        assertTrue(hold.contains("String?"))
        assertTrue(src.substringAfter("fun stopVenueHold9580(").substringBefore("val key8631")
            .contains("ts.position.isPaperPosition || !ts.position.isOpen || !priceLossStop8489(reason)) return null"))
    }
}
