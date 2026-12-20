package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExecTrace9087
import org.junit.Assert.*
import org.junit.Test

class Aate9644StrictReceiptTimingTest {
    private fun receipt(side: String) = ExecTrace9087.Leg9087(side, "test-mint", "TEST", "TEST",
        1100L, 0.001, 0L, 1000L, 900L, attemptId9311 = "sealed", candidateVersion9311 = 4L).apply {
        observedTrigger9497 = true
        submitMs = 1200L
        submits = 2
        confirmedSignature9278 = "landed"
        signatureClockRecorded9465 = true
        confirmedCallMs9465 = 9100L
        confirmedSubmitMs9465 = 9900L
        confirmMs = 11000L
        sendsBySignature["first"] = ExecTrace9087.SubmittedQuote("A", 1.0, 1.0, 1200L, 1100L, "old")
        sendsBySignature["landed"] = ExecTrace9087.SubmittedQuote("B", 1.0, 1.0, 9900L, 9100L, "new")
    }

    @Test fun lateRetriesKeepTheWholeWaitOnBothSides() {
        for (side in listOf("BUY", "SELL")) {
            val cases = listOf(receipt(side), receipt(side).apply { submitMs = 0L },
                receipt(side).apply { submitMs = 1000L }, receipt(side).apply { submitMs = 10000L },
                receipt(side).apply { submits = 0 }, receipt(side).apply { signatureClockRecorded9465 = false })
            val line = ExecTrace9087.strictFillLine9564(cases)
            assertTrue(line, line.contains("$side{retained=6 exact=1 under10s=0 atOrOver10s=1 unknown=5}"))
        }
    }

    @Test fun successfulCallMustBelongToTheWindow() {
        for (call in listOf(0L, 1099L, 9901L)) {
            val row = receipt("BUY").apply { sendsBySignature.clear(); confirmedCallMs9465 = call }
            assertNull(ExecTrace9087.strictFillSpan9564(row))
        }
    }

    @Test fun conflictingOrWrongSignedAttemptCannotClaimAnExactClock() {
        for (side in listOf("BUY", "SELL")) {
            assertNull(ExecTrace9087.strictFillSpan9564(receipt(side).apply { confirmedSignature9278 = "other" }))
            assertNull(ExecTrace9087.strictFillSpan9564(receipt(side).apply { confirmedSubmitMs9465++ }))
            assertNull(ExecTrace9087.strictFillSpan9564(receipt(side).apply { confirmedCallMs9465++ }))
        }
    }
}
