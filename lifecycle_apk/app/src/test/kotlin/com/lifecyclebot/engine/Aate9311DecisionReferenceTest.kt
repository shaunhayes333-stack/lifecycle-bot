package com.lifecyclebot.engine

import com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent
import com.lifecyclebot.engine.truth.AdmissionEdge8180
import com.lifecyclebot.engine.truth.EntryEconomics8329
import com.lifecyclebot.engine.truth.ExecTrace9087
import com.lifecyclebot.engine.truth.TokenFacts
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/** A mutable call mark cannot masquerade as the immutable buy decision or a realised position return. */
class Aate9311DecisionReferenceTest {
    private val x = ExecTrace9087
    private val t = 1_800_000_000_000L
    private val mint = "Reference9311${"7".repeat(31)}"

    @Before fun before() { x.resetForTest9087() }
    @After fun after() { x.resetForTest9087() }

    private fun ticket() = ExecutionIntent(attemptId = "LIVE:$mint:MOONSHOT:17", candidateId = "candidate", candidateVersion = 17L,
        mint = mint, mode = "LIVE", canonicalLane = "MOONSHOT", fdgVerdict = "ALLOW", fdgAllowed = true,
        authorityVersion = 17L, resolvedSize = .0517, createdAt = t, symbol = "REF",
        executableMarkPriceUsd6613 = .000024, executableMarkTimestampMs6613 = t - 2_000L,
        executableMarkSource6613 = "DEXSCREENER", executableMarkVenue9311 = "own-pool")

    private fun confirmed(intent: ExecutionIntent?, callPrice: Double, callAt: Long = t + 900L,
                          ticketAt: Long = intent?.createdAt ?: t): ExecTrace9087.Leg9087 {
        x.buyStart9087(mint, "REF", "MOONSHOT", callPrice, callAt, t + 1_000L,
            ticketAtMs9114 = ticketAt, intent9311 = intent, callPriceSource9311 = "CALL_SOURCE")
        x.onTx9087(mint, "BUY", "SUBMIT_ATTEMPTED", "JUPITER", t + 1_100L, "signed")
        x.onTx9087(mint, "BUY", "CONFIRMED", "JUPITER", t + 2_000L, "signed")
        return requireNotNull(x.journalLeg9278(mint, "BUY", "signed"))
    }

    private fun columns(leg: ExecTrace9087.Leg9087, fill: Double) = x.COLUMNS_9087.zip(x.columns9087(leg, fill)).toMap()

    @Test fun tinyLaterCallMarkDoesNotInventDecisionSlippage() {
        // A source-level counterexample with GV4's recorded fill, not a reconstruction of its unavailable decision trace.
        val fill = 2.4775837630944206e-5
        val rawCall = fill / 167001.0
        val intent = ticket().copy(executableMarkPriceUsd6613 = fill / 1.01)
        val leg = confirmed(intent, rawCall)
        val row = columns(leg, fill)
        assertEquals("1.00", row["Fill vs Decision (%)"])
        assertEquals(intent.executableMarkPriceUsd6613, row["Decision Price (USD)"]!!.toDouble(), 0.0)
        assertEquals("3000", row["Decision Price Age (ms)"])
        assertEquals((t - 2_000L).toString(), row["Decision Price Observed At (ms)"])
        assertEquals("DEXSCREENER", row["Decision Price Source"])
        assertEquals("own-pool", row["Decision Price Venue"])
        assertEquals(rawCall, row["Call Price (USD)"]!!.toDouble(), 0.0)
        assertEquals((t + 900L).toString(), row["Call Price Observed At (ms)"])
        assertEquals("CALL_SOURCE", row["Call Price Source"])
        assertEquals(intent.attemptId, row["Decision Attempt"])
        assertEquals("17", row["Decision Candidate Version"])
        assertEquals(16_700_000.0, (rawCall.let { fill / it } - 1.0) * 100.0, 0.000001)
    }

