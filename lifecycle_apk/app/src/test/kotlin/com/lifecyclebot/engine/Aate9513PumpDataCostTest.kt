package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TokenBirthHydrator7441
import com.lifecyclebot.network.PumpDataCost9513
import com.lifecyclebot.network.PumpRoute9118
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9513 — pump.fun data per launch: every launch is read free on the program tape whatever PumpPortal's paid budget, the
 * tape moves to the event-authority mention only after a side-by-side trial shows the same events for fewer bytes, and a
 * young launch's birth is read from one short signature page before the 100-credit oldest-first read.
 */
class Aate9513PumpDataCostTest {

    @Before fun reset() { PumpDataCost9513.resetForTest9513() }

    private fun sig(i: Int): String = ("S" + i.toString().padStart(6, '0')).padEnd(88, 'x')

    private fun frame(sig: String, event: Boolean, pad: Int = 0): String =
        """{"jsonrpc":"2.0","method":"logsNotification","params":{"result":{"context":{"slot":1},"value":{"signature":"$sig","err":null,""" +
            """"logs":["Program 6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P invoke [1]","Program log: Instruction: Buy",""" +
            (if (event) """"Program data: vdt/007mYe4","""" else "\"") + "x".repeat(pad) + """"]}},"subscription":7}}"""

    @Test fun theEventAuthorityIsPumpsOwn() {
        assertEquals("Ce6TQqeHC9p8KetsN6JsjHK7UTZk7nasjjnr7XxXp9F1", PumpRoute9118.PUMP_EVENT_AUTHORITY_9118)
    }

    @Test fun verdictAdoptsOnlySameEventsForFewerBytes() {
        val p = (0 until 400).map { sig(it) }.toSet()
        assertTrue(PumpDataCost9513.verdict9513(p, p, 1_000_000L, 300_000L).adopt)
        // two missed of 400 = 0.5 %: still the same events
        assertTrue(PumpDataCost9513.verdict9513(p, p - sig(1) - sig(2), 1_000_000L, 300_000L).adopt)
        val missed = PumpDataCost9513.verdict9513(p, p - sig(1) - sig(2) - sig(3), 1_000_000L, 300_000L)
        assertFalse(missed.adopt); assertEquals(3, missed.missed); assertEquals("MISSED_3", missed.why)
        assertEquals("NOT_LIGHTER", PumpDataCost9513.verdict9513(p, p, 1_000_000L, 900_000L).why)
        assertEquals("TOO_FEW_299", PumpDataCost9513.verdict9513(p.take(299).toSet(), p, 1_000_000L, 1L).why)
        assertFalse(PumpDataCost9513.verdict9513(p, p, 0L, 0L).adopt)
    }

    @Test fun signatureAndEventlessReasons() {
        val s = sig(5)
        assertEquals(s, PumpDataCost9513.signature9513(frame(s, true)))
        assertNull(PumpDataCost9513.signature9513("""{"result":1}"""))
        assertEquals("Buy", PumpDataCost9513.eventlessWhy9513(frame(s, false)))
        assertEquals("TRUNCATED", PumpDataCost9513.eventlessWhy9513("""{"logs":["Log truncated"]}"""))
        assertEquals("NOT_INVOKED", PumpDataCost9513.eventlessWhy9513("""{"logs":["Program ComputeBudget111111111111111111111111111111 invoke [1]"]}"""))
    }

    @Test fun everyLaunchIsCaredForFreeInsideItsWindow() {
        val t = 10_000_000L
        PumpDataCost9513.careLaunch9513("MintA", t)
        assertTrue(PumpDataCost9513.freeCare9513("MintA", t + PumpDataCost9513.FREE_CARE_TTL_MS_9513))
        assertFalse(PumpDataCost9513.freeCare9513("MintA", t + PumpDataCost9513.FREE_CARE_TTL_MS_9513 + 1))
        assertFalse(PumpDataCost9513.freeCare9513("MintB", t))
        for (i in 0..PumpDataCost9513.FREE_CARE_MAX_9513) PumpDataCost9513.careLaunch9513("M$i", t + 1 + i)
        assertFalse(PumpDataCost9513.freeCare9513("MintA", t + 600))   // the oldest left first
        assertTrue(PumpDataCost9513.freeCare9513("M${PumpDataCost9513.FREE_CARE_MAX_9513}", t + 600))
    }

