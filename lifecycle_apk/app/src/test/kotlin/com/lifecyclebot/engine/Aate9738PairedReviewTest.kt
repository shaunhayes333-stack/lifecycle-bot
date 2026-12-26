package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerHunter9230
import com.lifecyclebot.network.*
import org.junit.Assert.*
import org.junit.Test

class Aate9738PairedReviewTest {
    @Test fun namedQuoteCanBeReviewedWithoutModelAuthorityOrMayhem() {
        val q = QuoteTruth8952
        val h = RunnerHunter9230
        val now = 1798215300000L
        q.resetForTest8952(); PumpMints9105.resetForTest9105(); MayhemMark9726.resetForTest()
        try {
            // Real base / quote identities from APK 9736. Times and receipt injections are controlled, not fills.
            for ((mint, quote) in listOf(
                "HTZMw8Mc9eEPD3xVmqrWgpguoNEmRdAzFVmrZm6Qpump" to "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh",
                "HRgXGXuijXhtHZDcuv5mWLkD1tKxGfJ2fGFN5ApUPzts" to "SPCXxcqXj6e5dJDVNovHN8744zkbhM2bYudU45BimGb",
                "5b5prUum7FHfEhbsAkv2Y5SLxNu8xsg9p6PNhJ2kpump" to "pumpCmXqMfrsAkQ5r49WcJnRayYRqmXz6ae8H7H9Dfn")) {
                PumpMints9105.confirm9105(mint, "PROGRAM_CREATE", now)
                q.notePair9106(mint,quote)
                assertFalse(h.marketForReview(mint,true,now))
                q.noteQuoteMint9105(quote,mint,1.0,true,now)
                assertTrue(mint,h.marketForReview(mint,true,now))
                assertFalse(h.marketForReview(mint,true,now-1))
                assertFalse(h.marketForReview(mint,true,now+60001))
                assertFalse(h.marketForReview(mint,false,now))
                MayhemMark9726.note(mint,true,now)
                assertFalse(h.marketForReview(mint,true,now))
            }
            val noSuffix = "2bvMWLRWQonFQznxzUwgBHRiNooo2zrLZndtWzLiETCH"
            assertFalse(h.marketForReview(noSuffix,false,now))
            PumpMints9105.confirm9105(noSuffix,"PROGRAM_CREATE",now)
            assertTrue(h.marketForReview(noSuffix,false,now))
        } finally { q.resetForTest8952(); PumpMints9105.resetForTest9105(); MayhemMark9726.resetForTest() }
    }
}
