package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.engine.sell.ProtectiveExitHandoff9311
import com.lifecyclebot.engine.sell.ProtectiveExitHandoff9311.Intent
import com.lifecyclebot.engine.sell.ProtectiveExitHandoff9311.Key
import com.lifecyclebot.engine.sell.ProtectiveExitHandoff9311.Mark
import com.lifecyclebot.engine.truth.ExitStageTiming7876
import com.lifecyclebot.engine.truth.ProtectiveExitScheduler6450.TriggerKind
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9311ProtectiveHandoffTest {
    private val key = Key("OPSEC_FULL_MINT", "LIVE:OPSEC_FULL_MINT:entry-1", 9L, false)
    private fun lot() = Position(qtyToken = 100.0, entryPrice = 1.0, entryTime = 10L,
        positionId = key.positionId, isPaperPosition = false)
    private fun intent(kind: TriggerKind = TriggerKind.STOP_LOSS, trigger: Long = 1_000L,
                       mark: Mark = Mark(0.7, 990L, "VENUE_A")) = Intent(kind, trigger, mark)

    @Test fun simultaneous_retries_have_one_proof_owner() {
        val owner = ProtectiveExitHandoff9311()
        val pool = Executors.newFixedThreadPool(8)
        val ready = CountDownLatch(8)
        val go = CountDownLatch(1)
        val claims = AtomicInteger()
        try {
            val tasks = (1..8).map {
                pool.submit {
                    ready.countDown()
                    check(go.await(2, TimeUnit.SECONDS))
                    if (owner.claim(key, lot(), intent(), 1_001L) != null) claims.incrementAndGet()
                }
            }
            assertTrue(ready.await(2, TimeUnit.SECONDS)); go.countDown()
            tasks.forEach { it.get(2, TimeUnit.SECONDS) }
            assertEquals(1, claims.get())
        } finally { go.countDown(); pool.shutdownNow() }
    }

    @Test fun retry_cadence_cannot_replace_slow_owned_work() {
        val owner = ProtectiveExitHandoff9311()
        val first = owner.claim(key, lot(), intent(), 1_001L)!!
        assertNull(owner.claim(key, lot(), intent(), 300_000L))
        assertTrue(owner.current(first, lot(), 9L, false, true))
        owner.release(first)
        assertNotNull(owner.claim(key, lot(), intent(), 300_001L))
    }

    @Test fun repeats_retain_first_trigger_newest_evidence_and_strongest_intent() {
        val owner = ProtectiveExitHandoff9311()
        val first = owner.claim(key, lot(), intent(), 1_001L)!!
        assertNull(owner.claim(key, lot(), intent(TriggerKind.CATASTROPHE, 2_000L,
            Mark(0.4, 1_999L, "VENUE_B")), 2_001L))
        assertNull(owner.claim(key, lot(), intent(TriggerKind.STOP_LOSS, 3_000L,
            Mark(0.8, 900L, "OLD_CACHE")), 3_001L))
        val merged = first.snapshot()
        assertEquals(1_000L, merged.triggerAtMs)
        assertEquals(TriggerKind.CATASTROPHE, merged.kind)
        assertEquals(Mark(0.4, 1_999L, "VENUE_B"), merged.mark)
    }

    @Test fun equal_timestamp_and_invalid_updates_cannot_rewrite_evidence() {
        val owner = ProtectiveExitHandoff9311()
        val first = owner.claim(key, lot(), intent(), 1_001L)!!
        owner.claim(key, lot(), intent(mark = Mark(50.0, 990L, "REREAD")), 1_002L)
        owner.claim(key, lot(), intent(mark = Mark(Double.NaN, 1_100L, "INVALID")), 1_101L)
        owner.claim(key, lot(), intent(mark = Mark(0.1, 9_000L, "FUTURE")), 1_102L)
        assertEquals(Mark(0.7, 990L, "VENUE_A"), first.snapshot().mark)
    }

    @Test fun stronger_intent_requires_its_own_preflight_at_request_boundary() {
        val owner = ProtectiveExitHandoff9311()
        val first = owner.claim(key, lot(), intent(), 1_001L)!!
        val initiallySeen = first.snapshot()
        owner.claim(key, lot(), intent(TriggerKind.CATASTROPHE), 1_002L)
        assertEquals(TriggerKind.STOP_LOSS, initiallySeen.kind)
        assertNull(first.readyForRequest(catastropheChecked = false))
        assertEquals(TriggerKind.CATASTROPHE, first.readyForRequest(catastropheChecked = true)!!.kind)
    }

    @Test fun old_position_and_old_runtime_cannot_pass_the_worker_fence() {
        val owner = ProtectiveExitHandoff9311()
        val first = owner.claim(key, lot(), intent(), 1_001L)!!
        assertFalse(owner.current(first, lot().copy(positionId = "LIVE:OPSEC_FULL_MINT:entry-2", entryTime = 20L), 9L, false, true))
        assertFalse(owner.current(first, lot(), 10L, false, true))
        assertFalse(owner.current(first, lot(), 9L, false, false))
        assertFalse(owner.current(first, lot(), 9L, true, true))
        assertFalse(owner.current(first, lot().copy(qtyToken = 0.0), 9L, false, true))
    }

    @Test fun partial_quantity_change_preserves_the_exact_position_owner() {
        val owner = ProtectiveExitHandoff9311()
        val original = lot()
        val first = owner.claim(key, original, intent(), 1_001L)!!
        assertTrue(owner.current(first, original.copy(qtyToken = 50.0), 9L, false, true))
        assertSame(original, first.lot)
    }

    @Test fun late_completion_cannot_erase_a_replacement_claim() {
        val owner = ProtectiveExitHandoff9311()
        val old = owner.claim(key, lot(), intent(), 1_001L)!!
        owner.release(old)
        val replacement = owner.claim(key, lot(), intent(), 2_000L)!!
        owner.release(old)
        assertTrue(owner.current(replacement, lot(), 9L, false, true))
        assertFalse(owner.current(old, lot(), 9L, false, true))
    }

    @Test fun current_two_times_contradiction_is_still_refused() {
        val mark = Mark(0.4, 1_900L, "MARK")
        assertTrue(ProtectiveExitHandoff9311.contradicts(mark, 2_000L, 0.8, 2_001L, 2_500L))
        assertFalse(ProtectiveExitHandoff9311.contradicts(mark, 2_000L, 0.799, 2_001L, 2_500L))
    }

    @Test fun pre_trigger_repair_cannot_repeat_a_false_veto_for_thirty_seconds() {
        val mark = Mark(0.4, 1_900L, "MARK")
        assertFalse(ProtectiveExitHandoff9311.contradicts(mark, 2_000L, 1.0, 1_999L, 2_500L))
        assertFalse(ProtectiveExitHandoff9311.contradicts(mark.copy(observedAtMs = 2_200L), 2_000L,
            1.0, 2_100L, 2_500L))
    }

    @Test fun stale_future_missing_and_contested_prices_are_unknown() {
        val mark = Mark(0.4, 1_900L, "MARK")
        assertFalse(ProtectiveExitHandoff9311.contradicts(mark, 2_000L, 1.0, 2_001L, 32_002L))
        assertFalse(ProtectiveExitHandoff9311.contradicts(mark, 2_000L, 1.0, 2_501L, 2_500L))
        assertFalse(ProtectiveExitHandoff9311.contradicts(mark, 2_000L, 1.0, 0L, 2_500L))
        assertFalse(ProtectiveExitHandoff9311.contradicts(mark, 2_000L, null, 2_001L, 2_500L))
        assertFalse(ProtectiveExitHandoff9311.contradicts(mark, 2_000L, 1.0, 2_001L, 2_500L, contested = true))
    }

    @Test fun phase_clocks_distinguish_worker_wait_provider_wait_and_request_duration() {
        val field = ExitStageTiming7876.javaClass.getDeclaredField("aggs").apply { isAccessible = true }
        (field.get(ExitStageTiming7876) as MutableMap<*, *>).clear()
        ExitStageTiming7876.handoff9311("PROTECTIVE_EXIT_CATASTROPHE_6450_RISKCLOCK",
            queuedAt = 1_000L, workerAt = 1_010L, proofAt = 5_010L, requestAt = 5_012L, returnedAt = 7_012L)
        val report = ExitStageTiming7876.statusLine()
        assertTrue(report, report.contains("dispatch->worker=n1/avg10/max10ms"))
        assertTrue(report, report.contains("worker->proof=n1/avg4000/max4000ms"))
        assertTrue(report, report.contains("proof->requestSell=n1/avg2/max2ms"))
        assertTrue(report, report.contains("requestSell->return=n1/avg2000/max2000ms"))
        assertTrue(report, report.contains("queue=avg0/max0ms")) // No fabricated liveSell start.
    }
}