    @Test fun launchesHeardOnceWhicheverSourceHeardThem() {
        val t = 20_000_000L
        PumpDataCost9513.heard9513("L1", PumpDataCost9513.Heard9513.PUMPPORTAL, t)
        PumpDataCost9513.heard9513("L1", PumpDataCost9513.Heard9513.TAPE, t)
        PumpDataCost9513.heard9513("L1", PumpDataCost9513.Heard9513.TAPE, t)
        PumpDataCost9513.heard9513("L2", PumpDataCost9513.Heard9513.TAPE, t)
        val line = PumpDataCost9513.line9513(t)
        assertTrue(line, line.contains("launchesToday{heard=2 pumpportal=1 tape=2 both=1"))
    }

    @Test fun trialMovesTheFeedOnlyAfterTheSameEventsForFewerBytes() {
        val t0 = 1_000_000_000L
        assertEquals(PumpDataCost9513.Mention9513.PROGRAM, PumpDataCost9513.feed9513())
        assertEquals(true to true, PumpDataCost9513.mentions9513(true, false, false, t0))     // a trial wants both
        val start = t0 + 1_000L
        assertEquals(true to true, PumpDataCost9513.mentions9513(true, true, true, start))    // both acknowledged: the clock runs
        for (i in 0 until 400) {
            val at = start + 20_000L + i * 300L
            PumpDataCost9513.noteTrialFrame9513(frame(sig(i), true), ea = false, nowMs = at)
            PumpDataCost9513.noteTrialFrame9513(frame(sig(10_000 + i), false, pad = 3_000), ea = false, nowMs = at)   // eventless
            PumpDataCost9513.noteTrialFrame9513(frame(sig(i), true), ea = true, nowMs = at)
        }
        assertEquals(true to true, PumpDataCost9513.mentions9513(true, true, true, start + PumpDataCost9513.TRIAL_MS_9513 - 1))
        assertEquals(false to true, PumpDataCost9513.mentions9513(true, true, true, start + PumpDataCost9513.TRIAL_MS_9513))
        assertEquals(PumpDataCost9513.Mention9513.EVENT_AUTHORITY, PumpDataCost9513.feed9513())
        assertTrue(PumpDataCost9513.line9513(start + PumpDataCost9513.TRIAL_MS_9513).contains("SAME_EVENTS_FEWER_BYTES compared=400 missed=0"))
        // the logs transport off: nothing subscribed
        assertEquals(false to false, PumpDataCost9513.mentions9513(false, false, true, start + PumpDataCost9513.TRIAL_MS_9513 + 1))
    }

    @Test fun trialKeepsTheProgramMentionWhenEventsAreMissed() {
        val t0 = 2_000_000_000L
        PumpDataCost9513.mentions9513(true, false, false, t0)
        val start = t0 + 1_000L
        PumpDataCost9513.mentions9513(true, true, true, start)
        for (i in 0 until 400) {
            val at = start + 20_000L + i * 300L
            PumpDataCost9513.noteTrialFrame9513(frame(sig(i), true), ea = false, nowMs = at)
            if (i % 10 != 0) PumpDataCost9513.noteTrialFrame9513(frame(sig(i), true), ea = true, nowMs = at)
        }
        assertEquals(true to false, PumpDataCost9513.mentions9513(true, true, true, start + PumpDataCost9513.TRIAL_MS_9513))
        assertEquals(PumpDataCost9513.Mention9513.PROGRAM, PumpDataCost9513.feed9513())
        // a refused or unacknowledged event-authority subscription ends a trial on the program mention too
        PumpDataCost9513.resetForTest9513()
        PumpDataCost9513.mentions9513(true, false, false, t0)
        assertEquals(true to false, PumpDataCost9513.mentions9513(true, true, false, t0 + PumpDataCost9513.TRIAL_ACK_WAIT_MS_9513 + 1))
        assertTrue(PumpDataCost9513.line9513(t0).contains("NOT_ACKNOWLEDGED"))
    }

