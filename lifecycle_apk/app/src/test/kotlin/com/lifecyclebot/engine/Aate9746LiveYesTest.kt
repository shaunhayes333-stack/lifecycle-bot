package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.sell.HeldLotOwner9703
import com.lifecyclebot.engine.sell.SellLot
import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Authority
import com.lifecyclebot.engine.truth.CanonicalTokenAmount
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.ChartTurn9727
import com.lifecyclebot.engine.truth.CoinLife9603
import com.lifecyclebot.engine.truth.ExitRegret7752
import com.lifecyclebot.engine.truth.LiveEdgeGate7877
import com.lifecyclebot.engine.truth.PositionStateLedger6454
import java.io.File
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9746 — a live buy needs the admission's own yes. The coins are the owner's live trades of 25 to 27 December. */
class Aate9746LiveYesTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun coin(lane: String = "MOONSHOT") = CandidateAdmission8136.Candidate8136(mint = "m9746", lane = lane, selectedSetup = null,
        priceAgeMs = 500L, expectedGrossPct = 40.0, costPct = 5.0, live = true, stage = "BASE_START")

    @Test fun hodlWaitingForItsHistoryIsNotBought() {
        // Hh3oTa, 27 Dec 00:25: 30 s after the app started, no trade on its tape, its chart read "no buyers", and it was bought. -4.6 %.
        val d = CandidateAdmission8136.decide8136(coin("CASHGEN").copy(lifePending9603 = true, chartWait9607 = ChartDirection9607.NO_BUYERS_REASON_9735))
        assertEquals(Terminal8136.REFUSE, d.terminal); assertEquals(CoinLife9603.PENDING_9603, d.reason)
        assertFalse("the refusal the old gate walked past", d.specific)
        assertEquals("CANDIDATE_ADMISSION_8136_LIFE_LOOKUP_9603", LiveEdgeGate7877.liveNo9746(d))
        assertEquals("an unread admission is not a yes", LiveEdgeGate7877.LIVE_UNREAD_9746, LiveEdgeGate7877.liveNo9746(null))
        for (specific in listOf(true, false)) for (t in listOf(Terminal8136.ADMIT, Terminal8136.DEFER_DATA))
            assertNull("$t goes on", LiveEdgeGate7877.liveNo9746(d.copy(terminal = t, specific = specific)))
    }

    @Test fun aRunAnswersItsUnreadFlowAndNothingElse() {
        val unread = coin().copy(entryWait8506 = "FLOW_UNOBSERVED")
        assertEquals("no run: the read is waited for", Terminal8136.DEFER_DATA, CandidateAdmission8136.decide8136(unread).terminal)
        val run = unread.copy(answersFlow9746 = true)
        val d = CandidateAdmission8136.decide8136(run)
        assertNotEquals("the unread flow no longer parks it", Terminal8136.DEFER_DATA, d.terminal)
        assertTrue(d.trace.any { it.startsWith("confirmedRun9746 optionalFlow=") })
        // Independent safety and spent-life refusals still stand. Chart is advisory.
        assertEquals(d.terminal to d.reason, CandidateAdmission8136.decide8136(run.copy(chartWait9607 = ChartDirection9607.executionWait9884(ChartDirection9607.SELLERS_REASON_9735, 0.89, true))).let { it.terminal to it.reason })
        for ((why, c) in listOf(
            CoinLife9603.REASON_9603 to run.copy(pastPeak9603 = "0.44@225m"),
            "SAFETY_REFUSED_8136" to run.copy(safetyRefusal = "HONEYPOT"))) {
            val no = CandidateAdmission8136.decide8136(c)
            assertEquals(why, no.reason); assertEquals("CANDIDATE_ADMISSION_8136_$why", LiveEdgeGate7877.liveNo9746(no))
        }
        assertEquals("a missing price is still a wait", Terminal8136.DEFER_DATA,
            CandidateAdmission8136.decide8136(run.copy(priceAgeMs = Long.MAX_VALUE)).terminal)
    }

    @Test fun theLiveGateAsksTheAdmissionBeforeAnythingElse() {
        val g = src("engine/truth/LiveEdgeGate7877.kt")
        val no = g.indexOf("if (liveMeme9746) liveNo9746(admission8136)?.let { no ->")
        assertTrue(no > 0 && no < g.indexOf("when (if (liveMeme9746) admission8136?.terminal else RunnerDefer8297.terminalFor8297("))
        assertTrue(g.contains("val liveMeme9746 = !paper && MemePaperTrader8544.memeLane8544(l8059)"))
        val a = src("engine/truth/CandidateAdmission8136.kt")
        assertTrue("read only for a coin whose chart lets it through", a.contains("answersFlow9746 = live8290 && chart9607?.wait == null &&"))
    }

    @Test fun aCoinThatWaitedForItsHistoryIsJudgedWhenItLandsOnce() {
        CoinLife9603.resetForTest9603(); com.lifecyclebot.engine.truth.CoinRecord9909.resetForTest9909()
        val source = CoinLife9603.seedSource9909; val background = CoinLife9603.background9603; val rerun = ChartTurn9727.rerun
        val judged = ArrayList<String>()
        try {
            CoinLife9603.background9603 = false; CoinLife9603.seedSource9909 = { _ -> null }
            ChartTurn9727.rerun = { mint, _ -> judged.add(mint) }
            val now = 1_798_295_109_000L
            for (m in listOf("hodl9746", "other9746")) { CoinLife9603.observe9603(m, now); assertTrue(CoinLife9603.pending9603(m, 300.0, now)) }
            CoinLife9603.notePending9603("hodl9746")
            assertEquals("nothing to judge before the answer", emptyList<String>(), judged)
            CoinLife9603.drain9603(now + 700L)
            assertEquals("only the coin a live buy was waiting on", listOf("hodl9746"), judged)
            CoinLife9603.drain9603(now + 900L)
            assertEquals(1, judged.size)
            CoinLife9603.notePending9603("other9746")   // its answer landed while the decision was being made
            assertEquals(listOf("hodl9746", "other9746"), judged)
        } finally {
            CoinLife9603.seedSource9909 = source; CoinLife9603.background9603 = background; ChartTurn9727.rerun = rerun; CoinLife9603.resetForTest9603()
            com.lifecyclebot.engine.truth.CoinRecord9909.resetForTest9909()
        }
    }

    @Test fun popsStopFindsItsLotOnTheNextTry() {
        // 2JEc4y, 26 Dec: refused REJECTED_BLANK_ID at 0.2 s and 32 s, sold at 305 s. Triggered at -1.9 %, booked at -21.5 %.
        val mint = "Pop9746${System.nanoTime()}"; val pid = "LIVE:$mint:7"
        val held = CanonicalTokenAmount(BigInteger.valueOf(450_779_855_834L), 6)
        val rebuilt = Position(positionId = "", qtyToken = 450_779.855834, entryPrice = 2.2e-6, entryTime = 5_000L, isPaperPosition = false)
        val ts = TokenState(mint = mint, symbol = "POP").apply { position = rebuilt }
        HeldLotOwner9703.nameRow9746(ts) { held }
        assertEquals("not on the books yet: still nobody's", "", ts.position.positionId)
        assertEquals(Authority.MutateResult.APPLIED, Authority.openPosition(idempotencyKey = "O:$pid", positionId = pid, mint = mint, symbol = "POP",
            lane = "MOONSHOT", runId = "t9746", entryCostSol = .0176, openedQtyRaw = held.raw, tokenDecimals = 6, feesSol = 0.0, paperMode = false,
            modeOverride = "live", entryPriceUsd = 2.2e-6, entryPriceSource = "TEST_9746"))
        // The answer for the old row is still a perfect match for the funded lot.
        // A replacement during the read must not inherit its id or cost.
        for (replacement in listOf(rebuilt.copy(entryTime = 6_000L), rebuilt.copy(qtyToken = 1.25),
                rebuilt.copy(isPaperPosition = true), rebuilt.copy(positionId = "already-named"))) {
            ts.position = rebuilt
            HeldLotOwner9703.nameRow9746(ts) { ts.position = replacement; held }
            assertSame(replacement, ts.position)
        }
        ts.position = rebuilt
        HeldLotOwner9703.nameRow9746(ts) { CanonicalTokenAmount(BigInteger.TEN, 6) }
        assertEquals("another quantity names nobody", "", ts.position.positionId)
        HeldLotOwner9703.nameRow9746(ts) { held }
        assertEquals(pid, ts.position.positionId); assertEquals(.0176, ts.position.costSol, 1e-12)
        assertTrue("the sale under way still knows its row", SellLot.matches(rebuilt, ts.position))
        assertEquals(PositionStateLedger6454.ReserveResult.RESERVED, PositionStateLedger6454.reserveTerminalSell(ts.position.positionId, "PROTECTIVE_EXIT_STOP_LOSS"))
        HeldLotOwner9703.nameRow9746(ts) { error("a named row reads no wallet") }
        val ex = src("engine/Executor.kt")
        assertTrue(ex.indexOf("HeldLotOwner9703.nameRow9746(ts)") in 1 until ex.indexOf("val reserveLot9645 = ts.position"))
    }

    @Test fun aFollowedSaleSurvivesARestart() {
        val t = 1_798_297_263_000L
        fun row(id: String, due: Long) = """["$id","LIVE:m:1","m","SHITCOIN","${ExitRegret7752.OPERATOR_EXIT_9648}",82.2,0.0000123,$due,"MANUAL",7,"VOLUME_CONTINUATION",$t,0.0391]"""
        val saved = "[${row("bcat9746", t + 3_600_000L)},${row("old9746", t - 3_600_000L)},[\"short\"]]"
        assertEquals("a sale whose hour passed is not brought back, a broken row is skipped", 1, ExitRegret7752.restorePending9746(saved, t))
        val again = ExitRegret7752.encodePending9746()
        assertTrue(again.contains("bcat9746") && again.contains(ExitRegret7752.OPERATOR_EXIT_9648) && !again.contains("old9746"))
        assertEquals("what is followed already is not doubled", 0, ExitRegret7752.restorePending9746(again, t))
        assertEquals(0, ExitRegret7752.restorePending9746("not json", t)); assertEquals(0, ExitRegret7752.restorePending9746(null, t))
    }
}
