package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.GateOutcome8418 as Gate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Actual target owner, checkpoint codec and EdgeTruth recipe; persistence/provider boundaries alone are controlled. */
class Aate9465GateTargetMaturityTest {
    private val at = 1_800_000_000_000L
    private val due get() = EdgeTruth9248.pathEnd9308(at)
    private val expiry get() = at + Gate.TARGET_RETENTION_MS_9465
    private val gate = "CANDIDATE_ADMISSION_8136_SHEET_AVOID_8323"
    private val provenance = "{\"runtimeMode\":\"LIVE\",\"tradingMode\":\"LIVE_TEST\",\"venue\":1,\"source\":\"CHAIN_TAPE\"}"
    private class Store : Gate.TargetStore9465 {
        val rows = LinkedHashMap<String,String>()
        var reads = 0; var commits = 0; var saves = 0
        var available = true; var readFailure = false; var retry = false; var throwAfterCommit = false
        var commitEntered: CountDownLatch? = null; var releaseCommit: CountDownLatch? = null
        override fun ready() = available
        override fun read(key: String): String? { reads++; check(!readFailure); return rows[key] }
        override fun commit(receipt: String, blobs: Map<String,String>): LearningPersistence.Commit8090 {
            commits++
            commitEntered?.countDown(); releaseCommit?.let { check(it.await(5, TimeUnit.SECONDS)) }
            if (retry) return LearningPersistence.Commit8090.RETRY
            if (rows.containsKey(receipt)) return LearningPersistence.Commit8090.ALREADY_COMMITTED
            rows.putAll(blobs); rows[receipt] = "{\"committed\":true}"
            if (throwAfterCommit) { throwAfterCommit = false; error("ACK lost after atomic commit") }
            return LearningPersistence.Commit8090.COMMITTED
        }
        override fun save(blobs: Map<String,String>): Boolean { saves++; rows.putAll(blobs); return true }
    }
    private lateinit var store: Store
    @Before fun setup() { Gate.resetForTests8418(); store = Store() }
    @After fun cleanup() { Gate.resetForTests8418() }
    private fun enroll(mint: String = "FullRunnerMint", lane: String = "CORE", decision: Long = at, registered: Long = decision + 300_000L,
        all: Boolean = true, p: String = provenance) = Gate.registerTarget9465(gate, lane, mint, decision, registered, all, p)
    private fun losing(t: Long = at) = listOf(t + 10_000L to 1.0, t + 20_000L to .8)
    private fun laterWinner(t: Long = at) = (1..90).map { i -> t + i * 10_000L to (1.0 + (i - 1) * .5 / 89.0) } + (t + 1_200_000L to 1.2)
    private fun laterLoss(t: Long = at) = (1..90).map { i -> t + i * 10_000L to 1.0 } + (t + 1_200_000L to .8)
    private fun drain(now: Long = due, path: List<Pair<Long,Double>> = laterWinner()) = Gate.drainTargets9465(now, { _, _, _ -> path }, store)
    private fun state() = Gate.validatedPendingTargets9465(Gate.encodePendingTargets9465())
    private fun n(lane: String? = null): Double = Gate.targetStatForTests9465(gate, lane)?.n ?: 0.0
    private fun restart(checkpoint: String = Gate.encodePendingTargets9465()) {
        Gate.restartTargetForTests9465(); Gate.restorePendingTargets9465(Gate.validatedPendingTargets9465(checkpoint))
    }

    @Test fun registration_and_early_outcomes_do_no_IO_and_have_no_early_authority() {
        enroll("earlyLoss"); enroll("lateWinner"); enroll("lateLoss")
        var reads = 0
        assertEquals(0, Gate.drainTargets9465(at + 900_000L, { _, _, _ -> reads++; losing() }, store))
        assertEquals(0, reads); assertEquals(0, store.reads); assertEquals(0, store.commits)
        assertEquals(3, state().rows.size); assertEquals(0.0, n(), 0.0)
    }

    @Test fun same_matured_cohort_retains_late_winner_late_loss_early_loss_and_open_unknown() {
        enroll("earlyLoss"); enroll("lateWinner"); enroll("lateLoss"); enroll("open")
        assertEquals(3, Gate.drainTargets9465(due, { m, _, _ -> when (m) {
            "earlyLoss" -> losing(); "lateWinner" -> laterWinner(); "lateLoss" -> laterLoss(); else -> listOf(at + 10_000L to 1.0)
        } }, store))
        assertEquals(3.0, n(), 0.0); assertEquals(3.0, n("CORE"), 0.0)
        val st = Gate.targetStatForTests9465(gate)!!
        assertEquals(-29.0, st.sum, 1e-9); assertEquals(1.0, st.wins, 0.0)
        assertEquals(listOf("open"), state().rows.map { it.id.mint })
        val outcomes = store.rows.filterKeys { it.endsWith("|outcome") }.values.map { JSONObject(it) }
        assertTrue(outcomes.all { it.getLong("availableAtMs") == due && it.getLong("cutoffMs") == due })
    }

