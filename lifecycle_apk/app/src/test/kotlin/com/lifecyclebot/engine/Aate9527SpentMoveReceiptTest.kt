package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PerCoinBind9520
import com.lifecyclebot.engine.truth.SpentMove9526
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Causal receipt retention only. A joined admission input is not a fill or a positive-edge observation. */
class Aate9527SpentMoveReceiptTest {
    private val mint = "3".repeat(43)
    private val other = "4".repeat(43)
    private val lane = "EXPRESS"

    @Before fun reset() = SpentMove9526.reset9526()

    private fun note(at: Long, setup: String? = "BREAKOUT_RUNNER", price: Double = 1.0, bound: Boolean = false,
                     mint: String = this.mint, lane: String = this.lane, exit: Long = 0L) =
        SpentMove9526.note9526(mint, "TEST", lane, 99.0, 0.3, 30.0, 0.3, 6.0, bound, at,
            PerCoinBind9520.Facts9526(price, 50_000.0, 100_000.0, "pool", "venue"), setup,
            if (bound) SpentMove9526.Proof9527.CERTIFIED else SpentMove9526.Proof9527.LIVE_UNGRADED,
            1.5, watchlistMs9527 = 50L, lastExitMs9527 = exit)

    private fun scope(version: Long = 7L, mode: String = "LIVE", at: Long = 90L, generation: Long = 2L,
                      block: () -> Unit) =
        SpentMove9526.withEpisode9527(mint, lane, mode, version, at, generation, block)

    @Test fun later_reads_preserve_original_facts_setup_and_candidate_clock() {
        scope { note(100L) }
        scope(at = 999L) { note(1_000L, price = 2.0) }
        val row = SpentMove9526.receipts9527().single()
        assertEquals(100L, row.first.atMs)
        assertEquals(90L, row.first.episode9527!!.candidateAtMs)
        assertEquals("BREAKOUT_RUNNER", row.first.setup9527)
        assertEquals(1.0, row.first.facts.priceUsd, 0.0)
        assertEquals(1_000L, row.latest.atMs)
        assertEquals(2.0, row.latest.facts.priceUsd, 0.0)
        assertEquals(2L, row.reads)
        assertEquals(1_000L, SpentMove9526.rows9526().single().atMs)
        val report = SpentMove9526.line9526()
        assertTrue(report, report.contains("candidateVersion=7 runtimeGeneration=2 candidateAtMs=90 join=ADMISSION_INPUT"))
        assertTrue(report, report.contains("lastReadMs=1000 reads=2"))
        assertTrue(report, report.contains("setup=BREAKOUT_RUNNER proof=LIVE_UNGRADED"))
    }

    @Test fun new_setup_version_mode_runtime_and_bound_verdict_are_distinct_receipts() {
        scope { note(100L); note(101L, setup = "RECLAIM"); note(102L, bound = true) }
        scope(version = 8L) { note(103L) }
        scope(mode = "PAPER") { note(104L) }
        scope(generation = 3L) { note(105L) }
        assertEquals(6, SpentMove9526.receipts9527().size)
        assertEquals(1, SpentMove9526.rows9526().size)
    }

    @Test fun cutComparisonIsExplicitlyScopedEvenWhenTheReceiptSaysRefuse() {
        scope {
            SpentMove9526.note9526(mint, "TEST", lane, 99.0, 0.0, 30.0, 0.0, 6.0, true, 100L,
                setup9527 = "BREAKOUT_RUNNER", proof9527 = SpentMove9526.Proof9527.LIVE_UNGRADED, shadowGross9529 = 30.0)
        }
        val report = SpentMove9526.line9526()
        assertTrue(report, report.contains("door=MANDATE_MOVE_SPENT_9526 verdictScope=CUT_COMPARISON"))
        assertTrue(report, report.contains("persistence=PROCESS_ONLY verdictScope=CUT_COMPARISON"))
        // V5.0.9897: a LIVE_UNGRADED cut did not refuse (the admission costs the full lane number), so it prints SHADOW_ONLY.
        assertTrue(report, report.contains("verdict=SHADOW_ONLY"))
        assertFalse(report, report.contains("verdict=REFUSE"))
        assertTrue(report, report.contains("proof=LIVE_UNGRADED"))
        assertTrue(report, report.contains("selected=+0.0% selectedBasis=CUT_COMPARISON shadowGross=+30.0%"))
    }

    @Test fun a_nested_scope_restores_outer_identity_after_exception_and_does_not_leak() {
        scope {
            try { scope(version = 8L) { note(101L); error("controlled") } } catch (_: IllegalStateException) {}
            note(102L)
        }
        note(103L)
        assertEquals(listOf(8L, 7L, null), SpentMove9526.receipts9527().map { it.first.episode9527?.candidateVersion })
    }

    @Test fun mismatched_mint_lane_or_missing_version_cannot_borrow_an_admission_identity() {
        scope { note(100L, mint = other); note(101L, lane = "MOONSHOT") }
        scope(version = 0L) { note(102L) }
        assertTrue(SpentMove9526.receipts9527().all { it.first.episode9527 == null })
        assertTrue(SpentMove9526.line9526().contains("mode=UNKNOWN candidateVersion=UNKNOWN runtimeGeneration=UNKNOWN"))
    }

