package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464 as Bus
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope
import com.lifecyclebot.engine.truth.EconomicScorecard9037 as Scorecard
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Actual canonical publication -> report block. No prefiltered Row9037 fixture can hide a missing close. */
class Aate9330ReportCensusTest {
    private val now = 1_700_049_600_000L
    private val dayMs = 86_400_000L

    @Before fun before() = Bus.resetForTest()
    @After fun after() = Bus.resetForTest()

    private fun close(id: String, sol: Double, pct: Double, atMs: Long = now - 1L,
                      mode: String = "LIVE", proof: String = "LIVE_FINALIZED") = Envelope(
        tradeId = "report9330-$id", positionId = "position9330-$id", atMs = atMs,
        realizedPnlSol = sol, realizedReturnPct = pct, mint = "report9330-mint-$id",
        lane = "MOONSHOT", mode = mode, proofState = proof,
        learningEligible = false, learningEligibilityReason = "REPORT_FIXTURE_NOT_TRAINING",
    )

    private fun publish(vararg rows: Envelope) {
        rows.forEach { assertTrue("first terminal ${it.tradeId}", Bus.publish(it)) }
    }

    private fun line(label: String = "all kept", block: String = Scorecard.block9037(now)): String =
        block.lineSequence().single { it.contains("money9037 $label closes=") }

    private fun has(line: String, part: String) = assertTrue(line, line.contains(part))
    private fun net(line: String, amount: Double) = has(line, "net=${"%+.4f".format(amount)} SOL")

    @Test fun missing_return_keeps_its_known_money_and_unknown_outcome_in_the_actual_report() {
        val known = close("known", 0.01, 25.0)
        val unknown = close("unknown-return", 0.02, Double.NaN)
        publish(known, unknown)

        val text = line()
        has(text, "closes=2 (chain-finalised 2, net ${"%+.4f".format(0.03)})")
        net(text, 0.03)
        has(text, "expectancy=${"%+.4f".format(0.015)} SOL / ${"%+.1f".format(25.0)}%")
        has(text, "per observed return (n=1, unknownSol=0)")
        has(text, "25-50:1"); has(text, "unknown:1")
        assertEquals(listOf(known), Bus.terminalEnvelopes7863("live"))
        assertEquals(2, Bus.canonicalUnique())
    }

    @Test fun missing_money_keeps_the_measured_return_and_makes_report_totals_unavailable() {
        val known = close("known", 0.02, 30.0)
        publish(known, close("unknown-money", Double.NaN, 100.0))

        val text = line()
        has(text, "closes=2 (chain-finalised 2, net UNAVAILABLE)")
        has(text, "net=UNAVAILABLE SOL pf=- expectancy=UNAVAILABLE SOL")
        has(text, "/ ${"%+.1f".format(65.0)}% per observed return (n=2, unknownSol=1)")
        has(text, "25-50:1"); has(text, "100-200:1"); has(text, "unknown:0")
        assertEquals(listOf(known), Bus.terminalEnvelopes7863("LIVE"))
    }

    @Test fun missing_money_and_return_cannot_turn_a_kept_close_into_an_empty_report() {
        publish(close("both-unknown", Double.NaN, Double.NaN))

        val text = line()
        has(text, "closes=1 (chain-finalised 1, net UNAVAILABLE)")
        has(text, "net=UNAVAILABLE SOL pf=- expectancy=UNAVAILABLE SOL / UNAVAILABLE%")
        has(text, "per observed return (n=0, unknownSol=1)")
        has(text, "loss:0"); has(text, "1000+:0"); has(text, "unknown:1")
        assertTrue(Bus.terminalEnvelopes7863("live").isEmpty())
        assertEquals(1, Bus.canonicalUnique())
    }