    @Test fun checkpoint_before_grade_restores_full_identity_recipe_and_provenance() {
        enroll("sameFullPrefix_A|[x]", "CORE"); enroll("sameFullPrefix_B|[x]", "EXPRESS")
        val before = state(); restart()
        assertEquals(before, state()); assertEquals(2, drain())
        assertEquals(2.0, n(), 0.0)
        val receiptKeys = store.rows.keys.filter { it.startsWith("gate_target_receipt_9465|") && !it.endsWith("|outcome") }
        assertEquals(2, receiptKeys.size)
        assertTrue(receiptKeys.all { it.contains(Gate.TARGET_RECIPE_9465) && it.contains("LIVE_TEST") })
    }

    @Test fun stale_producer_checkpoint_after_atomic_commit_is_ACKed_without_duplicate_stats() {
        enroll(); val stale = Gate.encodePendingTargets9465()
        assertEquals(1, drain()); assertEquals(1.0, n(), 0.0)
        restart(stale); assertEquals(1, drain()); assertEquals(1.0, n(), 0.0)
        assertEquals(1.0, n("CORE"), 0.0); assertTrue(state().rows.isEmpty())
    }

    @Test fun failed_commit_keeps_pending_and_changes_no_authority() {
        enroll(); store.retry = true
        assertEquals(0, drain()); assertEquals(0.0, n(), 0.0); assertEquals(1, state().rows.size)
        store.retry = false
        assertEquals(1, drain(due + 60_000L)); assertEquals(1.0, n(), 0.0)
    }

    @Test fun lost_commit_ACK_cannot_be_overwritten_by_a_later_checkpoint() {
        enroll(); store.throwAfterCommit = true
        assertEquals(0, drain()); assertEquals(0.0, n(), 0.0)
        Gate.book8418("ENDPOINT_ONLY", "CORE", -9.0, false, "other", due)
        assertTrue(Gate.checkpointBook9465(store))
        assertEquals(1.0, n(), 0.0)
        assertEquals(1, drain(due + 60_000L)); assertEquals(1.0, n(), 0.0)
        assertTrue(store.rows.getValue("gate_outcome_book_8418").contains("ENDPOINT_ONLY"))
    }

    @Test fun unavailable_commit_ack_read_blocks_stale_save_until_exact_receipt_can_be_resolved() {
        enroll(); store.throwAfterCommit = true; drain(); store.readFailure = true
        assertFalse(Gate.checkpointBook9465(store)); assertEquals(0, store.saves)
        store.readFailure = false
        assertTrue(Gate.checkpointBook9465(store)); assertEquals(1.0, n(), 0.0)
    }

    @Test fun crash_after_commit_before_ACK_restores_once_from_durable_book() {
        enroll(); val stale = Gate.encodePendingTargets9465(); store.throwAfterCommit = true
        assertEquals(0, drain()); restart(stale)
        assertEquals(1, drain()); assertEquals(1.0, n(), 0.0)
    }

    @Test fun missing_tape_retries_then_expires_unknown_without_an_endpoint_fallback() {
        repeat(45) { Gate.book8418(gate, "CORE", -20.0, false, "endpoint$it", at + it) }
        enroll()
        assertEquals(0, drain(due, emptyList())); assertEquals(1, state().rows.size)
        assertFalse(Gate.doorProtects8715(gate))
        val checkpoint = Gate.encodePendingTargets9465()
        assertEquals(1, drain(expiry, emptyList())); assertEquals(0.0, n(), 0.0)
        val result = JSONObject(store.rows.values.first { it.contains("\"known\":false") })
        assertEquals("NO_TAPE", result.getString("status")); assertFalse(result.has("net"))
        restart(checkpoint); assertEquals(1, drain(expiry, emptyList())); assertEquals(0.0, n(), 0.0)
        assertEquals(1L, state().expiredUnknown)
    }

    @Test fun future_provider_evidence_cannot_complete_a_matured_path_at_the_wrong_cutoff() {
        enroll()
        val futureExit = listOf(at + 10_000L to 1.0, due + 60_000L to .8)
        assertEquals(0, drain(due, futureExit)); assertEquals(0.0, n(), 0.0)
        assertEquals(1, state().rows.size)
    }

