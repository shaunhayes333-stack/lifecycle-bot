package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.truth.LearningQuarantineGate6470
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

class Aate9306StrategyCleanTest {
    private fun row(id: String, ts: Long = 1_700_000_000_000L, pct: Double = 10.0) = Trade(
        side = "SELL", mode = "paper", sol = 0.1 * (1.0 + pct / 100.0), price = 1.0, ts = ts,
        reason = "TP", pnlSol = pct / 1000.0, pnlPct = pct, mint = "mint-$id", positionId = "position-$id",
        sig = "sell-$id", entryTsMs = ts - 60_000L, entryCostSol = 0.1, entryPriceSnapshot = 1.0,
        proofState = "PAPER_SIMULATED", tradingMode = "QUALITY",
    )

    private fun memo(row: Trade): Any = StrategyTruthLedger::class.java
        .getDeclaredMethod("forensicVerdictOnce7344", Trade::class.java).apply { isAccessible = true }
        .invoke(StrategyTruthLedger, row)

    private fun field(value: Any, name: String): Any? = value.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.get(value)

    private fun ledgerField(name: String): Any = StrategyTruthLedger::class.java.getDeclaredField(name)
        .apply { isAccessible = true }.get(StrategyTruthLedger)

    @Test fun sixteen_first_readers_share_one_completed_answer() {
        val reads = StrategyCleanReads9306<String, Any>(waitMs = 5_000L)
        val cached = AtomicReference<Any?>()
        val builds = AtomicInteger()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val start = CyclicBarrier(16)
        val pool = Executors.newFixedThreadPool(16)
        try {
            val futures = (0 until 16).map { pool.submit<Any> {
                start.await(5, TimeUnit.SECONDS)
                reads.read9306("same-corpus") {
                    cached.get() ?: run {
                        builds.incrementAndGet(); entered.countDown()
                        check(release.await(5, TimeUnit.SECONDS))
                        Any().also { cached.set(it) }
                    }
                }
            } }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertEquals(1, reads.activeCount9306())
            release.countDown()
            val answers = futures.map { it.get(5, TimeUnit.SECONDS) }
            assertEquals(1, builds.get())
            answers.forEach { assertSame(answers.first(), it) }
            assertEquals(0, reads.activeCount9306())
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun failed_build_is_removed_and_next_read_recomputes() {
        val reads = StrategyCleanReads9306<String, Int>()
        val failure = IllegalStateException("provider failed")
        try { reads.read9306("a") { throw failure }; fail("failure must propagate") }
        catch (actual: IllegalStateException) { assertSame(failure, actual) }
        assertEquals(0, reads.activeCount9306())
        assertEquals(7, reads.read9306("a") { 7 })
    }

    @Test fun same_thread_reentry_and_exception_restore_the_scope() {
        val reads = StrategyCleanReads9306<String, Int>()
        assertEquals(9, reads.read9306("a") { reads.read9306("a") { 9 } })
        try { reads.read9306("a") { reads.read9306("b") { error("nested") } }; fail() }
        catch (_: IllegalStateException) { }
        assertEquals(0, reads.activeCount9306())
        assertEquals(11, reads.read9306("a") { assertEquals(1, reads.activeCount9306()); 11 })
    }

    @Test fun mutually_nested_keys_do_not_wait_on_each_other() {
        val reads = StrategyCleanReads9306<String, Int>(waitMs = 5_000L)
        val both = CyclicBarrier(2)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val a = pool.submit<Int> { reads.read9306("a") { both.await(); reads.read9306("b") { 1 } } }
            val b = pool.submit<Int> { reads.read9306("b") { both.await(); reads.read9306("a") { 2 } } }
            assertEquals(1, a.get(2, TimeUnit.SECONDS).toInt())
            assertEquals(2, b.get(2, TimeUnit.SECONDS).toInt())
        } finally { pool.shutdownNow() }
    }

    @Test fun capacity_and_wait_timeout_compute_without_cancelling_the_owner() {
        val reads = StrategyCleanReads9306<String, Int>(capacity = 1, waitMs = 10L)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newSingleThreadExecutor()
        try {
            val owner = pool.submit<Int> { reads.read9306("a") { entered.countDown(); release.await(); 3 } }
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            assertEquals(4, reads.read9306("b") { 4 })
            assertEquals(3, reads.read9306("a") { 3 })
            assertEquals(1, reads.activeCount9306())
            assertFalse(owner.isDone)
            release.countDown()
            assertEquals(3, owner.get(2, TimeUnit.SECONDS).toInt())
            assertEquals(0, reads.activeCount9306())
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun coordinator_does_not_hold_its_monitor_while_a_provider_waits() {
        val reads = StrategyCleanReads9306<String, Int>(waitMs = 5_000L)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val a = pool.submit<Int> { reads.read9306("a") { entered.countDown(); release.await(); 1 } }
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            val b = pool.submit<Int> { reads.read9306("b") { 2 } }
            assertEquals(2, b.get(2, TimeUnit.SECONDS).toInt())
            assertFalse(a.isDone)
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun interrupted_waiter_keeps_interrupt_and_does_not_retire_the_owner() {
        val reads = StrategyCleanReads9306<String, Int>(waitMs = 5_000L)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val checked = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val owner = Thread { reads.read9306("a") { entered.countDown(); release.await(); 1 } }
        owner.start()
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        val waiter = Thread {
            Thread.currentThread().interrupt()
            try { reads.read9306("a") { error("interrupted waiter rebuilt") }; failure.set(AssertionError("no interruption")) }
            catch (_: InterruptedException) { if (!Thread.currentThread().isInterrupted) failure.set(AssertionError("flag lost")) }
            catch (t: Throwable) { failure.set(t) }
            finally { checked.countDown() }
        }
        try {
            waiter.start(); assertTrue(checked.await(2, TimeUnit.SECONDS))
            assertNull(failure.get())
            assertEquals(1, reads.activeCount9306())
        } finally { release.countDown(); owner.join(2_000L); waiter.join(2_000L) }
    }

    @Test fun corpus_hash_collisions_do_not_alias_interiors_revisions_or_limits() {
        val a = Any(); val middle = Any(); val b = Any()
        val rows = mutableListOf(a, middle, b)
        val key = StrategyCleanCorpus9306(1L, 3, rows, 42).frozen9306()
        assertEquals(key, StrategyCleanCorpus9306(1L, 3, rows.toList(), 42))
        val changed = StrategyCleanCorpus9306(1L, 3, listOf(a, Any(), b), 42)
        assertEquals(key.hashCode(), changed.hashCode())
        assertNotEquals(key, changed)
        assertNotEquals(key, StrategyCleanCorpus9306(2L, 3, rows, 42))
        assertNotEquals(key, StrategyCleanCorpus9306(1L, 2, rows, 42))
        rows[1] = Any()
        assertNotEquals(key, StrategyCleanCorpus9306(1L, 3, rows, 42))
        assertSame(middle, key.rows9306()[1])
    }

    @Test fun actual_ledger_reuses_exact_corpus_but_not_changed_middle_or_mutated_input_list() {
        val first = row("corpus-first", ts = 31L)
        val middle = row("corpus-middle", ts = 30L)
        val last = row("corpus-last", ts = 29L)
        val rows = mutableListOf(first, middle, last)
        val before = StrategyTruthLedger.clean(rows, 10)
        assertSame(before, StrategyTruthLedger.clean(rows.toList(), 10))
        rows[1] = middle.copy(pnlSol = -0.02, pnlPct = -20.0, sol = 0.08)
        val after = StrategyTruthLedger.clean(rows, 10)
        assertNotSame(before, after)
        assertEquals(10.0, before.rows.single { it.positionId == middle.positionId }.pnlPct, 0.0)
        assertEquals(-20.0, after.rows.single { it.positionId == middle.positionId }.pnlPct, 0.0)
    }

    @Test fun actual_ledger_preserves_profitable_partials_large_winner_losses_and_exclusions() {
        val runner = row("folded", ts = 100L, pct = -10.0)
        val partial = runner.copy(side = "PARTIAL_SELL", ts = 90L, sig = "partial-folded",
            sol = 0.16, pnlSol = 0.06, pnlPct = 60.0, remainingQtyToken = 1.0)
        val winner = row("winner", ts = 200L, pct = 1100.0).copy(mode = "live", proofState = "LIVE_FINALIZED")
        val loss = row("loss", ts = 180L, pct = -50.0)
        val recovery = row("inventory", ts = 170L).copy(reason = "WALLET_RECOVERED")
        val invalid = row("bad-price", ts = 160L).copy(price = 0.0, entryPriceSnapshot = 0.0)
        val noProof = row("missing-proof", ts = 150L).copy(mode = "live", proofState = "")
        val result = StrategyTruthLedger.clean(listOf(partial, loss, noProof, runner, recovery, winner,
            invalid, partial.copy(), runner.copy()), 100)
        assertEquals(3, result.rows.size)
        assertEquals(1100.0, result.rows.single { it.positionId == winner.positionId }.pnlPct, 0.0)
        assertEquals(-50.0, result.rows.single { it.positionId == loss.positionId }.pnlPct, 0.0)
        val folded = result.rows.single { it.positionId == runner.positionId }
        assertEquals(0.05, folded.pnlSol, 1e-12)
        assertEquals(0.20, folded.entryCostSol, 1e-12)
        assertEquals(25.0, folded.pnlPct, 1e-10)
        assertEquals(StrategyTruthLedger.Audit(3, 1, 1, 2, 1, 1), result.audit)
    }

    @Test fun reused_forensic_memo_tracks_economic_repairs_and_fallback_entry_clock() {
        val t = row("memo", ts = 0L).copy(positionId = "", sig = "", entryTsMs = 100L)
        val first = memo(t)
        assertSame(first, memo(t.copy()))
        val changedClock = memo(t.copy(entryTsMs = 200L))
        assertNotSame(first, changedClock)
        assertNotEquals(field(first, "terminalKey"), field(changedClock, "terminalKey"))
        assertNotEquals(field(first, "generationKey"), field(changedClock, "generationKey"))
        t.pnlPct = 400.0
        val changedEconomics = memo(t)
        assertNotSame(first, changedEconomics)
        assertEquals("PNL_SOL_PERCENT_MISMATCH", field(changedEconomics, "rejection"))
    }

    @Test fun cached_identity_strings_match_the_original_full_identity_rules() {
        for (mode in listOf("live", "", "paPer")) for (signed in listOf(true, false))
            for (positioned in listOf(true, false)) {
                val t = row("keys-$mode-$signed-$positioned").copy(mode = mode,
                    positionId = if (positioned) "exact-position" else "", sig = if (signed) "exact-signature" else "",
                    reason = "x".repeat(65), entryTsMs = 123L)
                val result = memo(t)
                val modeKey = mode.ifBlank { "unknown" }.uppercase()
                val position = t.positionId.ifBlank { "pos:123" }
                val terminal = if (signed) "$modeKey|${t.mint}|$position|${t.sig}"
                    else "$modeKey|${t.mint}|$position|${t.reason.take(48)}|${t.ts / 60_000L}"
                assertEquals(terminal, field(result, "terminalKey"))
                assertEquals("$modeKey|${t.mint}|${t.positionId.ifBlank { "entry:123" }}", field(result, "generationKey"))
                assertEquals("$modeKey|${t.mint}", field(result, "mintWindowKey"))
            }
    }

    @Test fun a_new_clean_pass_rechecks_quarantine_even_when_row_memo_is_reused() {
        val t = row("quarantine-9306")
        val firstMemo = memo(t)
        assertEquals(1, StrategyTruthLedger.clean(listOf(t), 7).rows.size)
        LearningQuarantineGate6470.quarantineMint(t.mint, "TEST9306")
        val result = StrategyTruthLedger.clean(listOf(t), 8)
        assertSame(firstMemo, memo(t))
        assertTrue(result.rows.isEmpty())
        assertEquals(1, result.audit.forensicExcluded)
    }

    @Test fun row_identity_reuse_remains_inside_the_existing_8192_entry_bound() {
        val first = row("bound-first")
        val evicted = memo(first)
        repeat(8_193) { memo(row("bound-$it", ts = 10_000L + it)) }
        val values = ledgerField("forensicVerdicts7344") as Map<*, *>
        synchronized(values) { assertEquals(8_192, values.size) }
        assertNotSame(evicted, memo(first))
        synchronized(values) { assertEquals(8_192, values.size) }
    }
}
