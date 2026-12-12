package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExecTrace9087 as X
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** BJL's retained first-send span was 363.473 s, while its retry path reached the last broadcast near the end. */
class Aate9465SignatureClockTest {
    private val t = 1_800_000_000_000L
    private val mint = "BJL6UgRceGFc5JVtX7EPrVQdCbertqNtyVdAFWyHETCH"
    @Before fun before() { X.resetForTest9087() }
    @After fun after() { X.resetForTest9087() }
    private fun cols(l: X.Leg9087) = (X.COLUMNS_9087.zip(X.columns9087(l, .001109333264)) +
        X.COLUMNS_9465.zip(X.columns9465(l))).toMap()

    private fun legacy(sends: Int = 2) = JSONObject().put("side", "SELL").put("mint", mint).put("sym", "BJL")
        .put("reason", "TREASURY_TIME_EXIT_SWEEP").put("callMs", t + 849).put("decidedMs", t)
        .put("px", .001117991671391743).put("pxAgeMs", 7313).put("submitMs", t + 86936)
        .put("confirmMs", t + 450409).put("submits", sends).put("route", "JUPITER").put("confirmedSignature9278", "final")

    @Test fun oldMultiSendDoesNotInventAChainConfirmationClockOrEraseRecoveryDelay() {
        val original = legacy(); val before = original.toString(); val leg = X.readLeg9311(original); val c = cols(leg)
        assertEquals("", c["Send->Confirmed (ms)"])
        assertEquals("363473", c["First Send->Confirmed (ms)"])
        assertEquals("450409", c["Decision->Confirmed (ms)"])
        assertEquals("86087", c["Call->Send (ms)"])
        assertEquals("UNKNOWN_CONFIRMED_SIGNATURE_SEND", c["Confirmed Send Clock Basis"])
        assertEquals("", c["Submitted Decision Reason"])
        assertEquals(t + 86936, leg.submitMs); assertEquals(.001117991671391743, leg.decisionPx, 0.0)
        assertEquals(before, original.toString())
        assertEquals(c, cols(X.readLeg9311(JSONObject(leg.json()))))
    }

    @Test fun singleSignedLegacySendIsExplicitlyIdentifiable() {
        val c = cols(X.readLeg9311(legacy(1)))
        assertEquals("363473", c["Send->Confirmed (ms)"])
        assertEquals("LEGACY_SINGLE_SIGNED_SEND", c["Confirmed Send Clock Basis"])
        val unsigned = legacy(1).put("confirmedSignature9278", "")
        assertEquals("", cols(X.readLeg9311(unsigned))["Send->Confirmed (ms)"])
    }

    @Test fun successfulRetryOwnsItsSendQuoteCallAndReasonWhileFirstTriggerStays() {
        // Exact controlled clocks, not reconstructed precision from BJL's rounded path text.
        X.sellTrigger9087(mint, "TREASURY_TIME_EXIT_SWEEP", t)
        X.sellStart9087(mint, "BJL", "FIRST_CALL", 1.0, t, t + 849)
        X.noteQuote9190(mint, "SELL", .08)
        X.onTx9087(mint, "SELL", "SUBMIT_ATTEMPTED", "JUPITER", t + 86936, "first")
        X.sellStart9087(mint, "BJL", "RECOVERY_CALL", .95, t + 447349, t + 447349)
        X.noteQuote9190(mint, "SELL", .074)
        X.onTx9087(mint, "SELL", "SUBMIT_ATTEMPTED", "JUPITER", t + 448900, "final")
        X.onTx9087(mint, "SELL", "CONFIRMED", "JUPITER", t + 450409, "final")
        val leg = X.journalLeg9278(mint, "SELL", "final")!!; val c = cols(leg)
        assertEquals("1509", c["Send->Confirmed (ms)"]); assertEquals("363473", c["First Send->Confirmed (ms)"])
        assertEquals("450409", c["Decision->Confirmed (ms)"]); assertEquals("1551", c["Confirmed Attempt Call->Send (ms)"])
        assertEquals("2", c["Execution Calls"]); assertEquals("2", c["Sends"])
        assertEquals("TREASURY_TIME_EXIT_SWEEP", c["Decision Reason"]); assertEquals("RECOVERY_CALL", c["Submitted Decision Reason"])
        assertEquals(.074, leg.quote9190, 0.0); assertEquals(t + 86936, leg.submitMs)
        assertNull(X.journalLeg9278(mint, "SELL", "first"))
        val restored = X.readLeg9311(JSONObject(leg.json()))
        assertEquals(c, cols(restored)); assertEquals(2, restored.sendsBySignature.size)
        assertTrue(X.recentLines9087().first().contains("send->confirmed 1.5s firstSend->confirmed 363.5s total 450.4s"))
    }

    @Test fun resendingTheSameSignatureKeepsItsFirstSendAndUnknownSignatureCannotSealALeg() {
        X.sellStart9087(mint, "BJL", "STOP", 1.0, t, t)
        X.onTx9087(mint, "SELL", "SUBMIT_ATTEMPTED", "JUPITER", t + 100, "same")
        X.onTx9087(mint, "SELL", "SUBMIT_ATTEMPTED", "JUPITER", t + 200, "same")
        X.onTx9087(mint, "SELL", "CONFIRMED", "JUPITER", t + 300, "foreign")
        assertNull(X.journalLeg9278(mint, "SELL", "foreign"))
        X.onTx9087(mint, "SELL", "CONFIRMED", "JUPITER", t + 400, "same")
        val leg = X.journalLeg9278(mint, "SELL", "same")!!
        assertEquals("300", cols(leg)["Send->Confirmed (ms)"]); assertEquals(1, leg.sendsBySignature.size)
    }

