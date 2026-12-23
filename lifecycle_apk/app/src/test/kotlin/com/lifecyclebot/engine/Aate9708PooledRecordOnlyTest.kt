package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9708 (R194) — owner, 23 Dec 2026: no pooled record (lane, setup, stage, cell, cohort) refuses a token. The doors that
 * read this coin's own chart, run or liquidity path are untouched.
 */
class Aate9708PooledRecordOnlyTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/$rel").readText()

    @Test fun everyPooledRecordDoorIsRecordOnlyAndTheOwnCoinDoorsAreNot() {
        assertTrue("production default", PerCoinTruth9256.pooledRecordOnly9708)
        for (d in listOf("SETUP_RECORD_LOSING_8136", "TIMING_ADVERSE_8136", "CELL_PROVEN_LOSING_8136", "LIVE_STAGE_LOSES_8626",
            "LANE_PROVEN_LOSING_7938", "PLAYBOOK_SETUP_PROVEN_LOSING_7907", "SHEET_AVOID_8323", "LIVE_LANE_LABELS_NOT_POSITIVE_8325"))
            assertTrue(d, PerCoinTruth9256.pooledRecordDoor9708(d))
        for (d in PerCoinTruth9256.OWN_COIN_DOORS_9708) assertFalse(d, PerCoinTruth9256.pooledRecordDoor9708(d))
        assertTrue("a contextual door keeps its base identity", PerCoinTruth9256.pooledRecordDoor9708("SETUP_RECORD_LOSING_8136@CTX9325:CORE|X"))
        assertFalse(PerCoinTruth9256.pooledRecordDoor9708("MANDATE_MOVE_SPENT_9526@CTX9325:CORE|X"))
    }

    @Test fun aPooledRecordNeverCertifiesARefusalAndNeverBinds() {
        val pc = src("engine/truth/PerCoinTruth9256.kt")
        val cert = pc.substringAfter("fun certified9325(").substringBefore("fun asideAt9256(")
        assertTrue(cert.contains("if (pooledRecordOnly9708 && pooledRecordDoor9708(door)) return false"))
        val bind = pc.substringAfter("internal fun bindingState9527(").substringBefore("fun certified9325(")
        assertTrue(bind.contains("val bindsNow9708 = binds && !pooledOnly9708"))
        assertTrue("the coin is still filed and graded", bind.contains("noteRecord9310(context, mint, nowMs)"))
        assertTrue(bind.contains("bindsNow9708 -> SpentMove9526.Proof9527.CERTIFIED"))
    }

    @Test fun theSelectionDoorsCountAndNeverRefuse() {
        val sd = src("engine/truth/SelectionDoors8310.kt")
        val admit = sd.substringAfter("fun admitRefusal8310(").substringBefore("// ── D1: the runner-ticket record ──")
        assertFalse(admit.contains("return refuse8310("))
        assertTrue(admit.contains("recordOnly9708(\"SETUP_LIVE_RECORD_NEGATIVE_8310\", lane)"))
        assertTrue(admit.contains("recordOnly9708(\"TAIL_CELL_UNCONFIRMED_LOSING_LANE_8310\", lane)"))
        val ticket = sd.substringAfter("fun ticketMayIssue8310(").substringBefore("/** RunnerTicket8073: a ticket position closed.")
        assertTrue(ticket.contains("recordOnly9708(\"RUNNER_TICKET_RECORD_LOSING_8310\", \"ANY\")"))
        assertEquals("a suspended ticket book still issues", 1, Regex("TicketDoor8310.SUSPENDED -> \\{[^}]*true", RegexOption.DOT_MATCHES_ALL).findAll(ticket).count())
    }
}