    @Test fun shortBirthPageEndsOnlyACompleteTimedHistory() {
        val complete = TokenBirthHydrator7441.scanPage8144(listOf(
            TokenBirthHydrator7441.SigRow8144("new", 1_700_000_100L, 2L, false),
            TokenBirthHydrator7441.SigRow8144("old", 1_700_000_000L, 1L, false)), TokenBirthHydrator7441.SHORT_PAGE_9513)
        assertTrue(TokenBirthHydrator7441.shortPageEnds9513(complete))
        val full = TokenBirthHydrator7441.scanPage8144((0 until TokenBirthHydrator7441.SHORT_PAGE_9513).map {
            TokenBirthHydrator7441.SigRow8144("s$it", 1_700_000_000L + it, it.toLong(), false) }, TokenBirthHydrator7441.SHORT_PAGE_9513)
        assertFalse(TokenBirthHydrator7441.shortPageEnds9513(full))
        val untimed = TokenBirthHydrator7441.scanPage8144(listOf(TokenBirthHydrator7441.SigRow8144("old", 0L, 1L, false)), TokenBirthHydrator7441.SHORT_PAGE_9513)
        assertFalse(TokenBirthHydrator7441.shortPageEnds9513(untimed))
        assertFalse(TokenBirthHydrator7441.shortPageEnds9513(TokenBirthHydrator7441.scanPage8144(emptyList(), TokenBirthHydrator7441.SHORT_PAGE_9513)))
    }

    @Test fun theWiring() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
        val ws = src("network/PumpFunWS.kt")
        val reg = ws.substringAfter("private fun registerFreshLifecycle7420(mint: String) {")
        assertTrue(reg.indexOf("PumpDataCost9513.careLaunch9513(mint)") in 1 until reg.indexOf("launchSubAllowed8192(framesToday8192.get())"))
        assertTrue(ws.substringAfter("fun caresAbout8354(").substringBefore("fun currentMarkSource8354(").contains("PumpDataCost9513.freeCare9513(mint, nowMs)"))
        val tape = src("network/HeliusCurveTape8354.kt")
        assertTrue(tape.contains("put(\"mentions\", JSONArray().put(PUMP_PROGRAM_8354))"))   // the program mention stays (R93)
        assertTrue(tape.contains("put(\"mentions\", JSONArray().put(PumpRoute9118.PUMP_EVENT_AUTHORITY_9118))"))
        val route = tape.substringAfter("private fun route(text: String): Boolean {").substringBefore("// ── V5.0.9247 §THE_SOCKET_READER_ONLY_READS")
        assertTrue(route.indexOf("PumpDataCost9513.noteMeasuredOnly9513(text.length)") in 1 until route.indexOf("enqueueLogs9247(text, System.currentTimeMillis())"))
        assertTrue(tape.contains("PumpDataCost9513.heard9513(ev.mint, PumpDataCost9513.Heard9513.TAPE, nowMs)"))
        val birth = src("engine/truth/TokenBirthHydrator7441.kt")
        val hydrate = birth.substringAfter("private fun hydrate(mint: String, launchFacts: Boolean = false) {")
        assertTrue(hydrate.indexOf("shortPage9513(mint, state)) return") in 1 until hydrate.indexOf("firstTx8951(helius8951, mint)"))
        assertTrue(src("engine/TradePath9074.kt").contains("PumpDataCost9513.line9513()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9571. pump.fun data per launch (code names carry 9513)"))
    }
}
