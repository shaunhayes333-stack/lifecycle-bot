package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464 as Bus
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** The report census is a separate projection; original economic authority and publication are unchanged. */
class Aate9330ReportCensusCacheTest {
    @Before fun before() = Bus.resetForTest()
    @After fun after() = Bus.resetForTest()

    private fun close(id: String, sol: Double, pct: Double, atMs: Long = 1L, mode: String = "live") = Envelope(
        tradeId = "cache9330-$id", positionId = "position9330-$id", atMs = atMs,
        realizedPnlSol = sol, realizedReturnPct = pct, mint = "cache9330-mint-$id", lane = "MOONSHOT",
        mode = mode, proofState = "LIVE_FINALIZED", learningEligible = false,
        learningEligibilityReason = "REPORT_FIXTURE_NOT_TRAINING",
    )

    @Test fun the_report_retains_the_exact_original_envelopes_and_the_strict_view_still_requires_both_finite_fields() {
        val known = close("known", 0.02, 5_688.0, 1L).copy(entrySetup = "ORIGINAL_SETUP", mfePct = 6_000.0)
        val missingReturn = close("return", -0.01, Double.NaN, 2L)
        val missingMoney = close("money", Double.POSITIVE_INFINITY, 25.0, 3L)
        val missingBoth = close("both", Double.NaN, Double.NEGATIVE_INFINITY, 4L)
        listOf(known, missingReturn, missingMoney, missingBoth).forEach { assertTrue(Bus.publish(it)) }

        val report = Bus.reportTerminalCensus9330("live")
        assertEquals(listOf(missingBoth, missingMoney, missingReturn, known), report)
        listOf(known, missingReturn, missingMoney, missingBoth).forEach { original ->
            assertSame(original, report.single { it.tradeId == original.tradeId })
        }
        assertEquals(listOf(known), Bus.terminalEnvelopes7863("live"))
        assertEquals("ORIGINAL_SETUP", report.last().entrySetup)
        assertEquals(5_688.0, report.last().realizedReturnPct, 0.0)
    }

    @Test fun only_unique_publication_invalidates_each_cache_and_existing_snapshots_do_not_change() {
        val empty = Bus.reportTerminalCensus9330("live")
        assertSame(empty, Bus.reportTerminalCensus9330("LIVE"))
        val missing = close("missing", Double.NaN, 50.0)
        assertTrue(Bus.publish(missing))
        val first = Bus.reportTerminalCensus9330("live")
        assertEquals(listOf(missing), first)
        assertSame(first, Bus.reportTerminalCensus9330("LIVE"))
        assertTrue(empty.isEmpty())
        val strictEmpty = Bus.terminalEnvelopes7863("live")
        assertTrue(strictEmpty.isEmpty())
        val revision = Bus.canonicalRevision7493()
        assertFalse(Bus.publish(missing.copy(realizedPnlSol = 9.0)))
        assertFalse(Bus.publish(missing.copy(tradeId = "other-terminal-same-position")))
        assertEquals(revision, Bus.canonicalRevision7493())
        assertSame(first, Bus.reportTerminalCensus9330("live"))
        assertSame(strictEmpty, Bus.terminalEnvelopes7863("LIVE"))

        val known = close("known", -0.01, -10.0, 2L)
        assertTrue(Bus.publish(known))
        assertEquals(listOf(known, missing), Bus.reportTerminalCensus9330("live"))
        assertEquals(listOf(known), Bus.terminalEnvelopes7863("live"))
        assertEquals(listOf(missing), first)
        assertTrue(strictEmpty.isEmpty())
    }

    @Test fun report_mode_cutoff_and_sorting_match_the_terminal_contract_without_cache_aliases() {
        val older = close("older", 0.01, Double.NaN, 99L, "LiVe")
        val boundary = close("boundary", Double.NaN, 50.0, 100L, "LIVE")
        val newer = close("newer", -0.02, -5.0, 101L)
        val paper = close("paper", Double.NaN, Double.NaN, 200L, "paper")
        listOf(older, boundary, newer, paper).forEach { assertTrue(Bus.publish(it)) }
        assertFalse(Bus.publish(close("partial", 10.0, 1000.0, 300L).copy(terminal = false)))

        assertTrue(Bus.reportTerminalCensus9330(" live ").isEmpty())
        val all = Bus.reportTerminalCensus9330("live")
        assertEquals(listOf(newer, boundary, older), all)
        assertSame(all, Bus.reportTerminalCensus9330("LIVE"))
        assertSame(all, Bus.reportTerminalCensus9330("live", -1L))
        assertEquals(listOf(newer, boundary), Bus.reportTerminalCensus9330("live", 100L))
        assertEquals(listOf(newer), Bus.reportTerminalCensus9330("live", 101L))
        assertTrue(Bus.reportTerminalCensus9330("live", 102L).isEmpty())
        assertEquals(listOf(paper), Bus.reportTerminalCensus9330("PAPER"))
        assertTrue(Bus.reportTerminalCensus9330("unknown").isEmpty())
        assertEquals(listOf(newer), Bus.terminalEnvelopes7863("live", 100L))
    }

    @Test fun reset_clears_the_report_cache_even_when_the_replayed_bus_reaches_the_same_revision() {
        val old = close("old", Double.NaN, Double.NaN)
        assertTrue(Bus.publish(old))
        val oldProjection = Bus.reportTerminalCensus9330("live")
        val oldRevision = Bus.canonicalRevision7493()
        Bus.terminalEnvelopes7863("live")

        Bus.resetForTest()
        val replacement = close("replacement", 0.01, 25.0)
        assertTrue(Bus.publish(replacement))
        assertEquals(oldRevision, Bus.canonicalRevision7493())
        assertEquals(listOf(replacement), Bus.reportTerminalCensus9330("live"))
        assertEquals(listOf(replacement), Bus.terminalEnvelopes7863("live"))
        assertEquals(listOf(old), oldProjection)
        assertFalse(Bus.seen(old.tradeId))
    }
}