    @Test fun newerSealCarriesItsOwnClockAndSourceWithoutBorrowingMarkVenue() {
        val intent = ticket().copy(sealPriceUsd9127 = .000025, sealPriceAtMs9127 = t - 500L, sealPriceSource9311 = "CURVE_ACCOUNT")
        val row = columns(confirmed(intent, .00001), .0000255)
        assertEquals("NEWER_SEAL", row["Decision Price Basis"])
        assertEquals("2.00", row["Fill vs Decision (%)"])
        assertEquals("1500", row["Decision Price Age (ms)"])
        assertEquals("CURVE_ACCOUNT", row["Decision Price Source"])
        assertEquals("", row["Decision Price Venue"])
        assertEquals(.000025, EntryEconomics8329.approvedPrice9067(intent)!!, 0.0)
    }

    @Test fun admissionPriceRequiresItsOriginalCandidateAndKeepsUnknownVenue() {
        val fact = TokenFacts.Fact(.000023, "CHAIN_VAULT_READ_8963_RAYDIUM", TokenFacts.Rank.CHAIN, t - 2_000L)
        val proof = AdmissionEdge8180.Proof8198("LIVE", mint, "MOONSHOT", 17L, "EDGE", "SETUP", t - 1_000L,
            admissionPrice9067 = fact)
        val intent = ticket().copy(executableMarkPriceUsd6613 = 0.0, executableMarkTimestampMs6613 = 0L, admissionProof = proof)
        val ref = requireNotNull(EntryEconomics8329.approvedReference9311(intent))
        assertEquals("BOUND_ADMISSION", ref.basis)
        assertEquals(fact.value, ref.priceUsd, 0.0)
        assertEquals(fact.source, ref.source)
        assertEquals(fact.observedAtMs, ref.observedAtMs)
        assertEquals("", ref.venue)
        assertNull(EntryEconomics8329.approvedReference9311(intent.copy(candidateVersion = 18L)))
        assertNull(EntryEconomics8329.approvedReference9311(intent.copy(mint = "other")))
        assertNull(EntryEconomics8329.approvedReference9311(intent.copy(mode = "PAPER")))
    }

    @Test fun sealFallbackAndUnknownObservationKeepTheExistingApprovedValue() {
        val noMark = ticket().copy(executableMarkPriceUsd6613 = 0.0, executableMarkTimestampMs6613 = 0L,
            sealPriceUsd9127 = 1e-13, sealPriceAtMs9127 = t - 200L)
        val ref = requireNotNull(EntryEconomics8329.approvedReference9311(noMark))
        assertEquals("SEAL_FALLBACK", ref.basis)
        assertEquals(1e-13, EntryEconomics8329.approvedPrice9067(noMark)!!, 0.0)
        assertEquals("", ref.source)
        assertEquals("", ref.venue)
        val unclocked = ticket().copy(executableMarkTimestampMs6613 = 0L)
        val row = columns(confirmed(unclocked, .00003, callAt = t + 1_500L), .000024)
        assertEquals(.000024, row["Decision Price (USD)"]!!.toDouble(), 0.0)
        assertEquals("", row["Decision Price Observed At (ms)"])
        assertEquals("", row["Decision Price Age (ms)"])
        assertEquals("a future-stamped raw call mark keeps its original clock", (t + 1_500L).toString(), row["Call Price Observed At (ms)"])
    }

    @Test fun absentOrWrongTicketCannotSupplyTheDecisionReference() {
        val original = ticket()
        for (intent in listOf(null, original.copy(mint = "other"), original.copy(mode = "PAPER"),
            original.copy(canonicalLane = "EXPRESS"), original.copy(createdAt = t - 1L))) {
            x.resetForTest9087()
            val row = columns(confirmed(intent, 1e-11, ticketAt = t), .000024)
            assertEquals("UNKNOWN", row["Decision Price Basis"])
            assertEquals("", row["Decision Price (USD)"])
            assertEquals("", row["Fill vs Decision (%)"])
            assertEquals(1e-11, row["Call Price (USD)"]!!.toDouble(), 0.0)
            assertEquals("", row["Decision Attempt"])
        }
    }