    @Test fun lane_receipts_and_all_lane_coin_window_are_deduplicated_across_restart() {
        enroll("oneCoin", "CORE"); assertEquals(1, drain())
        val empty = Gate.encodePendingTargets9465(); restart(empty)
        enroll("oneCoin", "EXPRESS", registered = at + 301_000L)
        assertEquals(1, drain()); assertEquals(1.0, n(), 0.0)
        assertEquals(1.0, n("CORE"), 0.0); assertEquals(1.0, n("EXPRESS"), 0.0)
        val second = at + 901_000L
        enroll("oneCoin", "CORE", second, second + 300_000L)
        assertEquals(1, drain(EdgeTruth9248.pathEnd9308(second), laterWinner(second)))
        assertEquals(2.0, n(), 0.0); assertEquals(2.0, n("CORE"), 0.0)
    }

    @Test fun duplicate_enrollment_and_lane_only_receipt_keep_original_contract() {
        assertEquals(Gate.Registration9465.REGISTERED, enroll(all = false))
        assertEquals(Gate.Registration9465.ALREADY_PENDING, enroll(all = false))
        assertEquals(1, drain()); assertEquals(0.0, n(), 0.0); assertEquals(1.0, n("CORE"), 0.0)
    }

    @Test fun a_delayed_advisory_lane_does_not_create_an_extra_coin_for_the_same_original_ruling() {
        enroll("sameDecision", "CORE"); assertEquals(1, drain())
        restart()
        enroll("sameDecision", "MOONSHOT", registered = at + 2_400_000L)
        assertEquals(1, drain(at + 2_400_000L))
        assertEquals(1.0, n(), 0.0); assertEquals(1.0, n("CORE"), 0.0); assertEquals(1.0, n("MOONSHOT"), 0.0)
    }

    @Test fun corrupt_checkpoint_is_rejected_before_existing_queue_changes() {
        enroll(); val before = state()
        val p = before.rows.single()
        val a = p.id.tuple9465().put(p.registeredAtMs).put(p.allLanes).put(p.nextReadAtMs)
        val rows = JSONArray().put(a).put(a)
        val body = JSONObject().put("v", 1).put("rows", rows).put("capacityUnknown", 0).put("invalidUnknown", 0).put("expiredUnknown", 0)
        try { Gate.validatedPendingTargets9465(body.toString()); fail("duplicate identity") } catch (_: IllegalArgumentException) {}
        assertEquals(before, state())
        body.put("v", 2)
        try { Gate.validatedPendingTargets9465(body.toString()); fail("unknown transport") } catch (_: IllegalArgumentException) {}
        assertEquals(before, state())
        val compact = Gate.encodePendingTargets9465()
        try { Gate.validatedPendingTargets9465(compact.dropLast(8)); fail("truncated compact checkpoint") } catch (_: IllegalArgumentException) {}
        try { Gate.validatedPendingTargets9465(compact.replace("GT9465:2:", "GT9465:3:")); fail("unknown compact version") } catch (_: IllegalArgumentException) {}
        assertEquals(before, state())
    }

    @Test fun initial_JSON_checkpoint_is_losslessly_rewritten_to_the_compact_transport() {
        enroll(); val before = state(); val p = before.rows.single()
        val json = JSONObject().put("v", 1).put("rows", JSONArray().put(p.id.tuple9465().put(p.registeredAtMs).put(p.allLanes).put(p.nextReadAtMs)))
            .put("capacityUnknown", 0).put("invalidUnknown", 0).put("expiredUnknown", 0).toString()
        restart(json); assertEquals(before, state()); assertTrue(Gate.encodePendingTargets9465().startsWith("GT9465:2:"))
    }

    @Test fun compact_checkpoint_preserves_non_ASCII_and_isolated_UTF16_code_units() {
        enroll("币\uD800|mint\uDC00"); val before = state(); restart()
        assertEquals(before, state()); assertEquals(1, drain())
        assertTrue(store.rows.keys.all { it == String(it.toByteArray(Charsets.UTF_8), Charsets.UTF_8) })
    }

    @Test fun queue_capacity_is_explicit_and_return_independent_and_work_is_bounded() {
        repeat(Gate.MAX_TARGET_PENDING_9465) { assertEquals(Gate.Registration9465.REGISTERED, enroll("coin$it")) }
        assertEquals(Gate.Registration9465.CAPACITY_UNKNOWN, enroll("overflow"))
        assertEquals(6_000, state().rows.size); assertEquals(1L, state().capacityUnknown)
        assertEquals(32, drain()); assertEquals(5_968, state().rows.size)
        assertEquals("coin32", state().rows.first().id.mint)
    }