    @Test fun every_nonfinite_form_remains_a_counted_close_without_becoming_a_loss_or_tail_winner() {
        val flat = close("flat", 0.0, 0.0)
        publish(flat)
        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY).forEachIndexed { i, missing ->
            publish(close("money-$i", missing, 25.0), close("return-$i", 0.01, missing),
                close("both-$i", missing, missing))
        }

        val text = line()
        has(text, "closes=10 (chain-finalised 10, net UNAVAILABLE)")
        has(text, "net=UNAVAILABLE SOL pf=- expectancy=UNAVAILABLE SOL")
        has(text, "per observed return (n=4, unknownSol=6)")
        has(text, "loss:0 0-25:1 25-50:3"); has(text, "1000+:0 unknown:6")
        assertEquals(listOf(flat), Bus.terminalEnvelopes7863("live"))
        assertEquals(10, Bus.canonicalUnique())
    }

    @Test fun nonterminal_partials_other_modes_and_blank_identities_do_not_enter_live_close_counts() {
        val live = close("live", -0.01, -5.0, mode = "lIvE")
        publish(live, close("paper", Double.NaN, Double.NaN, mode = "PAPER"),
            close("unknown-mode", Double.NaN, Double.NaN, mode = "unknown"))
        assertFalse(Bus.publish(close("partial", Double.NaN, Double.NaN).copy(terminal = false)))
        assertFalse(Bus.publish(close("blank-trade", Double.NaN, Double.NaN).copy(tradeId = "")))
        assertFalse(Bus.publish(close("blank-position", Double.NaN, Double.NaN).copy(positionId = "")))

        val text = line()
        has(text, "closes=1 (chain-finalised 1,")
        net(text, -0.01)
        has(text, "per observed return (n=1, unknownSol=0)"); has(text, "loss:1"); has(text, "unknown:0")
        assertEquals(listOf(live), Bus.terminalEnvelopes7863("live"))
        assertEquals(3, Bus.canonicalUnique())
    }

    @Test fun an_unproved_terminal_stays_in_the_census_without_erasing_separately_known_finalized_money() {
        val finalized = close("finalized", 0.02, 30.0)
        publish(finalized, close("unproved", Double.NaN, 100.0, proof = "SIGNATURE_ONLY_UNPROVED"))

        val text = line()
        has(text, "closes=2 (chain-finalised 1, net ${"%+.4f".format(0.02)})")
        has(text, "net=UNAVAILABLE SOL pf=- expectancy=UNAVAILABLE SOL")
        has(text, "per observed return (n=2, unknownSol=1)")
        assertEquals(listOf(finalized), Bus.terminalEnvelopes7863("live"))
    }

    @Test fun duplicate_deliveries_and_later_revisions_cannot_replace_the_first_position_economics() {
        val first = close("first-lot", Double.NaN, 100.0)
        publish(first)
        val before = Bus.canonicalRevision7493()
        assertFalse(Bus.publish(first))
        assertFalse(Bus.publish(first.copy(atMs = now, realizedPnlSol = 9.0, realizedReturnPct = 9_000.0)))
        assertFalse(Bus.publish(first.copy(tradeId = "report9330-revision", atMs = now, realizedPnlSol = 9.0)))
        assertEquals(before, Bus.canonicalRevision7493())
        val reentry = close("second-lot", -0.01, -10.0).copy(mint = first.mint)
        publish(reentry)

        val text = line()
        has(text, "closes=2 (chain-finalised 2, net UNAVAILABLE)")
        has(text, "net=UNAVAILABLE SOL"); has(text, "loss:1"); has(text, "100-200:1")
        has(text, "1000+:0"); has(text, "per observed return (n=2, unknownSol=1)")
        assertEquals(listOf(reentry), Bus.terminalEnvelopes7863("live"))
        assertEquals(2, Bus.canonicalUnique())
    }

    @Test fun the_original_today_seven_day_and_retained_windows_include_their_own_unknowns() {
        val today = Scorecard.utcDayStartMs9037(now)
        val week = now - 7L * dayMs
        publish(close("before-week", -0.10, -10.0, week - 1L),
            close("at-week", Double.NaN, 50.0, week),
            close("before-today", 0.10, 25.0, today - 1L),
            close("at-today", 0.20, 100.0, today),
            close("at-now", 0.03, Double.NaN, now))

        val block = Scorecard.block9037(now)
        val current = line("today", block)
        has(current, "closes=2"); net(current, 0.23)
        has(current, "per observed return (n=1, unknownSol=0)"); has(current, "unknown:1")
        val seven = line("7 days", block)
        has(seven, "closes=4"); has(seven, "net=UNAVAILABLE SOL")
        has(seven, "per observed return (n=3, unknownSol=1)")
        val retained = line("all kept", block)
        has(retained, "closes=5"); has(retained, "net=UNAVAILABLE SOL")
        has(retained, "per observed return (n=4, unknownSol=1)")
        assertEquals(3, Bus.terminalEnvelopes7863("live").size)
        assertEquals(1, Bus.terminalEnvelopes7863("live", today).size)
    }

    @Test fun reset_and_republication_rebuild_the_same_unknown_population_and_deduplicate_again() {
        val rows = listOf(close("known", -0.01, -10.0), close("missing-return", 0.02, Double.NaN),
            close("missing-money", Double.NaN, 50.0))
        publish(*rows.toTypedArray())
        val initial = line()
        has(initial, "closes=3"); has(initial, "unknownSol=1"); has(initial, "unknown:1")
        val strictIds = Bus.terminalEnvelopes7863("live").map { it.tradeId }

        // The bus itself is replayed by its existing producer; this tests a fresh bus/cache, not disk durability.
        Bus.resetForTest()
        publish(*rows.toTypedArray())
        rows.forEach { assertFalse(Bus.publish(it)) }
        assertEquals(initial, line())
        assertEquals(strictIds, Bus.terminalEnvelopes7863("live").map { it.tradeId })
        assertEquals(3, Bus.canonicalUnique())
    }

    @Test fun report_reads_leave_the_strict_cache_revision_and_consumer_delivery_state_unchanged() {
        publish(close("known", 0.01, 25.0), close("missing", Double.NaN, Double.NaN))
        Bus.registerConsumer("ReportCensusObserver9330")
        val strict = Bus.terminalEnvelopes7863("live")
        val cache = Bus.terminalCacheLine9026()
        val revision = Bus.canonicalRevision7493()
        val pending = Bus.pending("ReportCensusObserver9330").toSet()
        repeat(3) { has(line(), "closes=2") }

        assertEquals(cache, Bus.terminalCacheLine9026())
        assertEquals(revision, Bus.canonicalRevision7493())
        assertEquals(pending, Bus.pending("ReportCensusObserver9330").toSet())
        assertEquals(0, Bus.consumerUnique("ReportCensusObserver9330"))
        assertEquals(0, Bus.consumerExcludedUnique("ReportCensusObserver9330"))
        assertSame(strict, Bus.terminalEnvelopes7863("live"))
    }

    @Test fun complete_finite_closes_preserve_the_original_losses_flats_tail_and_money() {
        publish(close("loss", -0.01, -10.0), close("flat", 0.0, 0.0),
            close("ordinary", 0.02, 25.0), close("tail", 0.04, 5_688.0))

        val text = line()
        has(text, "closes=4 (chain-finalised 4,"); net(text, 0.05)
        has(text, "pf=${"%.2f".format(6.0)}")
        has(text, "per observed return (n=4, unknownSol=0)")
        has(text, "loss:1 0-25:1 25-50:1"); has(text, "1000+:1 unknown:0")
        assertEquals(4, Bus.terminalEnvelopes7863("live").size)
        assertEquals(5_688.0, Bus.terminalEnvelopes7863("live").single { it.positionId == "position9330-tail" }.realizedReturnPct, 0.0)
    }
}
