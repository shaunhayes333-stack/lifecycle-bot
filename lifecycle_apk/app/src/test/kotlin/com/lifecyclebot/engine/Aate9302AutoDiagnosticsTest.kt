package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger

class Aate9302AutoDiagnosticsTest {
    @Test fun episodeKeepsItsModeAndDecisionEconomicsWithoutBorrowingLabelCosts() {
        val episode = DecisionEpisode8535.DiagnosticEpisode9302("FullCaseSensitiveMint", "CASHGEN", 7L,
            100L, 300L, "CASHFLOW_SCALP", "47/100:Y", "ADMIT:NATIVE", "hash", "BLOCK:EXECUTION_ECONOMICS",
            "EXEC", "LATER_LABEL", "LIVE", 200L, -2.72, 7.01, 0.031, 1.5, laterLabelObservedAtMs=280L,
            nativeAtMs=150L, fdgAtMs=210L, ticketAtMs=220L, execAtMs=250L)
        val row = DiagnosticsPayload9302.episode(episode, 50L, emptyList())
        assertEquals("LIVE", row.getString("mode"))
        assertEquals(200L, row.getLong("admissionAtMs"))
        assertEquals("ADMISSION_NOT_EXECUTOR_QUOTE", row.getString("economicsStage"))
        assertEquals(7.01, row.getDouble("costPct"), 0.0)
        assertEquals(-2.72, row.getDouble("expectedNetPct"), 0.0)
        assertEquals(0.031, row.getDouble("costSizeSol"), 0.0)
        assertEquals("LATEST_MINT_LANE_NOT_EXACT_EPISODE", row.getString("laterLabelMatch"))
        assertEquals(280L, row.getLong("laterLabelObservedAtMs"))
        assertFalse(row.getBoolean("laterLabelIsExactEpisode"))
        assertTrue(row.isNull("laterLabelSourceDecisionAtMs"))
        assertEquals(210L, row.getLong("fdgAtMs"))
        assertEquals(250L, row.getLong("execAtMs"))
        assertTrue(row.isNull("closeAtMs"))
        assertEquals("LATEST_OBSERVATION_FOR_CANDIDATE_VERSION_NOT_EXECUTION_ATTEMPT", row.getString("stageClock"))
        assertFalse(row.getBoolean("execStageProvesFill"))
    }

    @Test fun consentPinsOnlyASafeHttpsOrigin() {
        assertEquals("https://owner.turso.io", DiagnosticsPayload9302.endpoint("libsql://owner.turso.io"))
        assertEquals("https://owner.turso.io", DiagnosticsPayload9302.endpoint("https://OWNER.turso.io:443/"))
        for (bad in listOf("http://owner.turso.io", "https://owner.turso.io/path", "https://owner.turso.io?token=secret",
            "https://owner.turso.io#other", "https://user:secret@owner.turso.io", "https://owner.turso.io:444", "")) {
            assertNull(bad, DiagnosticsPayload9302.endpoint(bad))
        }
    }

    @Test fun secretsAndCredentialedUrlsAreRemovedWithoutLowercasingAssetIds() {
        val key = "test-private-secret-1234567890"
        val mint = "AbCdEFghJKmNPQrSTuvWXyz123456789abcdefghpump"
        val text = "mint=$mint auth_token=$key https://provider.invalid/rpc?api-key=$key Bearer $key"
        val cleaned = DiagnosticsPayload9302.redact(text, listOf(key))
        assertTrue(cleaned.contains(mint))
        assertFalse(cleaned.contains(key))
        assertFalse(cleaned.contains("provider.invalid"))
        assertTrue(cleaned.contains("REDACTED"))
    }

