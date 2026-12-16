package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144
import com.lifecyclebot.engine.truth.EpisodeTrace8395
import com.lifecyclebot.engine.truth.ExecTrace9087
import com.lifecyclebot.engine.truth.HeardClock9075
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9114 — a live buy's clock starts at its own sealed ticket (the final gate's allow), not at the coin's first lane
 * decision; the first decision and the stage clock ride beside it. A safety refusal's finding rides the persisted runner
 * trace, so a runner refused before a restart still names it.
 */
class Aate9114BuyClockTest {
    private val t0 = 1_800_000_000_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aBuyIsTimedFromItsTicketAndKeepsItsFirstDecision() {
        ExecTrace9087.resetForTest9087(); HeardClock9075.resetForTest9075()
        try {
            val m = "Clock9114${"1".repeat(31)}"
            HeardClock9075.heard9075(m, t0, "CREATE")
            HeardClock9075.decided9075(m, t0 + 5_000L, 0L)                          // first lane decision
            // the coin was watched 600 s; its ticket was sealed 2 s before the call
            ExecTrace9087.buyStart9087(m, "B", "MOONSHOT", 1.0, t0 + 606_500L, t0 + 607_000L, ticketAtMs9114 = t0 + 605_000L,
                stages9114 = "ELECTION+0.0s ADMISSION+590.0s TICKET+600.0s")
            ExecTrace9087.onTx9087(m, "BUY", "SUBMIT_ATTEMPTED", "JUPITER", t0 + 608_000L)
            ExecTrace9087.onTx9087(m, "BUY", "CONFIRMED", "JUPITER", t0 + 609_000L)
            val leg = ExecTrace9087.legFor9087(m, "BUY", t0 + 609_000L)!!
            val cols = ExecTrace9087.columns9087(leg, 1.0)
            val c = ExecTrace9087.COLUMNS_9087.zip(cols).toMap()
            assertEquals("heard -> the coin's first lane decision", "5000", c["Heard->Decision (ms)"])
            assertEquals("the buy's own decision (its ticket) -> call", "2000", c["Decision->Call (ms)"])
            assertEquals("4000", c["Decision->Confirmed (ms)"])
            assertEquals("the watch before the ticket", "600000", c["First Lane Decision->Ticket (ms)"])
            assertEquals("ELECTION+0.0s ADMISSION+590.0s TICKET+600.0s", c["Buy Stage Clock"])
            assertTrue(ExecTrace9087.recentLines9087().first().contains("decided->call 2.0s"))
            assertTrue(ExecTrace9087.recentLines9087().first().contains("watched->ticket 600.0s [ELECTION+0.0s ADMISSION+590.0s TICKET+600.0s]"))
            assertTrue("persisted", leg.json().contains("\"firstDecidedMs\":${t0 + 5_000L}"))
        } finally { ExecTrace9087.resetForTest9087(); HeardClock9075.resetForTest9075() }
    }

    @Test fun aBuyWithoutATicketHasNoDecisionTimeNotTheFirstDecision() {
        ExecTrace9087.resetForTest9087(); HeardClock9075.resetForTest9075()
        try {
            val m = "NoTicket9114${"2".repeat(28)}"
            HeardClock9075.heard9075(m, t0, "CREATE")
            HeardClock9075.decided9075(m, t0 + 1_000L, 0L)
            ExecTrace9087.buyStart9087(m, "N", "CORE", 1.0, t0 + 300_000L, t0 + 300_000L)
            ExecTrace9087.onTx9087(m, "BUY", "CONFIRMED", "JUPITER", t0 + 301_000L)
            val c = ExecTrace9087.COLUMNS_9087.zip(ExecTrace9087.columns9087(ExecTrace9087.legFor9087(m, "BUY", t0 + 301_000L), 1.0)).toMap()
            assertEquals("", c["Decision->Call (ms)"])
            assertEquals("", c["First Lane Decision->Ticket (ms)"])
            assertEquals("1000", c["Heard->Decision (ms)"])
        } finally { ExecTrace9087.resetForTest9087(); HeardClock9075.resetForTest9075() }
    }

