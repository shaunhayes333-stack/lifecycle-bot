package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.HeldStopReask9727
import com.lifecyclebot.engine.truth.EntryZone9627
import com.lifecyclebot.engine.truth.HeardClock9075
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 5.0.9727 — P0-01, P0-03, P0-09 and P0-10 of the 24 Dec repair order. */
class Aate9727LatencyRepairsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    // ── P0-09: every started wake ends ──
    @Test fun aWakeWhosePassNeverFinishedWaitsForItsCoinAgain() {
        val c = EntryZone9627.Crossings9645(8)
        c.park("A", 1_000L)
        val claim = c.take("A", 1e9, 1_001L)!!
        assertTrue(c.finish("A", claim, ran = true))
        assertEquals("a started pass takes the coin off the list", 0, c.size)
        assertTrue(c.restore("A", claim))
        assertEquals(1, c.size)
        assertTrue("the restored coin can be claimed again", c.take("A", 1e9, 1_002L) != null)
        assertFalse("restoring twice, or over a newer wait, does nothing", c.restore("A", claim))
    }

    @Test fun aNewerRefusalIsNotOverwrittenByAnOldWake() {
        val c = EntryZone9627.Crossings9645(8)
        c.park("A", 1_000L)
        val claim = c.take("A", 1e9, 1_001L)!!
        c.finish("A", claim, ran = true)
        c.park("A", 5_000L)
        assertFalse(c.restore("A", claim))
        assertEquals("the newer refusal's own time stands", null, c.take("A", 1e9, 4_999L))
    }

    @Test fun everyStartedWakeIsCountedOnceAtItsEnd() {
        fun wake(mint: String): EntryZone9627.Cross9645 {
            val f = EntryZone9627::class.java.getDeclaredField("waiting9628").apply { isAccessible = true }
            (f.get(EntryZone9627) as EntryZone9627.Crossings9645).park(mint, 1L)
            return EntryZone9627.claim9645(mint, 1e9, 2L)!!
        }
        val before = EntryZone9627.wakeEnds9727()
        wake("W1").apply { assertTrue(begin()); passed9727(); unfinished9727() }
        wake("W2").apply { assertTrue(begin()); joined9727(); unfinished9727() }
        wake("W3").apply { assertTrue(begin()); unfinished9727(); unfinished9727() }
        val after = EntryZone9627.wakeEnds9727()
        assertEquals(listOf(3L, 1L, 1L, 1L), after.zip(before) { a, b -> a - b })
    }

    // ── P0-10: every hand-off without a pass says why ──
    @Test fun aHandOffWithoutAFullPassIsFiledUnderItsReason() {
        val clock = HeardClock9075
        clock.resetForTest9075()
        try {
            val seen = ArrayList<HeardClock9075.Nudge9321>()
            clock.nudge9079 = { seen.add(it) }
            val t0 = System.currentTimeMillis()
            for (m in listOf("N1".padEnd(44, 'x'), "N2".padEnd(44, 'x'))) clock.heard9075(m, t0, "CREATE")
            clock.sweep9075(t0 + 1_100L, force = true)
            assertEquals(2, seen.size)
            seen[0].why9727 = "RUNNING_CYCLE_TOOK_IT"; seen[0].finish9321(false)
            var fate = "START"; seen[1].whyOf9727 = { fate }; fate = "NO_PRICE"; seen[1].finish9321(false)
            assertEquals(mapOf("RUNNING_CYCLE_TOOK_IT" to 1L, "NO_PRICE" to 1L), clock.ends9727())
            assertTrue(clock.line9075(t0 + 1_200L).contains("noFullPassWhy9727{"))
        } finally { clock.resetForTest9075() }
    }

    // ── P0-01 / P0-03: one coin's pass does not hold every other coin ──
    @Test fun eachCoinHasItsOwnLock() {
        val a = "7wqLRbHXaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"; val b = "3wKcXUXeWpd4vGi6MYqtGUhFtzc4LpyvGvAQsyCepump"
        assertSame(RowLock9727.of(a), RowLock9727.of(String(a.toCharArray())))
        assertNotSame(RowLock9727.of(a), RowLock9727.of(b))
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("synchronized(RowLock9727.of(mint)) {   // V5.0.9727"))
        assertFalse("the pass no longer writes a coin under the app-wide monitor",
            Regex("synchronized\\(status\\.tokens\\) \\{\\s+if \\(!status\\.tokens\\.containsKey\\(mint\\)\\) \\{\\s+(//[^\\n]*\\s+)*status\\.tokens\\[mint\\] = TokenState\\(").containsMatchIn(bot))
        assertFalse("the held-position mark reader never waits on discovery", src("engine/truth/HeldHotMarkAuthority7419.kt").contains("synchronized(BotService.status.tokens)"))
    }

    @Test fun aHeldReaderProceedsWhileAnotherCoinIsBeingWritten() {
        val map = java.util.concurrent.ConcurrentHashMap<String, Long>().apply { put("HELD", 7L) }
        val inside = java.util.concurrent.CountDownLatch(1); val go = java.util.concurrent.CountDownLatch(1)
        val writer = Thread { synchronized(RowLock9727.of("DISCOVERY")) { inside.countDown(); go.await() } }.apply { isDaemon = true; start() }
        inside.await()
        val read = java.util.concurrent.CompletableFuture.supplyAsync { map["HELD"] }.get(2, java.util.concurrent.TimeUnit.SECONDS)
        go.countDown(); writer.join(2_000)
        assertEquals(7L, read)
    }

    @Test fun aCoinWatchedFromBirthDoesNotWaitForAnOutsidePriceSite() {
        val now = 1_000_000_000L
        fun ok(born: Long? = now - 20_000, fed: Boolean = true, grad: Boolean = false, px: Double = 1e-6, at: Long = now - 2_000) =
            OwnTape9727.complete(born, fed, grad, px, at, now)
        assertTrue(ok())
        assertFalse("birth not witnessed", ok(born = null))
        assertFalse("older than its complete tape", ok(born = now - 121_000))
        assertFalse("not on a chain feed", ok(fed = false))
        assertFalse("graduated: another venue exists", ok(grad = true))
        assertFalse("no price", ok(px = 0.0))
        assertFalse("price too old", ok(at = now - 15_001))
        assertFalse("price from the future", ok(at = now + 1))
    }

    // ── P0-04: a held stop asks again by itself ──
    @Test fun aHeldStopAsksUntilItIsAnswered() = runBlocking {
        var asks = 0
        HeldStopReask9727.loop("P1", sameLot = { true }, ask = { asks++; if (asks < 3) HeldStopReask9727.held("P1") }, gapMs = 5L, maxMs = 5_000L)
        assertEquals("held, held, then answered", 3, asks)
    }

    @Test fun aSoldOrReplacedLotIsNotAskedAgain() = runBlocking {
        var asks = 0
        HeldStopReask9727.loop("P2", sameLot = { false }, ask = { asks++ }, gapMs = 5L, maxMs = 5_000L)
        assertEquals(0, asks)
    }

    @Test fun aStopNeverAnsweredIsBounded() = runBlocking {
        var asks = 0
        HeldStopReask9727.loop("P3", sameLot = { true }, ask = { asks++; HeldStopReask9727.held("P3") }, gapMs = 5L, maxMs = 60L)
        assertTrue(asks in 1..12)
        assertTrue("the loop outlasts the longest unread hold", HeldStopReask9727.MAX_MS > StopMarkConfirm8418.MAX_UNREAD_HOLD_MS_8759)
        assertTrue(HeldStopReask9727.GAP_MS < StopMarkConfirm8418.NO_READ_HOLD_MS_8631)
    }

    @Test fun onlyAnUnreadStopIsAskedAgain() {
        assertTrue(HeldStopReask9727.waits(StopMarkConfirm8418.HOLD_AWAITING_9580))
        assertTrue(HeldStopReask9727.waits(StopMarkConfirm8418.HOLD_OFF_VENUE_9580))
        assertFalse("a stop its own pool refuted is over", HeldStopReask9727.waits(StopMarkConfirm8418.HOLD_REFUTED_9580))
        assertTrue(src("engine/Executor.kt").contains("HeldStopReask9727.arm("))
    }
}
