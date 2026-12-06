package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import com.lifecyclebot.v3.scoring.DrawdownCircuitAI
import com.lifecyclebot.v3.scoring.DrawdownMode9305
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class Aate9305DrawdownModeTest {
    private class Fixture {
        var rows = emptyList<Trade>()
        var paperLifetime = 5_000
        var liveTerminals = 5_000
        var revision = 1L
        var now = 1_000_000L
        var failRows = false
        var failPaper = false
        var failLive = false
        val rowReads = AtomicInteger()
        val maturityReads = AtomicInteger()
        var duringRows: (() -> Unit)? = null
        var duringMaturity: (() -> Unit)? = null
        val circuit = DrawdownMode9305(
            readSells = { rowReads.incrementAndGet(); duringRows?.invoke(); if (failRows) error("rows unavailable"); rows },
            readPaperLifetime = { if (failPaper) error("lifetime unavailable"); paperLifetime },
            readLiveTerminalCloses = { maturityReads.incrementAndGet(); duringMaturity?.invoke(); if (failLive) error("maturity unavailable"); liveTerminals },
            journalRevision = { revision }, clock = { now },
        )
        fun read(paper: Boolean = false) = circuit.read(paper)
        fun aggression(paper: Boolean = false) = DrawdownCircuitAI.aggression9305(read(paper))
    }

    private fun row(mode: String, i: Int, win: Boolean, side: String = "SELL") = Trade(
        side = side, mode = mode, sol = if (win) 1.1 else 0.9, price = if (win) 1.1 else 0.9,
        ts = i.toLong(), pnlSol = if (win) 0.1 else -0.1, pnlPct = if (win) 10.0 else -10.0,
        mint = "drawdown9305-$mode-$i", positionId = "position9305-$mode-$i", entryCostSol = 1.0,
        proofState = if (mode.equals("live", true)) "LIVE_FINALIZED" else "PAPER_SIMULATED",
    )
    private fun rows(mode: String, n: Int, win: Boolean, side: String = "SELL") = List(n) { row(mode, it, win, side) }

    @Test fun paperLossesCannotPenalizeUnchangedLiveWinners() {
        val f = Fixture()
        val live = rows("live", 20, true)
        f.rows = live
        val before = f.read()
        f.rows = live + rows("paper", 300, false)
        f.revision++
        val after = f.read()
        assertEquals(before.journal, after.journal)
        assertEquals(20, after.journal!!.decisive)
        assertEquals(1.0, DrawdownCircuitAI.aggression9305(after), 0.0)
    }

    @Test fun liveModeIsSelectedBeforeTheTailAndUnknownModesDoNotEnterIt() {
        val f = Fixture()
        f.rows = rows("LiVe", 20, true) + rows("", 150, false) + rows("paper", 300, false)
        assertEquals(20, f.read().journal!!.decisive)
        assertEquals(100.0, f.read().journal!!.wrPct, 0.0)
        assertEquals(1.0, f.aggression(), 0.0)
    }

    @Test fun genuineLiveLossesStillBindDespitePaperWinners() {
        val f = Fixture()
        f.rows = rows("live", 30, false) + rows("paper", 300, true)
        val read = f.read()
        assertEquals(30, read.journal!!.currentLossStreak)
        assertEquals(0.0, read.journal.profitFactor, 0.0)
        assertEquals(0.25, DrawdownCircuitAI.aggression9305(read), 0.0)
        assertEquals(1.0, DrawdownCircuitAI.maturityFeature9305(read), 0.0)
    }

    @Test fun paperKeepsItsBlendedJournalAndLifetimeClamp() {
        val f = Fixture()
        f.rows = rows("live", 20, true) + rows("paper", 300, false)
        f.paperLifetime = 4_999
        assertEquals(120, f.read(true).journal!!.decisive)
        assertEquals(0.70, f.aggression(true), 0.0)
        f.paperLifetime = 5_000
        assertEquals(0.25, f.aggression(true), 0.0)
        assertEquals("BLENDED_LIFETIME_SELLS", f.read(true).diagnosticLine().substringAfter("maturitySource=").substringBefore(' '))
    }

    @Test fun paperLifetimeCannotMatureLiveAndLiveTerminalThresholdIsUnchanged() {
        val f = Fixture()
        f.rows = rows("live", 30, false)
        f.liveTerminals = 20
        f.paperLifetime = 4_999
        assertEquals(0.70, f.aggression(), 0.0)
        f.paperLifetime = 500_000
        assertEquals(0.70, f.aggression(), 0.0)
        assertEquals(20.0 / 5_000.0, DrawdownCircuitAI.maturityFeature9305(f.read()), 0.0)
        f.liveTerminals = 4_999; f.revision++
        assertEquals(0.70, f.aggression(), 0.0)
        f.liveTerminals = 5_000; f.revision++
        assertEquals(0.25, f.aggression(), 0.0)
    }

    @Test fun profitablePartialsRemainJournalEvidenceWithoutManufacturingMaturity() {
        val f = Fixture()
        f.rows = rows("live", 300, true, "PARTIAL_SELL")
        f.liveTerminals = 1
        val read = f.read()
        assertEquals(120, read.journal!!.decisive)
        assertEquals(100.0, read.journal.wrPct, 0.0)
        assertEquals(1, read.maturityCloses)
        assertEquals(1.0 / 5_000.0, DrawdownCircuitAI.maturityFeature9305(read), 0.0)
    }

    @Test fun switchingModeCannotReuseTheOtherJournalOrErrorFallback() {
        val f = Fixture()
        f.rows = rows("paper", 30, false)
        assertEquals(0.25, f.aggression(true), 0.0)
        f.failRows = true
        assertNull(f.read().journal)
        assertEquals(1.0, f.aggression(), 0.0)
        f.failRows = false; f.rows = rows("live", 20, true); f.revision++
        assertEquals(1.0, f.aggression(), 0.0)
        f.failRows = true; f.revision++
        assertEquals(1.0, f.aggression(), 0.0)
        assertEquals(0.25, f.aggression(true), 0.0)
    }

    @Test fun balancePeaksAndSampleBootstrapBelongToTheirOwnMode() {
        val f = Fixture()
        f.circuit.recordBalance(1.0, false)
        repeat(60) { f.circuit.recordBalance(100.0, true) }
        f.circuit.recordBalance(1.0, false)
        assertEquals(1.0, f.read().balanceAggression, 0.0)
        f.circuit.recordBalance(80.0, true)
        assertEquals(0.60, f.read(true).balanceAggression, 0.0)
        f.circuit.recordBalance(0.80, false)
        assertEquals(0.50, f.read().balanceAggression, 0.0)
        assertEquals(0.60, f.read(true).balanceAggression, 0.0)
    }

    @Test fun originalBalanceThresholdsSampleCountsAndFourHourWindowRemain() {
        for ((balance, expected) in listOf(98.0 to 1.0, 97.0 to 0.75, 94.0 to 0.50, 90.0 to 0.25)) {
            val f = Fixture()
            repeat(59) { f.circuit.recordBalance(100.0, false) }
            f.circuit.recordBalance(balance, false)
            assertEquals(expected, f.read().balanceAggression, 0.0)
        }
        for ((paper, samples, floor) in listOf(Triple(false, 60, 0.50), Triple(true, 120, 0.60))) {
            val f = Fixture()
            repeat(samples - 2) { f.circuit.recordBalance(100.0, paper) }
            f.circuit.recordBalance(80.0, paper)
            assertEquals(floor, f.read(paper).balanceAggression, 0.0)
            f.circuit.recordBalance(80.0, paper)
            assertEquals(0.25, f.read(paper).balanceAggression, 0.0)
            f.now += 4L * 3_600_000L
            f.circuit.recordBalance(80.0, paper)
            assertEquals(0.25, f.read(paper).balanceAggression, 0.0)
            f.now++
            f.circuit.recordBalance(80.0, paper)
            assertEquals(1.0, f.read(paper).balanceAggression, 0.0)
        }
    }

    @Test fun thinLiveCorpusIsCachedButAnyJournalRevisionInvalidatesIt() {
        val f = Fixture()
        f.rows = rows("live", 5, true) + rows("paper", 2_000, false)
        repeat(100) { assertNull(f.read().journal) }
        assertEquals(1, f.rowReads.get())
        assertEquals(1, f.maturityReads.get())
        f.rows = rows("live", 20, true); f.revision++
        assertEquals(20, f.read().journal!!.decisive)
        assertEquals(2, f.rowReads.get())
        f.rows = emptyList(); f.liveTerminals = 0; f.revision++
        assertNull(f.read().journal)
        assertEquals(0, f.read().maturityCloses)
        assertEquals(3, f.rowReads.get())
        assertEquals(3, f.maturityReads.get())
    }

    @Test fun cacheExpiryAndMutationDuringReadDoNotPublishTheWrongRevision() {
        val f = Fixture()
        f.rows = rows("live", 20, true)
        f.read(); f.now += 4_999; f.read()
        assertEquals(1, f.rowReads.get())
        f.now++; f.read()
        assertEquals(2, f.rowReads.get())
        f.revision++
        f.duringRows = { f.revision++; f.duringRows = null }
        f.read(); f.read()
        assertEquals(4, f.rowReads.get())
        f.revision++
        f.duringMaturity = { f.revision++; f.duringMaturity = null }
        val before = f.maturityReads.get()
        f.read(); f.read()
        assertEquals(before + 2, f.maturityReads.get())
    }

    @Test fun failedReadIsNotCachedAsSuccessfulEmptyData() {
        val f = Fixture()
        f.failRows = true; f.failLive = true
        assertNull(f.read().journal)
        assertNull(f.read().maturityCloses)
        val failures = f.rowReads.get()
        f.failRows = false; f.failLive = false; f.rows = rows("live", 20, true)
        assertEquals(20, f.read().journal!!.decisive)
        assertEquals(failures + 1, f.rowReads.get())
        val paper = Fixture()
        paper.rows = rows("paper", 30, false); paper.failPaper = true
        val read = paper.read(true)
        assertNull(read.maturityCloses)
        assertEquals(0.25, DrawdownCircuitAI.aggression9305(read), 0.0)
        assertEquals(0.5, DrawdownCircuitAI.maturityFeature9305(read), 0.0)
    }

    @Test fun concurrentFirstReadersShareValidationWithoutHoldingBalanceLock() {
        val f = Fixture()
        f.rows = rows("live", 20, true)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        f.duringRows = { entered.countDown(); check(release.await(3, TimeUnit.SECONDS)) }
        val pool = Executors.newFixedThreadPool(16)
        try {
            val reads = List(16) { pool.submit<DrawdownMode9305.Read> { f.read() } }
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            // This call completes while the provider is deliberately blocked under the refresh lock.
            f.circuit.recordBalance(1.0, false)
            f.circuit.recordBalance(1.0, false)
            release.countDown()
            reads.forEach { assertEquals(20, it.get(3, TimeUnit.SECONDS).journal!!.decisive) }
            assertEquals(1, f.rowReads.get())
            assertEquals(1, f.maturityReads.get())
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun diagnosticUsesCapturedModeAndProductionWiringUsesCanonicalAuthorities() {
        val f = Fixture()
        f.rows = rows("live", 20, true); f.liveTerminals = 23
        val read = f.read()
        val calls = f.rowReads.get()
        repeat(5) { assertTrue(read.diagnosticLine().startsWith("mode=LIVE maturitySource=LIVE_TERMINAL_CLOSES maturityCloses=23;")) }
        assertEquals(calls, f.rowReads.get())
        val root = "src/main/kotlin/com/lifecyclebot/"
        val source = File(root + "v3/scoring/DrawdownCircuitAI.kt").readText()
        assertTrue(source.contains("readSells = { TradeHistoryStore.getAllSells() }"))
        assertTrue(source.contains("readLiveTerminalCloses = { LiveMaturityAuthority.liveTerminalCloseCount() }"))
        assertTrue(source.contains("journalRevision = { TradeHistoryStore.journalRevision7343() }"))
        val score = source.substringAfter("fun score(")
        assertEquals(1, Regex("RuntimeModeAuthority\\.isPaper\\(\\)").findAll(score).count())
        assertEquals(1, Regex("circuit\\.read\\(").findAll(score).count())
        assertTrue(score.contains("maturityFeature9305(read)") && score.contains("read.diagnosticLine()"))
        val bot = File(root + "engine/BotService.kt").readText()
        assertEquals(2, Regex("DrawdownCircuitAI\\.recordBalance\\(balanceSol, cfg\\.paperMode\\)").findAll(bot).count())
    }
}
