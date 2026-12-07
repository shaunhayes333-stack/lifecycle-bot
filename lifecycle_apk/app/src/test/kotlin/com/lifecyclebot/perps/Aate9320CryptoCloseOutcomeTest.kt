package com.lifecyclebot.perps

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Positions
import com.lifecyclebot.perps.crypto.brain.CryptoOutcome8535
import com.lifecyclebot.engine.truth.CoalescedJournalWork8077
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9320CryptoCloseOutcomeTest {
    private data class Local(val lot: String, val basis: Double = 2.0)
    private fun canonical(id: String = "position-A", mode: String = "live", closed: Boolean = true) = Positions.Position(
        positionId = id, mode = mode, mint = "exact-mint", symbol = "SYMBOL", lane = "CRYPTO_ALT", runId = "run",
        openedAtMs = 1000L, entryCostSol = 2.0, remainingQtyRaw = if (closed) BigInteger.ZERO else BigInteger.TEN,
        originalQtyRaw = BigInteger.valueOf(20), soldCostBasisSol = if (closed) 2.0 else 1.0,
        realizedPnlSol = 0.01, realizedProceedsSol = 2.03, feesSol = 0.02, tokenDecimals = 6,
        lifecycle = if (closed) Positions.Lifecycle.CLOSED else Positions.Lifecycle.PARTIALLY_CLOSED,
        lastMutationMs = 2000L, quarantineReason = "")

    @Test fun confirmed_whole_position_including_fees_owns_the_close_classification() {
        val map = ConcurrentHashMap<String, Local>(); map["position-A"] = Local("A")
        val settled = CryptoCloseOutcome9320.consume(map, "position-A", false, canonical(), { it.lot == "A" }, {})!!
        assertEquals(0.01, settled.economics.netSol, 1e-9)
        assertEquals(0.5, settled.economics.returnPct, 1e-9)
        assertEquals(CryptoOutcome8535.Kind.SCRATCH, settled.kind)
        assertTrue(map.isEmpty())
    }

    @Test fun concurrent_confirmed_callbacks_consume_only_one_local_close() {
        val map = ConcurrentHashMap<String, Local>(); map["position-A"] = Local("A")
        val ready = CountDownLatch(8); val start = CountDownLatch(1)
        val removals = AtomicInteger(); val outcomes = AtomicInteger()
        val pool = Executors.newFixedThreadPool(8)
        try {
            val futures = (0 until 8).map { pool.submit {
                ready.countDown(); check(start.await(5, TimeUnit.SECONDS))
                if (CryptoCloseOutcome9320.consume(map, "position-A", false, canonical(), { true }, { removals.incrementAndGet() }) != null)
                    outcomes.incrementAndGet()
            } }
            assertTrue(ready.await(5, TimeUnit.SECONDS)); start.countDown()
            futures.forEach { it.get(5, TimeUnit.SECONDS) }
            assertEquals(1, outcomes.get()); assertEquals(1, removals.get())
        } finally { start.countDown(); pool.shutdownNow() }
    }

    @Test fun failed_unfinalized_partial_and_unknown_economics_do_not_consume_the_position() {
        val evidence = listOf(null, canonical(closed = false), canonical().copy(lifecycle = Positions.Lifecycle.OPEN),
            canonical().copy(remainingQtyRaw = BigInteger.ONE), canonical().copy(entryCostSol = Double.NaN),
            canonical().copy(feesSol = -0.1))
        for (proof in evidence) {
            val map = ConcurrentHashMap<String, Local>(); map["position-A"] = Local("A")
            assertNull(CryptoCloseOutcome9320.consume(map, "position-A", false, proof, { true }, { fail("cleanup before finality") }))
            assertNotNull(map["position-A"])
        }
    }

    @Test fun wrong_position_mode_or_replacement_lot_cannot_supply_the_outcome() {
        val map = ConcurrentHashMap<String, Local>(); map["position-A"] = Local("replacement")
        for (proof in listOf(canonical("position-B"), canonical(mode = "paper"), canonical())) {
            assertNull(CryptoCloseOutcome9320.consume(map, "position-A", false, proof, { it.lot == "original" }, {}))
        }
        assertEquals("replacement", map["position-A"]!!.lot)
    }

    @Test fun a_partial_updates_remaining_basis_without_emitting_a_whole_close() {
        val map = ConcurrentHashMap<String, Local>(); map["position-A"] = Local("A")
        val secondary = ConcurrentHashMap<String, Local>(); secondary.putAll(map)
        assertTrue(CryptoCloseOutcome9320.partial(map, "position-A", false, canonical(closed = false), { true },
            { p, basis -> p.copy(basis = basis) }, { secondary["position-A"] = it }))
        assertEquals(1.0, map["position-A"]!!.basis, 0.0)
        assertEquals(map["position-A"], secondary["position-A"])
        assertNull(CryptoCloseOutcome9320.consume(map, "position-A", false, canonical(closed = false), { true }, {}))
    }

    @Test fun a_late_partial_never_recreates_the_closed_position() {
        val map = ConcurrentHashMap<String, Local>(); map["position-A"] = Local("A")
        val secondary = ConcurrentHashMap<String, Local>(); secondary.putAll(map)
        assertNotNull(CryptoCloseOutcome9320.consume(map, "position-A", false, canonical(), { true }, { secondary.remove("position-A") }))
        assertFalse(CryptoCloseOutcome9320.partial(map, "position-A", false, canonical(closed = false), { true },
            { p, basis -> p.copy(basis = basis) }, { secondary["position-A"] = it }))
        assertTrue(map.isEmpty()); assertTrue(secondary.isEmpty())
    }

    @Test fun a_concurrent_partial_finishes_its_secondary_write_before_terminal_cleanup() {
        val map = ConcurrentHashMap<String, Local>(); map["position-A"] = Local("A")
        val secondary = ConcurrentHashMap<String, Local>(); secondary.putAll(map)
        val inPartial = CountDownLatch(1); val releasePartial = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val partial = pool.submit<Boolean> { CryptoCloseOutcome9320.partial(map, "position-A", false, canonical(closed = false), { true },
                { p, basis -> p.copy(basis = basis) }, { inPartial.countDown(); check(releasePartial.await(5, TimeUnit.SECONDS)); secondary["position-A"] = it }) }
            assertTrue(inPartial.await(5, TimeUnit.SECONDS))
            val close = pool.submit<CryptoCloseOutcome9320.Consumed<Local>?> {
                CryptoCloseOutcome9320.consume(map, "position-A", false, canonical(), { true }, { secondary.remove("position-A") })
            }
            releasePartial.countDown()
            assertTrue(partial.get(5, TimeUnit.SECONDS)); assertNotNull(close.get(5, TimeUnit.SECONDS))
            assertTrue(map.isEmpty()); assertTrue(secondary.isEmpty())
        } finally { releasePartial.countDown(); pool.shutdownNow() }
    }

    @Test fun separate_reentries_same_mint_retain_their_own_once_only_outcomes() {
        val map = ConcurrentHashMap<String, Local>(); map["position-A"] = Local("A"); map["position-B"] = Local("B")
        assertNotNull(CryptoCloseOutcome9320.consume(map, "position-A", false, canonical(), { it.lot == "A" }, {}))
        assertEquals("B", map["position-B"]!!.lot)
        assertNotNull(CryptoCloseOutcome9320.consume(map, "position-B", false, canonical("position-B"), { it.lot == "B" }, {}))
    }

    @Test fun concurrent_close_and_terminal_prune_cannot_steal_an_active_outcome() {
        val map = ConcurrentHashMap<String, Local>(); map["position-A"] = Local("A")
        val lease = CryptoCloseOutcome9320.begin("position-A")!!
        try {
            assertNull(CryptoCloseOutcome9320.begin("position-A"))
            assertFalse(CryptoCloseOutcome9320.prune(map, "position-A", null, { true }, { fail("prune stole active close") }))
            assertNotNull(CryptoCloseOutcome9320.consume(map, "position-A", false, canonical(), { true }, {}))
        } finally { CryptoCloseOutcome9320.end(lease) }
        assertTrue(map.isEmpty())
    }

    @Test fun failed_close_releases_for_retry_and_stale_completion_does_not_release_new_owner() {
        val first = CryptoCloseOutcome9320.begin("retry-position")!!
        CryptoCloseOutcome9320.end(first)
        val retry = CryptoCloseOutcome9320.begin("retry-position")!!
        try {
            CryptoCloseOutcome9320.end(first)
            assertNull(CryptoCloseOutcome9320.begin("retry-position"))
            val map = ConcurrentHashMap<String, Local>(); map["retry-position"] = Local("A")
            assertTrue(CryptoCloseOutcome9320.prune(map, "retry-position", retry, { true }, {}))
        } finally { CryptoCloseOutcome9320.end(retry) }
    }

    @Test fun delayed_mark_preserves_partial_basis_and_cannot_resurrect_terminal_maps() {
        val map = ConcurrentHashMap<String, Local>(); map["position-A"] = Local("A")
        val secondary = ConcurrentHashMap<String, Local>(); secondary.putAll(map)
        assertTrue(CryptoCloseOutcome9320.partial(map, "position-A", false, canonical(closed = false), { true },
            { p, basis -> p.copy(basis = basis) }, { secondary["position-A"] = it }))
        val tick = CryptoCloseOutcome9320.update(map, "position-A", { true }, { it.copy() }, { secondary["position-A"] = it })!!
        assertEquals(1.0, tick.basis, 0.0)
        assertNotNull(CryptoCloseOutcome9320.consume(map, "position-A", false, canonical(), { true }, { secondary.remove("position-A") }))
        assertNull(CryptoCloseOutcome9320.update(map, "position-A", { true }, { it.copy() }, { fail("late mark secondary write") }))
        assertTrue(map.isEmpty()); assertTrue(secondary.isEmpty())
    }

    @Test fun stale_rehydration_cannot_replace_an_active_or_completed_position() {
        val map = ConcurrentHashMap<String, Local>()
        val lease = CryptoCloseOutcome9320.begin("position-A")!!
        try {
            assertFalse(CryptoCloseOutcome9320.restore(map, "position-A", { true }, { Local("A") }, { fail("restored during close") }))
        } finally { CryptoCloseOutcome9320.end(lease) }
        assertFalse(CryptoCloseOutcome9320.restore(map, "position-A", { false }, { Local("A") }, { fail("restored terminal") }))
        assertTrue(CryptoCloseOutcome9320.restore(map, "position-A", { true }, { Local("replacement") }, {}))
        assertFalse(CryptoCloseOutcome9320.restore(map, "position-A", { true }, { Local("stale") }, { fail("overwrote replacement") }))
        assertEquals("replacement", map["position-A"]!!.lot)
    }

    @Test fun live_journal_leg_and_whole_position_outcome_conserve_prior_partials_and_fees() {
        val closed = canonical().copy(realizedProceedsSol = 2.03, feesSol = 0.035)
        val leg = CryptoCloseOutcome9320.liveLeg(closed, "position-A", "exact-final-signature", 0.91,
            BigInteger.TEN, 1.0, 0.005)!!
        assertEquals(-0.095, leg.netSol, 1e-9)
        assertEquals(-9.5, leg.returnPct, 1e-9)
        val priorPartialNet = 1.12 - 1.0 - 0.01
        val entryFee = 0.02
        val map = ConcurrentHashMap<String, Local>(); map["position-A"] = Local("A", 1.0)
        val whole = CryptoCloseOutcome9320.consume(map, "position-A", false, closed, { true }, {})!!
        assertEquals(priorPartialNet + leg.netSol - entryFee, whole.economics.netSol, 1e-9)
        assertEquals(CryptoOutcome8535.Kind.SCRATCH, whole.kind)
        assertEquals("exact-final-signature", leg.signature)
    }

    @Test fun missing_mismatched_or_nonfinite_live_leg_receipts_never_invent_journal_economics() {
        fun receipt(row: Positions.Position? = canonical(), id: String = "position-A", sig: String? = "sig",
                    gross: Double = 1.0, raw: BigInteger = BigInteger.TEN, basis: Double = 1.0, fee: Double = 0.0) =
            CryptoCloseOutcome9320.liveLeg(row, id, sig, gross, raw, basis, fee)
        assertNull(receipt(row = null)); assertNull(receipt(id = "position-B")); assertNull(receipt(sig = ""))
        assertNull(receipt(row = canonical(mode = "paper"))); assertNull(receipt(row = canonical(closed = false)))
        assertNull(receipt(gross = Double.NaN)); assertNull(receipt(basis = Double.NaN)); assertNull(receipt(fee = Double.NaN))
        assertNull(receipt(basis = 3.0)); assertNull(receipt(fee = -0.01)); assertNull(receipt(raw = BigInteger.ZERO))
    }

    @Test fun rejected_or_queued_journal_write_retains_close_until_exact_durability() {
        var durable = false
        var writes = 0
        val local = ConcurrentHashMap<String, Local>(); local["position-A"] = Local("A")
        fun complete(write: () -> Unit): CryptoCloseOutcome9320.Consumed<Local>? {
            if (!CryptoCloseOutcome9320.journalReady({ durable }, write)) return null
            return CryptoCloseOutcome9320.consume(local, "position-A", false, canonical(), { true }, {})
        }
        assertNull(complete { writes++; throw IllegalStateException("SQLite rejected") })
        assertNull(complete { writes++ }) // Accepted by the queue, not durable yet.
        assertEquals("A", local["position-A"]!!.lot)
        durable = true
        assertNotNull(complete { fail("durable receipt must not be written again") })
        assertNull(complete { fail("duplicate callback must not rewrite") })
        assertEquals(2, writes)
    }

    @Test fun a_new_close_requested_during_an_active_writer_wait_gets_its_own_boundary() {
        val queue = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
        val inWait = CountDownLatch(1); val finishWait = CountDownLatch(1)
        val passes = AtomicInteger()
        val work = CoalescedJournalWork8077({ queue.add(it) }, {
            if (passes.incrementAndGet() == 1) {
                inWait.countDown(); check(finishWait.await(5, TimeUnit.SECONDS))
            }
        })
        val pool = Executors.newSingleThreadExecutor()
        try {
            work.request("close-A")
            val first = pool.submit { queue.remove().run() }
            assertTrue(inWait.await(5, TimeUnit.SECONDS))
            repeat(10) { work.request("close-B") }
            assertTrue(queue.isEmpty()) // One running owner; all newer asks are one dirty request.
            finishWait.countDown(); first.get(5, TimeUnit.SECONDS)
            assertEquals(1, queue.size)
            queue.remove().run()
            assertEquals(2, passes.get()); assertTrue(queue.isEmpty())
        } finally { finishWait.countDown(); pool.shutdownNow() }
    }

    @Test fun a_new_close_racing_the_final_owner_release_is_not_lost() {
        val pool = Executors.newFixedThreadPool(2)
        try {
            repeat(100) {
                val queue = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
                val entered = CountDownLatch(1); val release = CountDownLatch(1)
                val seen = java.util.concurrent.ConcurrentLinkedQueue<String>()
                val work = CoalescedJournalWork8077({ queue.add(it) }, { kind ->
                    seen.add(kind)
                    if (kind == "first") { entered.countDown(); check(release.await(5, TimeUnit.SECONDS)) }
                })
                work.request("first")
                val owner = pool.submit { queue.remove().run() }
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                val next = pool.submit { release.countDown(); work.request("during-release") }
                owner.get(5, TimeUnit.SECONDS); next.get(5, TimeUnit.SECONDS)
                assertEquals(1, queue.size)
                queue.remove().run()
                assertEquals(listOf("first", "during-release"), seen.toList())
                assertTrue(queue.isEmpty())
            }
        } finally { pool.shutdownNow() }
    }

    @Test fun unchanged_journal_failure_or_successful_consumption_does_not_self_poll() {
        val queue = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
        val local = ConcurrentHashMap<String, Local>(); local["position-A"] = Local("A")
        var durable = false
        val work = CoalescedJournalWork8077({ queue.add(it) }, {
            if (durable) CryptoCloseOutcome9320.consume(local, "position-A", false, canonical(), { true }, {})
        })
        work.request("failed-projection")
        queue.remove().run()
        assertTrue(local.containsKey("position-A")); assertTrue(queue.isEmpty())
        durable = true
        work.request("durable-completion")
        queue.remove().run()
        assertTrue(local.isEmpty()); assertTrue(queue.isEmpty())
    }
}
