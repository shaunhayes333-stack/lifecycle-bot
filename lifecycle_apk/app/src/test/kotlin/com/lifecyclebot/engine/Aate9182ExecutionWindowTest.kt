package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.LanePlaybook7907
import com.lifecyclebot.engine.truth.EntryEconomics8329
import com.lifecyclebot.network.CachedDns9157
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9182 — 5.0.9181 (11:26 report, 52 min): 17 live tickets, 1 bought. The send measured the coin's move against a mark
 * already 36.5 s old at the seal (p90 84 s), the resolver blocked every request each time a host's answer expired, the
 * 5-minute spike arm still refused at the send and at the fill after the gate stopped reading it (9177), and a 56.5 s
 * playbook save restarted 3.5 s after it ended.
 */
class Aate9182ExecutionWindowTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun anExpiredDnsAnswerIsServedWhileItIsRefreshed() {
        val ttl = CachedDns9157.TTL_MS_9157
        assertFalse("fresh: served from the cache as before", CachedDns9157.serveStale9182(1_000L, 1_000L + ttl - 1))
        assertTrue("expired, inside the stale window", CachedDns9157.serveStale9182(1_000L, 1_000L + ttl))
        assertFalse("past the stale window: the resolver", CachedDns9157.serveStale9182(1_000L, 1_000L + CachedDns9157.STALE_MS_9157))
        val dns = src("network/CachedDns9157.kt")
        assertTrue(dns.contains("if (e != null && serveStale9182(e.atMs, now)) {"))
        assertTrue(dns.contains("if (!refreshing9182.add(hostname)) return"))
        assertTrue(dns.contains("finally { refreshing9182.remove(hostname) }"))
        assertTrue(CachedDns9157.line9157().contains("servedWhileRefreshing9182="))
    }

    @Test fun theNewestPriceAtTheSealIsTheDecisionPrice() {
        val now = 10_000_000L
        assertEquals(0.003, EntryEconomics8329.sealNewer9182(0.003, now - 1_000L, now - 36_500L)!!, 0.0)
        assertNull("the mark is newer", EntryEconomics8329.sealNewer9182(0.003, now - 40_000L, now - 36_500L))
        assertNull("the same instant: the mark", EntryEconomics8329.sealNewer9182(0.003, now - 36_500L, now - 36_500L))
        assertNull("no mark: 9127's rule, not this one", EntryEconomics8329.sealNewer9182(0.003, now - 1_000L, 0L))
        assertNull(EntryEconomics8329.sealNewer9182(Double.NaN, now - 1_000L, now - 36_500L))
        assertEquals("a newer seal price wins over an old mark", 0.003 to now - 1_000L,
            EntryEconomics8329.decisionRef9019(0.002, now - 36_500L, null, now, 0.003 to now - 1_000L))
        assertEquals("a newer mark still wins", 0.002 to now - 1_000L,
            EntryEconomics8329.decisionRef9019(0.002, now - 1_000L, null, now, 0.003 to now - 4_000L))
        assertEquals("no seal: the mark", 0.002 to now - 36_500L, EntryEconomics8329.decisionRef9019(0.002, now - 36_500L, null, now))
        assertEquals("with a mark and no clock, nothing is taken", 0L, EntryEconomics8329.sealRef9127("any9182", hasMark = true).atMs)
        val e = src("engine/truth/EntryEconomics8329.kt")
        assertTrue(e.contains("sealNewer9182(intent.sealPriceUsd9127, intent.sealPriceAtMs9127, intent.executableMarkTimestampMs6613)"))
        assertTrue(e.contains("(!hasMark || at > markAtMs9182)"))
        assertTrue(src("engine/ExecutableOpenGate.kt").contains("markAtMs9182 = entryMark7096?.timestampMs ?: 0L)"))
    }

    @Test fun theFiveMinuteSpikeAloneIsNotAChaseAtTheSendOrTheFill() {
        assertTrue(src("engine/truth/EntryEconomics8329.kt").contains("LiveEdgeGate7877.chasing8065(snap.runupFromLocalLowPct, snap.currentVsPeak, Double.NaN)"))
        assertTrue(src("engine/Executor.kt").contains("snap.runupFromLocalLowPct, snap.currentVsPeak, Double.NaN)"))
        assertFalse(src("engine/Executor.kt").contains("snap.runupFromLocalLowPct, snap.currentVsPeak, ts.lastPriceChange5m)"))
    }

    @Test fun aSaveLongerThanItsPaceKeepsItsFivePercent() {
        assertEquals("9181's 56.5 s save waits 10 min, not 3.5 s", 600_000L, LanePlaybook7907.checkpointWaitMs8901(100_000L, 56_527L, 100_000L, false))
        assertEquals("a 9 s save waits its 19x", 171_000L, LanePlaybook7907.checkpointWaitMs8901(100_000L, 9_000L, 100_000L, false))
        assertEquals("a 2 s save is paced as before", 38_000L, LanePlaybook7907.checkpointWaitMs8901(100_000L, 2_000L, 100_000L, false))
        assertEquals("the measured 724 ms save as before", 30_000L, LanePlaybook7907.checkpointWaitMs8901(100_000L, 724L, 100_000L, false))
        assertEquals("a shutdown flush never waits", 0L, LanePlaybook7907.checkpointWaitMs8901(100_000L, 56_527L, 100_001L, true))
        assertEquals(600_000L, LanePlaybook7907.HEAVY_CEILING_MS_9182)
    }
}
