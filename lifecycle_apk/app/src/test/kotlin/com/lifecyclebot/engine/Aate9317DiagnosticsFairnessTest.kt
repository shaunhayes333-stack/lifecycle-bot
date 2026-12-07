package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class Aate9317DiagnosticsFairnessTest {
    private fun row(kind: String, id: Int, textSize: Int = 0): JSONObject =
        JSONObject().put("kind", kind).put("id", id).put("text", "x".repeat(textSize))

    private fun source(name: String, rows: List<JSONObject>) =
        DiagnosticsPayload9302.SampleSource9317(name, rows.size) {
            DiagnosticsPayload9302.Sample9317(rows.size, { rows[it] })
        }

    private fun finish(out: DiagnosticsPayload9302.Lines, sources: List<DiagnosticsPayload9302.SampleSource9317>,
                       budget: DiagnosticsPayload9302.CaptureBudget9317) {
        val state = JSONObject()
        for (source in sources) state.put(source.name, source.receipt())
        out.finish(JSONObject().put("timeBudgetReached", !budget.hasTime()).put("sampleStates", state)
            .put("captureElapsedMs", budget.elapsedNs() / 1_000_000L).put("captureBudgetOverrunMs", budget.overrunMs()))
    }

    private fun decoded(bytes: ByteArrayOutputStream): List<JSONObject> =
        bytes.toString("UTF-8").lineSequence().filter { it.isNotEmpty() }.map { JSONObject(it) }.toList()

    @Test fun boundedJournalSurvivesVerboseEpisodesWithoutStarvingWaitingEvidence() {
        val journalRows = (127 downTo 0).map { index ->
            DiagnosticsPayload9302.trade(Trade("SELL", "live", 0.05, 0.0001, 1_000L + index,
                mint = "FullCaseSensitiveMint$index", tradingMode = "MOONSHOT", positionId = "lot-$index",
                sig = "confirmed-signature-$index", reason = "PROTECTIVE_EXIT_STOP_LOSS_6450_RISKCLOCK",
                entryCostSol = 0.05, grossProceedsSol = 0.06, pnlPct = 20.0), 100L, emptyList())
        }
        val journal = source("journal", journalRows)
        val waiting = source("waiting", (0 until 256).map { row("waiting_undecided", it, 500) })
        val episodes = source("episodes", (0 until 256).map { row("decision_episode", it, 1_900) })
        val bytes = ByteArrayOutputStream()
        val out = DiagnosticsPayload9302.Lines(bytes)
        val budget = DiagnosticsPayload9302.CaptureBudget9317(2_000_000_000L) { 0L }
        out.append(row("capture", 0))
        out.samples9317(journal, listOf(waiting, episodes), budget)
        finish(out, listOf(journal, waiting, episodes), budget)
        val written = decoded(bytes)
        val trades = written.filter { it.getString("kind") == "journal_row" }
        assertEquals(128, journal.written)
        val rawTradeLines = bytes.toString("UTF-8").lineSequence().filter { it.isNotEmpty() }
            .filter { JSONObject(it).optString("kind") == "journal_row" }.toList()
        assertEquals(journalRows.map { it.toString() }, rawTradeLines)
        assertTrue(waiting.written > 0)
        assertTrue(episodes.written > 0)
        assertEquals(640, journal.written + waiting.written + episodes.written + out.omitted)
        assertTrue(bytes.size() <= DiagnosticsPayload9302.MAX_PLAIN_BYTES)
        assertEquals("capture_end", written.last().getString("kind"))
        assertFalse(written.last().getBoolean("timeBudgetReached"))
    }

    @Test fun receiptsAreWrittenBeforeAnOptionalSnapshotConsumesTheDeadline() {
        var now = 0L
        val budget = DiagnosticsPayload9302.CaptureBudget9317(2_000_000_000L) { now }
        val journal = source("journal", listOf(row("journal_row", 3), row("journal_row", 2), row("journal_row", 1)))
        val bytes = ByteArrayOutputStream()
        val out = DiagnosticsPayload9302.Lines(bytes)
        val health = DiagnosticsPayload9302.SampleSource9317("health", 0) {
            assertEquals("journal must already be on the output stream", 3, journal.written)
            now = 2_500_000_000L
            DiagnosticsPayload9302.Sample9317(0, metadata = row("runtime_health", 0))
        }
        val waiting = DiagnosticsPayload9302.SampleSource9317("waiting", 256) { error("must not sample after timeout") }
        val episodes = DiagnosticsPayload9302.SampleSource9317("episodes", 256) { error("must not sample after timeout") }
        out.samples9317(journal, listOf(health, waiting, episodes), budget)
        finish(out, listOf(journal, health, waiting, episodes), budget)
        val rows = decoded(bytes)
        assertEquals(listOf(3, 2, 1), rows.dropLast(1).map { it.getInt("id") })
        assertEquals("SAMPLED", health.state)
        assertFalse(health.metadataWritten)
        assertTrue(waiting.receipt().isNull("available"))
        assertTrue(episodes.receipt().isNull("notWrittenBeforeDeadline"))
        assertEquals("NOT_SAMPLED_TIME_BUDGET", waiting.state)
        assertTrue(rows.last().getBoolean("timeBudgetReached"))
        assertEquals(500L, rows.last().getLong("captureBudgetOverrunMs"))
    }

    @Test fun oversizedRowDoesNotBlockLaterReceiptsOrAnotherGroup() {
        val journal = source("journal", listOf(row("journal_row", 1, 8_192), row("journal_row", 2)))
        val episodes = source("episodes", listOf(row("decision_episode", 3)))
        val waiting = source("waiting", listOf(row("waiting_undecided", 4)))
        val bytes = ByteArrayOutputStream()
        val out = DiagnosticsPayload9302.Lines(bytes, 4_096)
        val budget = DiagnosticsPayload9302.CaptureBudget9317(2_000_000_000L) { 0L }
        out.samples9317(journal, listOf(episodes, waiting), budget)
        finish(out, listOf(journal, episodes, waiting), budget)
        assertEquals(setOf(2, 3, 4), decoded(bytes).dropLast(1).map { it.getInt("id") }.toSet())
        assertEquals(1, journal.omittedForBytes)
        assertEquals(1, out.omitted)
        assertEquals(0, journal.receipt().getInt("notWrittenBeforeDeadline"))
        assertTrue(bytes.size() <= 4_096)
    }

    @Test fun aWholeRowDeferredByItsShareCanUseEmptyGroupsCapacityExactlyOnce() {
        val original = row("journal_row", 1, 1_400)
        val journal = source("journal", listOf(original))
        val waiting = source("waiting", emptyList())
        val episodes = source("episodes", emptyList())
        val bytes = ByteArrayOutputStream()
        val out = DiagnosticsPayload9302.Lines(bytes, 4_096)
        val budget = DiagnosticsPayload9302.CaptureBudget9317(2_000_000_000L) { 0L }
        out.samples9317(journal, listOf(waiting, episodes), budget)
        finish(out, listOf(journal, waiting, episodes), budget)
        assertEquals(1, journal.written)
        assertEquals(0, out.omitted)
        assertEquals(original.toString(), decoded(bytes).first().toString())
        assertEquals(2, decoded(bytes).size)
        assertEquals(0, waiting.receipt().getInt("available"))
        assertEquals("SAMPLED", episodes.state)
    }

    @Test fun anEmptyJournalDoesNotReserveBytesFromTheOnlyPopulatedGroup() {
        val journal = source("journal", emptyList())
        val waiting = source("waiting", listOf(row("waiting_undecided", 1, 1_400)))
        val episodes = source("episodes", emptyList())
        val bytes = ByteArrayOutputStream()
        val out = DiagnosticsPayload9302.Lines(bytes, 4_096)
        val budget = DiagnosticsPayload9302.CaptureBudget9317(2_000_000_000L) { 0L }
        out.samples9317(journal, listOf(waiting, episodes), budget)
        finish(out, listOf(journal, waiting, episodes), budget)
        assertEquals(1, waiting.written)
        assertEquals(0, out.omitted)
    }

    @Test fun anExpiredDeadlineDoesNotReadSourcesOrInventAnEmptySample() {
        var now = 0L
        val budget = DiagnosticsPayload9302.CaptureBudget9317(2_000_000_000L) { now }
        now = 2_000_000_000L
        val journal = DiagnosticsPayload9302.SampleSource9317("journal", 128) { error("must not load") }
        val episodes = DiagnosticsPayload9302.SampleSource9317("episodes", 256) { error("must not load") }
        val bytes = ByteArrayOutputStream()
        val out = DiagnosticsPayload9302.Lines(bytes)
        out.samples9317(journal, listOf(episodes), budget)
        finish(out, listOf(journal, episodes), budget)
        assertTrue(journal.receipt().isNull("available"))
        assertEquals("NOT_SAMPLED_TIME_BUDGET", journal.state)
        assertEquals(1, decoded(bytes).size)
        assertEquals(0, out.omitted)
        assertTrue(decoded(bytes).single().getBoolean("timeBudgetReached"))
    }

    @Test fun aSlowRowStopsFurtherEncodingAndCountsUnvisitedRowsSeparatelyFromByteOmissions() {
        var now = 0L
        var encoded = 0
        val budget = DiagnosticsPayload9302.CaptureBudget9317(2_000_000_000L) { now }
        val journal = DiagnosticsPayload9302.SampleSource9317("journal", 3) {
            DiagnosticsPayload9302.Sample9317(3, {
                encoded++
                now = 3_000_000_000L
                row("journal_row", it)
            })
        }
        val episodes = DiagnosticsPayload9302.SampleSource9317("episodes", 256) { error("must not load") }
        val bytes = ByteArrayOutputStream()
        val out = DiagnosticsPayload9302.Lines(bytes)
        out.samples9317(journal, listOf(episodes), budget)
        finish(out, listOf(journal, episodes), budget)
        assertEquals(1, encoded)
        assertEquals(1, journal.written)
        assertEquals(2, journal.receipt().getInt("notWrittenBeforeDeadline"))
        assertEquals(0, out.omitted)
        assertEquals(1_000L, decoded(bytes).last().getLong("captureBudgetOverrunMs"))
    }

    @Test fun anExpiredBudgetDoesNotRestartWhenTheClockSupplierMovesBackwards() {
        var now = 0L
        val budget = DiagnosticsPayload9302.CaptureBudget9317(10L) { now }
        now = 10L
        assertFalse(budget.hasTime())
        now = 0L
        assertFalse(budget.hasTime())
    }

    @Test fun shareDeferralPreservesNewestFirstOrderWhenLaterRowsAreSmaller() {
        val original = listOf(row("journal_row", 3, 1_300), row("journal_row", 2), row("journal_row", 1))
        val journal = source("journal", original)
        val episodes = source("episodes", listOf(row("decision_episode", 0, 200)))
        val bytes = ByteArrayOutputStream()
        val out = DiagnosticsPayload9302.Lines(bytes, 4_096)
        val budget = DiagnosticsPayload9302.CaptureBudget9317(2_000_000_000L) { 0L }
        out.samples9317(journal, listOf(episodes), budget)
        finish(out, listOf(journal, episodes), budget)
        assertEquals(original.map { it.toString() }, decoded(bytes).filter { it.optString("kind") == "journal_row" }.map { it.toString() })
        assertEquals(0, out.omitted)
    }

    @Test fun aShareDeferredRowCountsAsUnwrittenIfOptionalSamplingExhaustsTime() {
        var now = 0L
        val budget = DiagnosticsPayload9302.CaptureBudget9317(2_000_000_000L) { now }
        val journal = source("journal", listOf(row("journal_row", 2, 1_400), row("journal_row", 1)))
        val health = DiagnosticsPayload9302.SampleSource9317("health", 0) {
            now = 2_100_000_000L
            DiagnosticsPayload9302.Sample9317(0, metadata = row("runtime_health", 0))
        }
        val bytes = ByteArrayOutputStream()
        val out = DiagnosticsPayload9302.Lines(bytes, 4_096)
        out.samples9317(journal, listOf(health), budget)
        finish(out, listOf(journal, health), budget)
        assertEquals(2, journal.receipt().getInt("notWrittenBeforeDeadline"))
        assertEquals(1, journal.receipt().getInt("rowsConsidered"))
        assertEquals(1, journal.receipt().getInt("deferredBeforeDeadline"))
        assertEquals(1, journal.receipt().getInt("notVisitedBeforeDeadline"))
        assertEquals(0, journal.omittedForBytes)
        assertEquals(0, journal.written)
        assertEquals(1, decoded(bytes).size)
    }

    @Test fun emptyRowGroupsStillCarryTheirHealthAndWaitingMetadata() {
        val journal = source("journal", emptyList())
        val health = DiagnosticsPayload9302.SampleSource9317("health", 0) {
            DiagnosticsPayload9302.Sample9317(0, metadata = row("runtime_health", 1))
        }
        val waiting = DiagnosticsPayload9302.SampleSource9317("waiting", 256) {
            DiagnosticsPayload9302.Sample9317(0, metadata = row("waiting_snapshot", 2))
        }
        val bytes = ByteArrayOutputStream()
        val out = DiagnosticsPayload9302.Lines(bytes)
        val budget = DiagnosticsPayload9302.CaptureBudget9317(2_000_000_000L) { 0L }
        out.samples9317(journal, listOf(health, waiting), budget)
        finish(out, listOf(journal, health, waiting), budget)
        assertTrue(health.metadataWritten)
        assertTrue(waiting.metadataWritten)
        assertEquals(listOf("runtime_health", "waiting_snapshot", "capture_end"), decoded(bytes).map { it.getString("kind") })
    }

    @Test fun anExhaustedPayloadDoesNotLoadOrSerializeAnotherSource() {
        val bytes = ByteArrayOutputStream()
        val out = DiagnosticsPayload9302.Lines(bytes, 4_096)
        val empty = row("capture", 0)
        val overhead = (empty.toString() + "\n").toByteArray(Charsets.UTF_8).size
        assertTrue(out.append(row("capture", 0, 2_048 - overhead)))
        val journal = DiagnosticsPayload9302.SampleSource9317("journal", 128) { error("must not load") }
        val episodes = DiagnosticsPayload9302.SampleSource9317("episodes", 256) { error("must not load") }
        val budget = DiagnosticsPayload9302.CaptureBudget9317(2_000_000_000L) { 0L }
        out.samples9317(journal, listOf(episodes), budget)
        finish(out, listOf(journal, episodes), budget)
        assertEquals("NOT_SAMPLED_BYTE_BUDGET", journal.state)
        assertEquals("NOT_SAMPLED_BYTE_BUDGET", episodes.state)
        assertTrue(journal.receipt().isNull("available"))
        assertEquals(2, decoded(bytes).size)
        assertTrue(bytes.size() <= 4_096)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aSourceCannotSilentlyRaiseItsFixedRowLimit() {
        val journal = DiagnosticsPayload9302.SampleSource9317("journal", 128) {
            DiagnosticsPayload9302.Sample9317(129, { error("must reject before encoding") })
        }
        DiagnosticsPayload9302.Lines(ByteArrayOutputStream()).samples9317(journal, emptyList(),
            DiagnosticsPayload9302.CaptureBudget9317(2_000_000_000L) { 0L })
    }
}
