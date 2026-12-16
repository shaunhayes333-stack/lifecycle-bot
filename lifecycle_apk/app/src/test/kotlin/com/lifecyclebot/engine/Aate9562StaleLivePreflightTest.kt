package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9562StaleLivePreflightTest {
    private val start = 1_800_000_000_000L
    private val max = DecisionWindow9145.MAX_AGE_MS_9158

    @Test fun cashgenPriceHeldButAgedSealIsRejectedBeforeRoute() {
        // 02:40 health report: BTC is the Pump token C5xph2yL6g…, not wrapped BTC.
        // Its exact queue/quote age was unreported; max + 1 is the boundary fixture, not a measured age.
        val mint = "C5xph2yL6gMdxmuLGxJBkGpmuDFfyi5fqkBNhvL6pump"
        val approved = 0.0015913693629532506
        val quote = 0.0016064062113562766
        assertNull(DecisionWindow9145.refusal9145(start, start + max, quote, approved))
        assertEquals(DecisionWindow9145.LATE_9145,
            DecisionWindow9145.refusal9145(start, start + max + 1, quote, approved))
        assertEquals(DecisionWindow9145.LATE_9145,
            DecisionWindow9145.checkBeforeRoute9562(mint, start, start + max + 1))
    }

    @Test fun agedDuringPreflightDoesNotTakeTheFreshTicketsRoute() {
        val routes = mutableListOf<String>()
        fun tryRoute(mint: String, sealedAt: Long, entryAt: Long, afterMutexAt: Long) {
            if (DecisionWindow9145.checkBeforeRoute9562(mint, sealedAt, entryAt) != null) return
            if (DecisionWindow9145.checkBeforeRoute9562(mint, sealedAt, afterMutexAt) != null) return
            routes += mint
        }
        val now = start + max + 1
        tryRoute("expired-on-entry", start, now, now)
        tryRoute("aged-while-queued", start, now - 2, now)
        tryRoute("fresh-independent-ticket", now - 4_000, now, now + 100)
        assertEquals(listOf("fresh-independent-ticket"), routes)
        assertNull(DecisionWindow9145.timeRefusal9562(start, start + max))
        assertEquals(DecisionWindow9145.LATE_9145, DecisionWindow9145.timeRefusal9562(start, start - 1))
        assertEquals(DecisionWindow9145.LATE_9145, DecisionWindow9145.timeRefusal9562(0, start))
        assertEquals(DecisionWindow9145.MOVED_9145,
            DecisionWindow9145.refusal9145(start, start + 1_000, 1.05, 1.0))
    }

    @Test fun actualLivePathCannotSpendAndStillKeepsFinalQuoteGuard() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val live = ex.substringAfter("private fun liveBuy(").substringBefore("    // ── sell")
        val hook = "DecisionWindow9145.checkBeforeRoute9562(ts.mint, sealedIntent7835.createdAt, System.currentTimeMillis())"
        assertEquals(2, live.windowed(hook.length).count { it == hook })
        assertTrue(live.indexOf(hook) < live.indexOf("TokenMapAuthority.ensureDiscoveryTokenMap"))
        assertTrue(live.lastIndexOf(hook) > live.indexOf("liveBuyMutexAcquired = true"))
        assertTrue(live.lastIndexOf(hook) < live.indexOf("prepareJupiterBuy8090("))
        assertTrue(live.contains("ExecutableOpenGate.releaseFailedBuy8475("))
        assertTrue(live.substringAfter(hook).substringBefore("TOKEN_MAP_START").contains("buyTerminalFail("))
        assertTrue(live.contains("releaseBuyMutex8330(liveBuyMutexAcquired, spend9514)"))   // 9514: the release also returns the spend reservation
        assertTrue(ex.contains("EntryContinuity8418.jupiterRefusal8418(ts, intent8198, jq7325, executionQuote7688, buyBaseSlippage)"))
    }
}