    @Test fun legacyRawReferenceSurvivesWithoutBeingRelabelledOrClamped() {
        val raw = 1.483573849911329e-10
        val old = JSONObject().put("side", "BUY").put("mint", mint).put("sym", "OLD").put("reason", "MOONSHOT")
            .put("callMs", t + 1_000L).put("px", raw).put("pxAgeMs", 17L).put("decidedMs", t).put("firstDecidedMs", t - 10_000L)
        val before = old.toString()
        val leg = x.readLeg9311(old)
        val row = columns(leg, .000024775837630944206)
        assertEquals(before, old.toString())
        assertEquals(raw, leg.decisionPx, 0.0)
        assertEquals(raw, JSONObject(leg.json()).getDouble("px"), 0.0)
        assertEquals("LEGACY_CALL_MARK", row["Decision Price Basis"])
        assertEquals("", row["Decision Price (USD)"])
        assertEquals("", row["Fill vs Decision (%)"])
        assertEquals(raw, row["Call Price (USD)"]!!.toDouble(), 0.0)
        assertEquals((t + 983L).toString(), row["Call Price Observed At (ms)"])
    }

    @Test fun exactReferenceAndRawObservationRoundTripTogether() {
        val original = confirmed(ticket(), 1e-13)
        val restored = x.readLeg9311(JSONObject(original.json()))
        assertEquals(original.reference9311, restored.reference9311)
        assertEquals(original.attemptId9311, restored.attemptId9311)
        assertEquals(original.candidateVersion9311, restored.candidateVersion9311)
        assertEquals(original.confirmedSignature9278, restored.confirmedSignature9278)
        assertEquals(columns(original, .000024), columns(restored, .000024))
    }

    @Test fun genuineTinyApprovedPriceAndLargeRealMoveAreNotSuppressed() {
        val intent = ticket().copy(executableMarkPriceUsd6613 = 1e-15)
        val leg = confirmed(intent, .000024)
        assertEquals(1e-15, columns(leg, 1.5e-15)["Decision Price (USD)"]!!.toDouble(), 0.0)
        assertEquals("50.00", columns(leg, 1.5e-15)["Fill vs Decision (%)"])
        assertEquals("900.00", columns(leg, 1e-14)["Fill vs Decision (%)"])
        assertEquals(.000024, columns(leg, 1e-14)["Call Price (USD)"]!!.toDouble(), 0.0)
    }

    @Test fun laterQuoteAttemptCannotReplaceTheSealedDecisionReference() {
        val intent = ticket()
        x.buyStart9087(mint, "REF", "MOONSHOT", 1e-11, t + 900L, t + 1_000L, ticketAtMs9114 = t, intent9311 = intent)
        x.noteSealedBuyQuote9190(intent, .0000241, .000024, t + 1_050L)
        x.onTx9087(mint, "BUY", "SUBMIT_ATTEMPTED", "JUPITER", t + 1_100L, "first")
        x.noteSealedBuyQuote9190(intent, .000020, .000019, t + 1_150L)
        x.onTx9087(mint, "BUY", "SUBMIT_ATTEMPTED", "PUMP_LOCAL", t + 1_200L, "second")
        x.onTx9087(mint, "BUY", "CONFIRMED", "JUPITER", t + 2_000L, "first")
        val settled = requireNotNull(x.journalLeg9278(mint, "BUY", "first"))
        assertEquals(intent.executableMarkPriceUsd6613, settled.reference9311!!.priceUsd, 0.0)
        assertEquals(.0000241, settled.quote9190, 0.0)
        assertEquals(.000024, settled.approvedPrice9294, 0.0)
        assertNull(x.journalLeg9278(mint, "BUY", "second"))
    }