    @Test fun theStageClockCountsFromTheEpisodesFirstEvent() {
        val ev = listOf(
            EpisodeTrace8395.Event(EpisodeTrace8395.Stage.NATIVE_SCOPE, "Y", "", EpisodeTrace8395.Basis.DECISION, t0),
            EpisodeTrace8395.Event(EpisodeTrace8395.Stage.ADMISSION, "ADMIT", "", EpisodeTrace8395.Basis.DECISION, t0 + 70_000L),
            EpisodeTrace8395.Event(EpisodeTrace8395.Stage.FDG, "ALLOW", "", EpisodeTrace8395.Basis.DECISION, t0 + 95_500L),
            EpisodeTrace8395.Event(EpisodeTrace8395.Stage.FDG, "ALLOW", "", EpisodeTrace8395.Basis.DECISION, t0 + 99_000L),   // first wins
            EpisodeTrace8395.Event(EpisodeTrace8395.Stage.TICKET, "SEALED", "", EpisodeTrace8395.Basis.DECISION, t0 + 96_000L),
            EpisodeTrace8395.Event(EpisodeTrace8395.Stage.FILL, "CONFIRMED", "", EpisodeTrace8395.Basis.REALISED, t0 + 99_000L), // not a decision stage
        )
        assertEquals("NATIVE_SCOPE+0.0s ELECTION+60.0s ADMISSION+70.0s FDG+95.5s TICKET+96.0s",
            EpisodeTrace8395.stageClockOf9114(t0 + 60_000L, ev))
        assertEquals("", EpisodeTrace8395.stageClockOf9114(0L, emptyList()))
        assertEquals("", EpisodeTrace8395.stageClock9114("no-such-ticket-9114"))
    }

    @Test fun theSafetyFindingRidesThePersistedTrace() {
        val o = JSONObject().put("mint", "M").put("symbol", "S").put("lane", "MOONSHOT").put("safety9114", "LP only 12% locked lp=12.0")
        val t = AdmissionRunnerTrace8144.fromJson8144(o)
        assertEquals("LP only 12% locked lp=12.0", t.safety9114)
        assertEquals("LP only 12% locked lp=12.0", AdmissionRunnerTrace8144.toJson8144(t).getString("safety9114"))
        assertEquals("an older trace reads none", "", AdmissionRunnerTrace8144.fromJson8144(JSONObject().put("mint", "M")).safety9114)
    }

    @Test fun wired() {
        val ex = src("engine/Executor.kt")
        val i = ex.indexOf("val sealedIntent7835 = ExecutableOpenGate.ticketForAttempt(attemptId)")
        val j = ex.indexOf("ExecTrace9087.buyStart9087(ts.mint, ts.symbol, layerTag, ts.lastPrice, ts.lastPriceUpdate, System.currentTimeMillis(),")
        assertTrue("the buy leg starts after its ticket is read", i in 0 until j)
        assertTrue(ex.contains("ticketAtMs9114 = sealedIntent7835?.createdAt ?: 0L,"))   // superseded by V5.0.9127 — a resumed ticket is timed from its resume
        assertTrue(ex.contains("EpisodeTrace8395.stageClock9114(attemptId, ts.mint)"))   // superseded by V5.0.9125 — the coin's latest LIVE episode when the ticket is unbound
        assertTrue(src("engine/truth/CandidateAdmission8136.kt").contains("finding9114 = d.trace.firstOrNull { it.startsWith(\"safety=\") }?.removePrefix(\"safety=\").orEmpty()"))
        val runner = src("engine/truth/RunnerCapture8017.kt")
        assertTrue(runner.contains("safetyForRun9499(r, AdmissionRunnerTrace8144.trace9498(r.mint, r.atMs, r.lane))"))
        assertTrue("latest mint-level refusal can belong to another detection", !runner.contains("DecisionEpisode8535.safetyFinding9081(r.mint)"))
        assertTrue(src("engine/truth/AdmissionRunnerTrace8144.kt").contains("if (finding9114.isNotBlank() && reason == \"SAFETY_REFUSED_8136\") e.safety9114 = safetyRead9577(mint, finding9114)"))   // superseded by V5.0.9577 — a holder finding keeps the shares it read (was finding9114.take(160))
    }
}
