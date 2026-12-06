package com.lifecyclebot.engine

import com.lifecyclebot.data.BotConfig
import com.lifecyclebot.data.BotStatus
import org.junit.Assert.*
import org.junit.Test

class Aate9302SupervisorPollTest {
    private fun orchestrator() = DataOrchestrator(cfg = { BotConfig() }, status = BotStatus(),
        onLog = { _, _ -> }, onNotify = { _, _, _ -> }, onNewTokenDetected = { _, _, _ -> }, onDevSell = { _, _ -> })

    @Suppress("UNCHECKED_CAST")
    private fun <T> field(o: DataOrchestrator, name: String): T =
        DataOrchestrator::class.java.getDeclaredField(name).apply { isAccessible = true }.get(o) as T

    private fun checkCoalescedPoll(forced: Boolean) {
        val o = orchestrator()
        val mint = "9302-poll-${if (forced) "forced" else "cadence"}"
        val now = System.currentTimeMillis()
        field<MutableMap<String, Long>>(o, "lastWsEventMs")[mint] = now
        field<MutableMap<String, Long>>(o, "lastWsCycleAllowedMs7762")[mint] = if (forced) now else now - 16_000L
        if (forced) field<MutableSet<String>>(o, "forcePoll8085").add(mint)
        val q = DecisionCycleQueue9302()
        val key = DecisionCycleQueue9302.Key(mint, 1L, true)
        val active = q.enter(key, "FRESH_PRINT") as DecisionCycleQueue9302.Lease
        assertTrue("the original poll permission is consumed before the queue", o.shouldPoll(mint))
        assertSame(DecisionCycleQueue9302.Coalesced, q.enter(key, "SUPERVISOR", retainIfBusy = false))
        o.restorePollAfterCoalesced9302(mint)
        o.restorePollAfterCoalesced9302(mint)
        assertNull("restoring a regular poll must not manufacture a fast replay", q.finish(active))
        assertTrue("the unperformed poll is available on the next regular tick", o.shouldPoll(mint))
        assertFalse("after one claimed retry the existing socket cadence applies", o.shouldPoll(mint))
    }

    @Test fun coalescingDoesNotConsumeAForcedSetupRefresh() = checkCoalescedPoll(forced = true)
    @Test fun coalescingDoesNotSpendTheSocketPollingWindow() = checkCoalescedPoll(forced = false)
}
