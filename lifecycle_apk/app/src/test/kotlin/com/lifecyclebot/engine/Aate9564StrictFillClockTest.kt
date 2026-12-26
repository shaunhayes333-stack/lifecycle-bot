package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExecTrace9087
import org.junit.Assert.*
import org.junit.Test

class Aate9564StrictFillClockTest {
    private fun leg(side: String, elapsed: Long, bound: Boolean = true,
                    exactSend: Boolean = true, trigger: Boolean? = true): ExecTrace9087.Leg9087 {
        return ExecTrace9087.Leg9087(side, "mint9564", "TEST", "TEST", 1200L,
            0.001, 0L, 1000L, 100L, attemptId9311 = if (bound) "sealed9564" else "",
            candidateVersion9311 = if (bound) 3L else 0L).apply {
            observedTrigger9497 = trigger
            confirmedSignature9278 = "test-signed"
            submitMs = 1300L
            submits = 1
            signatureClockRecorded9465 = exactSend
            confirmedSubmitMs9465 = if (exactSend) 1350L else 0L
            confirmedCallMs9465 = 1250L
            confirmMs = 1000L + elapsed
        }
    }

    @Test fun strictTenSecondsExcludesEqualityAndUnknownProvenance() {
        val cases = listOf(leg("BUY", 9999), leg("BUY", 10000),
            leg("BUY", 9999, bound=false), leg("BUY", 7000, exactSend=false),
            leg("SELL", 9999), leg("SELL", 10000), leg("SELL", 2000, trigger=false),
            leg("SELL", 3000, trigger=null))
        val line = ExecTrace9087.strictFillLine9564(cases)
        assertTrue(line, line.contains("BUY{retained=4 exact=2 under10s=1 atOrOver10s=1 unknown=2}"))
        assertTrue(line, line.contains("SELL{retained=4 exact=2 under10s=1 atOrOver10s=1 unknown=2}"))
        assertTrue(line, line.contains("not_all_qualified_attempts"))
    }

    @Test fun aFiveSecondHoldIsNotPartOfTheSealedBuyAndBadChronologyIsUnknown() {
        val valid = leg("BUY", 5000).apply { firstDecidedMs = 500 }
        assertEquals(5000L, ExecTrace9087.strictFillSpan9564(valid))
        val invalid = leg("SELL", 5000).apply { confirmedCallMs9465 = 1100L }
        assertNull(ExecTrace9087.strictFillSpan9564(invalid))
    }

    @Test fun bothBudgetsRequireConsistentFirstAndConfirmedSends() {
        val valid = leg("SELL", 5000)
        val bad = listOf(leg("SELL", 3000).apply { submits = 0 },
            leg("SELL", 3000).apply { submitMs = 1199L },
            leg("SELL", 3000).apply { submitMs = 1351L },
            leg("SELL", 3000).apply {
                sendsBySignature["test-signed"] = ExecTrace9087.SubmittedQuote("r", 0.0, 0.0, 1350L, 1251L, "test")
            })
        for (row in bad) {
            assertNull(ExecTrace9087.span9497(row))
            assertNull(ExecTrace9087.strictFillSpan9564(row))
        }
        val line = ExecTrace9087.strictFillLine9564(bad + valid + leg("SELL", 5001))
        assertTrue(line, line.contains("SELL{retained=6 exact=2 under10s=2 atOrOver10s=0 unknown=4}"))
        assertTrue(line, line.contains("SELLExactWithin5s=1"))
    }
}
