package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666 as Flow
import com.lifecyclebot.engine.truth.EntryZone9627 as Zone
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AateLaunchBreadthTest {
    private val now = 200_000L
    private val mint = "samplepump"
    private val a = "A".repeat(43)
    private val b = "B".repeat(43)
    private val c = "C".repeat(43)
    private fun buy(w: String, sig: String, t: Long = now, live: Boolean = true) =
        Flow.note(mint, w, 0.1, true, t, sig, now, liveIdentity = live)
    private fun waitAt(t: Long = now, cap: Double = 2000.0) = Zone.launchWait(mint, cap, t)
    @Before fun clear() = Flow.clearForTest()

    @Test fun repeatedWalletDoesNotMakeACrowd() {
        repeat(15) { buy(a, "print$it", now - 1_000) }
        assertEquals(15, Flow.read(mint, now)!!.buyTx15s)
        assertEquals("ENTRY_ZONE_WAIT_FOR_DISTINCT_BUYERS:1", waitAt())
        buy(b, "print1")
        Flow.note("anotherpump", b, 2.0, true, now, "other")
        Flow.note(mint, b, 2.0, false, now, "sale")
        buy(c, "")
        buy("short","short")
        buy("", "anonymous")
        Flow.note(mint, c, 1.0, true, now, "undated", sourceTimeKnown9058 = false)
        assertEquals(1, Flow.launchBreadth(mint, now))
        buy(b, "second")
        assertNotNull(waitAt())
        buy(c, "third")
        assertNull(waitAt())
    }
    @Test fun backfillAndLateRepairCannotEstablishLiveDemand() {
        Flow.noteBeforeWake9058(mint, a, 0.1, true, now - 1_000, "one", now, now)
        buy(b, "two")
        buy(c, "history", live = false)
        buy("", "three")
        buy(c, "three", live = false)
        assertEquals(2, Flow.launchBreadth(mint, now))
        buy("", "four")
        Flow.note(mint, c, 0.1, true, now, "four", now, now + 5)
        assertNull(Flow.launchBreadth(mint, now))
        assertNull(waitAt(now + 5))
        assertEquals(5, Flow.read(mint, now + 5)!!.buyTx15s)
    }
    @Test fun firstWindowAndFreshTradeExpireSeparately() {
        buy(a,"a",now-60_000)
        buy(b,"b",now-32_000)
        buy(c,"c",now-20_000)
        assertNull(waitAt())
        Flow.note(mint, a, 2.0, false, now, "fresh-sale")
        assertEquals("ENTRY_ZONE_BUYER_EVIDENCE_UNAVAILABLE",waitAt(now+1))
        buy(b, "refresh")
        assertEquals("ENTRY_ZONE_WAIT_FOR_DISTINCT_BUYERS:2",waitAt(now+1))
    }
    @Test fun oneCreationBurstNeedsFollowThrough() {
        buy(a, "a", now - 999)
        buy(b, "b")
        buy(c, "c")
        assertNotNull(waitAt())
        Flow.note(mint, b, 0.1, true, now + 1, "later")
        assertNull(waitAt(now + 1))
        assertNotNull(waitAt(now + 22_200))
    }
    @Test fun unobservedAndOutOfScopeStaySeparate() {
        assertEquals("ENTRY_ZONE_BUYER_EVIDENCE_UNAVAILABLE",waitAt(cap=9999.99))
        assertNull(waitAt(cap=10000.0))
        assertNull(Zone.launchWait("other", 2000.0, now))
        assertNull(Zone.coinDoor9628(mint, 2000.0))
        assertNotNull(Zone.refusal9627(mint, "MOONSHOT", 1999.0, 1000.0, 500000.0))
        buy(a, "a"); buy(b, "b")
        Flow.note(mint, c, 1.0, true, now + 1, "future", now)
        assertEquals(2, Flow.launchBreadth(mint, now))
    }
}