    @Test fun unjoined_reentry_keeps_original_exit_context_and_never_claims_a_ticket() {
        note(100L, exit = 60L); note(110L, exit = 60L); note(120L, exit = 115L)
        val records = SpentMove9526.receipts9527()
        assertEquals(2, records.size)
        assertEquals(listOf(60L, 115L), records.map { it.first.lastExitMs9527 })
        assertEquals(2L, records.first().reads)
        assertTrue(records.all { it.first.episode9527 == null })
        assertTrue(SpentMove9526.line9526().contains("join=UNJOINED"))
    }

    @Test fun first_receipts_are_bounded_and_eviction_is_reported() {
        repeat(SpentMove9526.MAX_RECEIPTS_9527 + 3) { i -> scope(version = i + 1L) { note(i + 100L) } }
        val records = SpentMove9526.receipts9527()
        assertEquals(SpentMove9526.MAX_RECEIPTS_9527, records.size)
        assertEquals(4L, records.first().first.episode9527!!.candidateVersion)
        val line = SpentMove9526.line9526()
        assertTrue(line, line.contains("retainedMove9527[rows=240/240 printed=60 omitted=180 evicted=3 persistence=PROCESS_ONLY"))
    }

    @Test fun a_different_thread_cannot_borrow_the_current_threads_candidate() {
        scope {
            val thread = Thread { note(100L) }
            thread.start(); thread.join(2_000L)
            assertFalse("controlled worker must finish", thread.isAlive)
            note(101L)
        }
        assertEquals(listOf(null, 7L), SpentMove9526.receipts9527().map { it.first.episode9527?.candidateVersion })
    }

    @Test fun a_later_clock_reversal_does_not_rewrite_the_captured_original_time() {
        scope { note(100L); note(90L) }
        val record = SpentMove9526.receipts9527().single()
        assertEquals(100L, record.first.atMs)
        assertEquals(90L, record.latest.atMs)
    }

    @Test fun exact_admission_survives_pressure_and_never_lends_its_facts_to_a_second_lot() {
        fun freeze(mode:String="LIVE", coin:String="caseSensitive", v:Long=17L, g:Long=2L,
                   setup:String="BASE", time:Long=90L, lane:String="CORE") =
            SpentMove9526.freeze9529(mode,coin,lane,v,setup,time,g)
        SpentMove9526.withEpisode9527("caseSensitive","CORE","LIVE",17L,90L,2L) {
            SpentMove9526.note9526("caseSensitive","XYZ","CORE",99.0,0.3,30.0,0.3,6.0,true,91L,
                setup9527="BASE",shadowGross9529=30.0)
        }
        val frozen = requireNotNull(freeze())
        val authorized = com.lifecyclebot.engine.truth.AdmissionEdge8180.Proof8198(
            "LIVE", "caseSensitive", "CORE", 17L, "POCKET", "BASE", 90L)
        val current = authorized.copy().withSpentInput9529(frozen)
        assertTrue(current.spentInput9529 === frozen)
        assertTrue(current.copy().spentInput9529 == null)
        assertEquals(authorized, current)
        assertEquals(authorized.hashCode(), current.hashCode())
        assertEquals(authorized.toString(), current.toString())
        assertFalse(authorized == current.copy(candidateVersion=18L))
        assertTrue(listOf(freeze("PAPER"),freeze(coin="casesensitive"),freeze(v=18L),freeze(g=3L),
            freeze(setup="CHASE"),freeze(time=91L),freeze(lane="QUALITY")).all { it == null })
        repeat(380) { SpentMove9526.note9526("m$it","Z","CORE",99.0,0.0,30.0,0.0,6.0,true,999L) }
        assertTrue(freeze()==null)
        val lot = SpentMove9526.Landed9529("lot","caseSensitive","CORE",17L,2L,90L,"BASE",12.0,6.0,"POCKET",frozen)
        assertFalse(SpentMove9526.record9529(lot.copy(generation=3L)))
        assertFalse(SpentMove9526.record9529(lot.copy(version=15L)))
        assertFalse(SpentMove9526.record9529(lot.copy(mint="CaseSensitive")))
        assertTrue(SpentMove9526.record9529(lot))
        assertFalse(SpentMove9526.record9529(lot.copy(gross=50.0)))
        val report=SpentMove9526.landedLine9529()
        assertTrue(report.contains("spentInput=EXACT observedMs=91 left=0.3"))
        assertTrue(report.contains("sealedGross=12.0"))
        repeat(33) { assertTrue(SpentMove9526.record9529(lot.copy(pid="unjoined$it",read=null))) }
        val after=SpentMove9526.landedLine9529()
        assertTrue(after.contains("rows=32/32 evicted=2"))
        assertTrue(after.contains("spentInput=UNKNOWN"))
        assertFalse(after.contains("spentInput=EXACT"))
    }
}
