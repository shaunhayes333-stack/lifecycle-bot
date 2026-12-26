package com.lifecyclebot.engine

import com.lifecyclebot.network.QuoteHedge9116
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * V5.0.9116 — a trade quote asks v6 and, once v6 failed or is 800 ms old, the Ultra binding order beside it; the first
 * good answer is used and the quote is bounded. The one-buy wallet mutex is released when the buy is confirmed on chain.
 */
class Aate9116HedgedQuoteTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aPrimaryThatAnswersInTimeIsUsedAndTheOtherIsNeverAsked() {
        QuoteHedge9116.resetForTest9116()
        var asked = false
        val w = QuoteHedge9116.race9116({ "v6" }, { asked = true; "ultra" }, hedgeAfterMs = 500L, deadlineMs = 2_000L)
        assertEquals("v6", w.value); assertFalse(w.secondary); assertFalse("the hedge was not needed", asked)
        assertTrue(QuoteHedge9116.statusLine9116().contains("primaryInTime=1"))
    }

    @Test fun aSlowPrimaryIsHedgedAndTheFasterAnswerWins() {
        val t0 = System.currentTimeMillis()
        val w = QuoteHedge9116.race9116({ Thread.sleep(1_500L); "v6" }, { "ultra" }, hedgeAfterMs = 100L, deadlineMs = 3_000L)
        assertEquals("ultra", w.value); assertTrue(w.secondary)
        assertTrue("answered without waiting out the slow route", System.currentTimeMillis() - t0 < 1_000L)
    }

    @Test fun aFailedPrimaryAsksTheOtherAtOnce() {
        val t0 = System.currentTimeMillis()
        val w = QuoteHedge9116.race9116({ throw RuntimeException("HTTP 599") }, { "ultra" }, hedgeAfterMs = 2_000L, deadlineMs = 3_000L)
        assertEquals("ultra", w.value); assertTrue(w.secondary); assertEquals("HTTP 599", w.primaryError?.message)
        assertTrue("not held for the hedge delay", System.currentTimeMillis() - t0 < 1_000L)
    }

    @Test fun bothFailingThrowsAndTheQuoteIsBounded() {
        try { QuoteHedge9116.race9116<String>({ throw RuntimeException("a") }, { throw RuntimeException("429 b") }, 50L, 2_000L); fail() }
        catch (e: RuntimeException) { assertEquals("429 b", e.message) }
        val t0 = System.currentTimeMillis()
        try { QuoteHedge9116.race9116({ Thread.sleep(5_000L); "x" }, { Thread.sleep(5_000L); "y" }, 50L, 400L); fail() }
        catch (e: RuntimeException) { assertTrue(e.message!!.contains("timeout")) }
        assertTrue(System.currentTimeMillis() - t0 < 1_500L)
        assertEquals(800L, QuoteHedge9116.HEDGE_AFTER_MS_9116); assertEquals(3_000L, QuoteHedge9116.DEADLINE_MS_9116)
    }

    @Test fun wired() {
        val j = src("network/JupiterApi.kt")
        val hedge = j.indexOf("val won = QuoteHedge9116.race9116(")
        assertTrue("the hedge runs before the serial exit path", hedge in 0 until j.indexOf("// V5.0.7314 — EXITS GO v6 + HELIUS SENDER FIRST."))
        assertTrue(j.contains("val left9116 = ExitQuoteBudget7863.leftMs9116(started9116)"))
        assertTrue(j.contains("ExitQuoteBudget7863.begin(started9116, it.coerceIn(1L, 60_000L))"))
        assertTrue(j.contains("if (budget != null) ExitQuoteBudget7863.remainingMs()"))
        assertTrue(j.contains("return if (scoped9116) ExitHttpScope7314.run { f() } else f() } finally { budget?.close() }"))
        val ex = src("engine/Executor.kt")
        // superseded by V5.0.9514 (R139 funded second buy) — the release also frees the buy's wallet reservation.
        assertEquals("released at both confirmed buy sends", 2,
            Regex(Regex.escape("releaseBuyMutex8330(liveBuyMutexAcquired, spend9514); liveBuyMutexAcquired = false")).findAll(ex).count())
        assertTrue(ex.contains("releaseBuyMutex8330(liveBuyMutexAcquired, spend9514)  // V5.0.8330"))
        assertTrue(src("engine/truth/ExecTrace9087.kt").contains("QuoteHedge9116.statusLine9116()"))
    }
}