    @Test fun impossibleNewClocksRemainUnknownAndOverallBudgetStillFails() {
        val j = legacy().put("signatureClockRecorded9465", true).put("confirmedSubmitMs9465", t + 500000)
        val l = X.readLeg9311(j)
        assertEquals("", cols(l)["Send->Confirmed (ms)"])
        assertTrue(X.budget9115(listOf(l), "SELL").contains("within5s=0 p50=450.4s"))
    }

    @Test fun unknownAttemptQuotesCannotDiscardTheSignedClockOrOtherReceiptFields() {
        val leg = X.readLeg9311(legacy())
        leg.sendsBySignature["final"] = X.SubmittedQuote("JUPITER", Double.NaN, Double.POSITIVE_INFINITY,
            t + 448900, t + 447349, "RECOVERY_CALL")
        leg.quote9190 = Double.NaN; leg.approvedPrice9294 = Double.NEGATIVE_INFINITY
        val saved = JSONObject(leg.json())
        val send = saved.getJSONArray("sends9465").getJSONObject(0)
        assertTrue(send.isNull("quote")); assertTrue(send.isNull("approvedPrice"))
        assertTrue(saved.isNull("quote9190")); assertTrue(saved.isNull("approvedPrice9294"))
        val restored = X.readLeg9311(saved)
        assertEquals("final", restored.confirmedSignature9278)
        assertEquals(t + 450409, restored.confirmMs)
        assertEquals(t + 448900, restored.sendsBySignature["final"]!!.submitMs9465)
        assertEquals("450409", cols(restored)["Decision->Confirmed (ms)"])
        assertEquals("", cols(restored)["Fill vs Quote (%)"])
        assertEquals("", cols(restored)["Send->Confirmed (ms)"]) // no invented legacy signature ownership
    }

    @Test fun all81OriginalJournalColumnsKeepTheirPositionsAndNewClocksAreAppended() {
        // Exact header of the owner's 13 Dec journal excerpt. Names and positions stay compatible.
        val expected = "rowType|Date/Time|Token Symbol|Token Address (Mint)|Transaction Type|Trading Mode|Mode Emoji|Cost Basis (SOL)|Price per Token (USD)|Cost Basis (USD)|Proceeds (USD)|Gain/Loss (SOL)|Gain/Loss (USD)|Gain/Loss (%)|Fee (SOL)|Fee (USD)|Net Gain (SOL)|Net Gain (USD)|Paper/Live|Entry Score|Exit Reason|Invariants|Notes|Position ID|Entry Timestamp|Entry Price Snapshot (USD)|Exit Price (USD)|Entry Market Cap (USD)|Entry Token Qty|Sold Token Qty|Remaining Token Qty|Entry Cost Snapshot (SOL)|Token Decimals|Proof State|Entry Price Source|Entry Pool|Decision Price (USD)|Decision Price Age (ms)|Heard->Decision (ms)|Decision->Call (ms)|Call->Send (ms)|Send->Confirmed (ms)|Decision->Confirmed (ms)|Fill vs Decision (%)|Exec Route|Sends|Decision Reason|First Lane Decision->Ticket (ms)|Buy Stage Clock|Exec Path|Fill vs Quote (%)|Decision Price Basis|Decision Price Observed At (ms)|Decision Price Source|Decision Price Venue|Call Price (USD)|Call Price Observed At (ms)|Call Price Source|Decision Attempt|Decision Candidate Version|After Exit Peak 60m (%)|After Exit Low 60m (%)|After Exit At 60m (%)|After Exit Points|Transaction Signature|Economic Event ID|Proceeds (SOL)|Approved Buy Price (USD)|Pre-send Buy Quote (USD)|Finalized Whole Position Net (SOL)|Hold Peak (%)|Hold Peak At (s)|Hold Low (%)|Hold Low At (s)|Hold Marks|Hold Peak Source|Peak To Exit (pts)|Hold Path (s:%)|Trigger Gain (%)|Fill vs Trigger (pts)|Trigger->Fill (s)".split('|')
        val journal = File("src/main/kotlin/com/lifecyclebot/engine/TradeJournal.kt").readText()
        val header = journal.substringAfter("// V5.0.3683").substringAfter("sb.appendLine(").substringBefore("// Canonical row emission.")
        fun quoted(s: String) = Regex("\"([^\"]*)\"").findAll(s).map { it.groupValues[1] }.toList()
        val first = quoted(header.substringAfter("listOf(").substringBefore(").plus("))
        val receipt = quoted(header.substringAfter(".plus(listOf(").substringBefore(")).plus("))
        val after = File("src/main/kotlin/com/lifecyclebot/engine/truth/AfterExit9088.kt").readText()
        val afterColumns = quoted(after.substringAfter("val COLUMNS_9088 = listOf(").substringBefore(")\n"))
        val original = first + X.COLUMNS_9087 + afterColumns + receipt +
            com.lifecyclebot.engine.truth.PositionExcursion8082.HOLD_COLUMNS_9397 +
            com.lifecyclebot.engine.truth.PositionExcursion8082.PATH_COLUMNS_9428 +
            com.lifecyclebot.engine.truth.StopFill9441.COLUMNS_9441
        assertEquals(81, original.size); assertEquals(expected, original)
        assertTrue(header.contains("StopFill9441.COLUMNS_9441).joinToString(\",\") + \",\" + com.lifecyclebot.engine.truth.ExecTrace9087.COLUMNS_9465"))
        assertTrue(journal.contains("stopFill9441(e, leg).joinToString(\",\") + \",\" + exec9465(leg).joinToString(\",\")"))
        assertEquals(List(X.COLUMNS_9465.size) { "" }, X.columns9465(null))
        assertEquals(7, X.COLUMNS_9465.size)
    }
}