    @Test fun unknown_recipe_does_not_borrow_the_current_policy() {
        Gate.registerTarget9465(gate, "CORE", "unknownRecipe", at, at + 300_000L, recipe = "FUTURE_UNSUPPORTED")
        var reads = 0
        assertEquals(0, Gate.drainTargets9465(due, { _, _, _ -> reads++; losing() }, store))
        assertEquals(1, Gate.drainTargets9465(expiry, { _, _, _ -> reads++; losing() }, store))
        assertEquals(0, reads); assertEquals(0.0, n(), 0.0)
        assertTrue(store.rows.values.any { it.contains("UNKNOWN_RECIPE") })
    }

    @Test fun available_source_clock_and_ambiguous_order_stay_unknown() {
        enroll(registered = due + 100_000L)
        assertEquals(0, drain(due)); assertEquals(0, store.commits)
        val ambiguous = listOf(at + 10_000L to 1.0, at + 10_000L to 1.1)
        assertEquals(0, drain(due + 100_000L, ambiguous)); assertEquals(0.0, n(), 0.0)
    }

    @Test fun large_finite_target_returns_are_not_capped() {
        enroll()
        val tail = listOf(at + 10_000L to 1.0, at + 20_000L to 102.0, at + 30_000L to 86.0)
        assertEquals(1, drain(path = tail)); assertEquals(8_497.0, Gate.targetStatForTests9465(gate)!!.sum, 1e-9)
    }

    @Test fun concurrent_drain_is_singleflight_and_registration_remains_nonblocking() {
        enroll(); val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val worker = Thread { Gate.drainTargets9465(due, { _, _, _ -> entered.countDown(); check(release.await(5, TimeUnit.SECONDS)); laterWinner() }, store) }
        worker.start(); assertTrue(entered.await(5, TimeUnit.SECONDS))
        assertEquals(0, drain()); assertEquals(Gate.Registration9465.REGISTERED, enroll("secondMint"))
        release.countDown(); worker.join(5_000L); assertFalse(worker.isAlive)
        assertEquals(1.0, n(), 0.0); assertEquals(1, state().rows.size)
    }

    @Test fun concurrent_flush_cannot_overtake_the_atomic_target_commit() {
        enroll(); store.commitEntered = CountDownLatch(1); store.releaseCommit = CountDownLatch(1)
        val worker = Thread { drain() }; worker.start(); assertTrue(store.commitEntered!!.await(5, TimeUnit.SECONDS))
        val saved = CountDownLatch(1)
        val flush = Thread { assertTrue(Gate.checkpointBook9465(store)); saved.countDown() }; flush.start()
        assertFalse(saved.await(50, TimeUnit.MILLISECONDS)); assertEquals(0, store.saves)
        store.releaseCommit!!.countDown(); worker.join(5_000L); flush.join(5_000L)
        assertFalse(worker.isAlive); assertFalse(flush.isAlive); assertEquals(0L, saved.count)
        restart(); assertEquals(0, drain()); assertTrue(store.rows.getValue("gate_outcome_book_8418").contains("TGT9462|$gate\t1.0"))
    }

    @Test fun unavailable_restore_or_import_write_guard_never_replaces_a_prior_book_with_partial_state() {
        val old = "TGT9462|$gate\t1.0\t7.0\t49.0\t1.0\t0.0"
        store.rows["gate_outcome_book_8418"] = old
        Gate.restartTargetForTests9465(); enroll(); store.readFailure = true
        assertEquals(0, drain()); assertFalse(Gate.checkpointBook9465(store)); assertEquals(old, store.rows["gate_outcome_book_8418"])
        store.readFailure = false; store.retry = true
        assertEquals(0, drain(due + 60_000L)); assertEquals(old, store.rows["gate_outcome_book_8418"])
        store.retry = false
        assertEquals(1, drain(due + 120_000L)); assertEquals(2.0, n(), 0.0)
    }

    @Test fun availability_receipt_is_taken_after_the_provider_read_while_source_cutoff_stays_frozen() {
        enroll()
        assertEquals(1, Gate.drainTargets9465(due, { _, _, _ -> laterWinner() }, store, { due + 250L }))
        val result = JSONObject(store.rows.values.first { it.contains("\"known\":true") })
        assertEquals(due, result.getLong("cutoffMs")); assertEquals(due + 250L, result.getLong("availableAtMs"))
    }
}