    @Test fun aByteLimitOmitsWholeRowsAndKeepsACompletionReceipt() {
        val bytes = ByteArrayOutputStream()
        val out = DiagnosticsPayload9302.Lines(bytes, 4096)
        assertTrue(out.append(JSONObject().put("kind", "capture")))
        assertFalse(out.append(JSONObject().put("kind", "oversized").put("text", "x".repeat(4096))))
        assertTrue(out.append(JSONObject().put("kind", "journal_row").put("mint", "AbC")))
        out.finish(JSONObject().put("timeBudgetReached", false))
        val rows = bytes.toString("UTF-8").lineSequence().filter { it.isNotBlank() }.map { JSONObject(it) }.toList()
        assertEquals(3, rows.size)
        assertEquals(1, rows.last().getInt("omittedForByteLimit"))
        assertEquals(2, rows.last().getInt("rows"))
        assertTrue(bytes.size() <= 4096)
    }

    @Test fun aTailNeverExportsAnIncompleteAppendedRowOrReadsTheWholeFile() {
        val file = File.createTempFile("auto-diag-tail", ".jsonl")
        try {
            file.writeText("x".repeat(DiagnosticsPayload9302.TAIL_BYTES * 2) + "\n{\"mint\":\"AbC\"}\n{\"mint\":\"unfinished")
            val tail = DiagnosticsPayload9302.tail(file)
            assertEquals(listOf("{\"mint\":\"AbC\"}"), tail.lines)
            assertEquals(DiagnosticsPayload9302.TAIL_BYTES.toLong(), tail.endOffset - tail.startOffset)
            assertTrue(tail.startOffset > 0)
        } finally { file.delete() }
    }

    @Test fun journalReceiptsKeepReentriesPartialsAndModeSeparate() {
        val trade = Trade("PARTIAL_SELL", "live", 0.02, 0.003, 200L, mint="AbC", tradingMode="CORE",
            positionId="position-one", operationId="partial-two", economicEventId="economic-three", partialSequence=2,
            proofState="LIVE_BROADCAST", feeSol=0.001, grossProceedsSol=0.02, soldCostBasisSol=0.005,
            canonicalConsumedRaw=BigInteger("12345678901234567890"), pnlPct=Double.NaN)
        val row = DiagnosticsPayload9302.trade(trade, 100L, emptyList())
        assertEquals("AbC", row.getString("mint"))
        assertEquals("live", row.getString("mode"))
        assertEquals("LIVE_BROADCAST", row.getString("proofState"))
        assertEquals("position-one", row.getString("positionId"))
        assertEquals("economic-three", row.getString("economicEventId"))
        assertEquals("12345678901234567890", row.getString("consumedRawQty"))
        assertTrue(row.isNull("pnlPct"))
        assertTrue(row.getBoolean("inCaptureSession"))
        assertFalse(DiagnosticsPayload9302.trade(trade, 300L, emptyList()).getBoolean("inCaptureSession"))
        assertTrue(DiagnosticsPayload9302.trade(trade, 0L, emptyList()).isNull("inCaptureSession"))
    }

    @Test fun laterResearchCannotPretendToBeAFillOrIncludeUnrequestedSecrets() {
        val raw = JSONObject().put("mint", "AbC").put("t", 1234L).put("lane", "EXPRESS").put("net", 1100)
            .put("apiKey", "do-not-export-this").put("precursor9049", JSONObject().put("volume5m", 4)
                .put("volumeObservedAt", 1200L).put("privateKey", "do-not-export-this").put("endpointUrl", "https://example.invalid"))
        val out = requireNotNull(DiagnosticsPayload9302.research(raw.toString(), "edge_research_8877.jsonl", emptyList()))
        assertEquals("later_labeled_observation", out.getString("kind"))
        assertFalse(out.getBoolean("labelIsExecutedProfit"))
        assertFalse(out.toString().contains("do-not-export-this"))
        assertFalse(out.toString().contains("example.invalid"))
        assertEquals(4, out.getJSONObject("precursor9049").getInt("volume5m"))
        assertEquals(1200L, out.getJSONObject("precursor9049").getLong("volumeObservedAt"))
    }
}