    @Test fun aResealedMintRetainsLateConfirmationOnItsSignedOriginalAttempt() {
        val first = ticket()
        val second = first.copy(attemptId = "${first.attemptId}-second", candidateVersion = first.candidateVersion + 1,
            createdAt = t + 1_300L, executableMarkPriceUsd6613 = .000030)
        x.buyStart9087(mint, "REF", "MOONSHOT", .000024, t + 100, t + 1_000L, t, intent9311 = first)
        x.noteSealedBuyQuote9190(first, .000025, .000024, t + 1_050L)
        x.onTx9087(mint, "BUY", "SUBMIT_ATTEMPTED", "JUPITER", t + 1_100L, "sig1", first.attemptId)
        x.buyStart9087(mint, "REF", "MOONSHOT", .000030, t + 1_400L, t + 1_500L, second.createdAt, intent9311 = second)
        x.noteSealedBuyQuote9190(second, .000031, .000030, t + 1_510L)
        // This older ticket's delayed route callback must not re-price the second ticket.
        x.noteSealedBuyQuote9190(first, .000080, .000024, t + 1_520L)
        x.noteSealedBuyQuote9190(second.copy(candidateVersion = first.candidateVersion), .000090, .000030, t + 1_530L)
        x.noteSealedBuyQuote9190(second.copy(createdAt = first.createdAt), .000100, .000030, t + 1_540L)
        x.noteSealedBuyQuote9190(second.copy(mode = "PAPER"), .000110, .000030, t + 1_550L)
        x.noteQuote9190(mint, "BUY", .000120, .000030)
        x.onTx9087(mint, "BUY", "SUBMIT_ATTEMPTED", "PUMP_LOCAL", t + 1_600L, "sig2", second.attemptId)
        x.onTx9087(mint, "BUY", "CONFIRMED", "JUPITER", t + 1_900L, "sig1", second.attemptId)
        assertNull(x.journalLeg9278(mint, "BUY", "sig1"))
        x.onTx9087(mint, "BUY", "CONFIRMED", "JUPITER", t + 2_000L, "sig1", first.attemptId)
        val a = requireNotNull(x.journalLeg9278(mint, "BUY", "sig1"))
        assertEquals(first.attemptId, a.attemptId9311)
        assertEquals(t + 1_100L, a.submitMs)
        assertEquals(.000025, a.quote9190, 0.0)
        assertNull(x.journalLeg9278(mint, "BUY", "sig2"))
        x.onTx9087(mint, "BUY", "CONFIRMED", "PUMP_LOCAL", t + 2_100L, "sig2", second.attemptId)
        val b = requireNotNull(x.journalLeg9278(mint, "BUY", "sig2"))
        assertEquals(second.attemptId, b.attemptId9311)
        assertEquals(t + 1_600L, b.submitMs)
        assertEquals(.000031, b.quote9190, 0.0)
    }

    @Test fun productionWiringKeepsTheImmutableReferenceAndCallObservationSeparate() {
        val root = File("src/main/kotlin/com/lifecyclebot")
        val executor = File(root, "engine/Executor.kt").readText()
        val gate = File(root, "engine/ExecutableOpenGate.kt").readText()
        assertTrue(executor.contains("intent9311 = sealedIntent7835, callPriceSource9311 = ts.lastPriceSource"))
        assertTrue(gate.contains("executableMarkVenue9311 = entryMark7096?.pairId ?: \"\""))
        assertTrue(gate.contains("executableMarkVenue9311 = refreshedMark6614?.pairId ?: intent.executableMarkVenue9311"))
        assertTrue(gate.contains("sealPriceSource9311 = seal9127.source"))
        assertFalse("the display-only drift is not charged to PAPER", executor.contains("liveDrift9187"))
        assertEquals(x.COLUMNS_9087.size, x.columns9087(null, 1.0).size)
    }
}
